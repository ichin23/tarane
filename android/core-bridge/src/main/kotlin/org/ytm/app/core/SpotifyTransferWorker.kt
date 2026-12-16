package org.ytm.app.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import uniffi.ytm_ffi.SpotifyPlaylist
import uniffi.ytm_ffi.TransferProgress
import uniffi.ytm_ffi.TransferStage
import uniffi.ytm_ffi.YtmException
import java.io.File
import java.util.UUID

private const val WORK = "spotify-transfer"
private const val CHANNEL = "spotify-transfer"
private const val NOTIFICATION = 5124

class SpotifyTransfers(private val context: Context) {
    private val work = WorkManager.getInstance(context)
    val jobs = work.getWorkInfosForUniqueWorkFlow(WORK)
    private val prefs = context.getSharedPreferences("spotify_links", Context.MODE_PRIVATE)
    private val mutableLinks = MutableStateFlow(prefs.all.keys.toSet())
    val linked = mutableLinks.asStateFlow()

    fun start(playlists: List<SpotifyPlaylist>, linkNew: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<SpotifyTransferWorker>()
            .addTag("started-${System.currentTimeMillis()}").build()
        val data = JSONArray(playlists.map {
            JSONObject().put("id", it.id).put("name", it.name).put("sync", it.id in linked.value)
                .put("link", linkNew && it.id != "liked")
        })
        transferFile(context, request.id, "plan").writeText(data.toString())
        work.enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, request)
    }

    fun cancel(id: UUID) { work.cancelWorkById(id) }

    internal fun link(id: String): Pair<String, Set<String>>? {
        val row = prefs.getString(id, null)?.let(::JSONObject) ?: return null
        val keys = row.getJSONArray("imported")
        return row.getString("destination") to List(keys.length()) { keys.getString(it) }.toSet()
    }

    internal fun link(id: String, destination: String, imported: Set<String>) {
        val row = JSONObject().put("destination", destination).put("imported", JSONArray(imported))
        check(prefs.edit().putString(id, row.toString()).commit()) { "Could not save the Spotify link." }
        mutableLinks.value = prefs.all.keys.toSet()
    }

    fun unlink(id: String) {
        prefs.edit().remove(id).apply()
        mutableLinks.value -= id
    }

    suspend fun results(id: UUID): List<SpotifyTransferReport> = withContext(Dispatchers.IO) {
        val file = transferFile(context, id, "report")
        if (!file.isFile) return@withContext emptyList()
        val array = JSONArray(file.readText())
        List(array.length()) { index ->
            val row = array.getJSONObject(index)
            val missing = row.getJSONArray("missing")
            SpotifyTransferReport(row.getString("name"), row.getLong("added"),
                List(missing.length()) { missing.getString(it) }, row.getLong("skipped"),
                if (row.isNull("error")) null else row.getString("error"))
        }
    }
}

data class SpotifyTransferReport(val name: String, val added: Long, val missing: List<String>,
    val skipped: Long, val error: String?)

private fun transferFile(context: Context, id: UUID, suffix: String) =
    File(context.filesDir, "spotify-jobs").apply { mkdirs() }.resolve("$id.$suffix")

class SpotifyTransferWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val music = (context.applicationContext as YtmApplication).music
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private data class Progress(val name: String, val stage: String, val done: Long = 0, val total: Long = 0)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        var changed = false
        try {
            // A killed process may have already created a playlist. Require an explicit
            // new transfer instead of silently creating a second copy.
            if (runAttemptCount > 0) return@withContext Result.failure(workDataOf("error" to "Transfer interrupted. Check Library for partially imported playlists."))
            val plan = JSONArray(transferFile(applicationContext, id, "plan").readText())
            val progress = MutableStateFlow(Progress("Spotify transfer", "Starting"))
            notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Spotify transfers", NotificationManager.IMPORTANCE_LOW))
            setForeground(ForegroundInfo(NOTIFICATION, notification(progress.value),
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0))
            val display = launch {
                progress.collect { update ->
                    setProgress(workDataOf("name" to update.name.take(200), "stage" to update.stage,
                        "done" to update.done, "total" to update.total))
                    notifications.notify(NOTIFICATION, notification(update))
                    delay(300)
                }
            }
            try {
                val reports = JSONArray()
                val client = music.client()
                if (client.account() == null) return@withContext Result.failure(workDataOf("error" to "Sign in to YouTube Music from Account first."))
                val epoch = client.channels().epoch
                for (i in 0 until plan.length()) {
                    val row = plan.getJSONObject(i)
                    val playlist = SpotifyPlaylist(row.getString("id"), row.getString("name"), null)
                    progress.value = Progress(playlist.name, "Reading")
                    val existing = if (row.optBoolean("sync")) music.spotifyTransfers.link(playlist.id) else null
                    if (row.optBoolean("sync") && existing == null) continue
                    val result = if (existing != null) {
                        val (destination, imported) = existing
                        progress.value = Progress(playlist.name, "Matching new Spotify songs")
                        val synced = client.syncSpotify(playlist.id, destination, imported.toList(), epoch)
                        changed = changed || synced.added > 0uL
                        music.spotifyTransfers.link(playlist.id, destination, imported + synced.importedKeys)
                        JSONObject().put("name", playlist.name).put("added", synced.added.toLong())
                            .put("missing", JSONArray()).put("skipped", synced.unmatched.toLong()).put("error", JSONObject.NULL)
                    } else {
                        val report = client.transferSpotify(playlist, epoch, object : TransferProgress {
                            override fun progress(stage: TransferStage, done: ULong, total: ULong) {
                                progress.value = Progress(playlist.name, when (stage) {
                                    TransferStage.READING -> "Reading Spotify"
                                    TransferStage.MATCHING -> "Matching songs"
                                    TransferStage.CHECKING -> "Checking matches"
                                    TransferStage.SAVING -> "Saving playlist"
                                }, done.toLong(), total.toLong())
                            }
                        })
                        changed = changed || report.added > 0uL || report.error != null
                        if (row.optBoolean("link") && report.error == null) {
                            report.playlistIds.singleOrNull()?.let { destination ->
                                music.spotifyTransfers.link(playlist.id, destination, report.importedKeys.toSet())
                            }
                        }
                        JSONObject().put("name", playlist.name).put("added", report.added.toLong())
                            .put("missing", JSONArray(report.notFound)).put("skipped", report.skipped.toLong())
                            .put("error", report.error ?: JSONObject.NULL)
                    }
                    reports.put(result)
                    val file = transferFile(applicationContext, id, "report")
                    val staged = File(file.path + ".part")
                    staged.writeText(reports.toString())
                    check(staged.renameTo(file))
                    if (!result.isNull("error")) return@withContext Result.failure()
                }
                Result.success()
            } finally {
                display.cancelAndJoin()
            }
        } catch (e: CancellationException) {
            changed = true
            throw e
        } catch (e: Exception) {
            val error = if (e is YtmException.SignInRequired) "Sign in to Spotify and YouTube Music before transferring."
                else e.readableMessage()
            Result.failure(workDataOf("error" to error))
        } finally {
            if (changed) music.playlistsChanged()
            transferFile(applicationContext, id, "plan").delete()
        }
    }

    private fun notification(progress: Progress) = NotificationCompat.Builder(applicationContext, CHANNEL)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle(progress.name)
        .setContentText(progress.stage)
        .setOnlyAlertOnce(true)
        .setOngoing(true)
        .setProgress(100, if (progress.total > 0) (100 * progress.done / progress.total).toInt().coerceIn(0, 100) else 0, progress.total == 0L)
        .setContentIntent(applicationContext.packageManager.getLaunchIntentForPackage(applicationContext.packageName)?.let {
            PendingIntent.getActivity(applicationContext, 0, it, PendingIntent.FLAG_IMMUTABLE)
        })
        .addAction(0, "Cancel", WorkManager.getInstance(applicationContext).createCancelPendingIntent(id))
        .build()
}
