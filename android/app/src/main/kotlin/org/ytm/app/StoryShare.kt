package org.ytm.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

internal data class ShareAvailability(
    val instagramStories: Boolean,
    val whatsAppPackage: String?,
)

internal object StoryShare {
    private const val INSTAGRAM = "com.instagram.android"
    private const val INSTAGRAM_ACTION = "com.instagram.share.ADD_TO_STORY"
    private val WHATSAPP_PACKAGES = listOf("com.whatsapp", "com.whatsapp.w4b")

    fun detect(context: Context): ShareAvailability {
        val pm = context.packageManager
        val igIntent = Intent(INSTAGRAM_ACTION).setType("image/png")
        val hasInstagram = pm.resolveActivity(igIntent, PackageManager.MATCH_DEFAULT_ONLY) != null
        val whatsApp = WHATSAPP_PACKAGES.firstOrNull { pkg ->
            val send = Intent(Intent.ACTION_SEND).setType("image/png").setPackage(pkg)
            pm.resolveActivity(send, PackageManager.MATCH_DEFAULT_ONLY) != null
        }
        return ShareAvailability(instagramStories = hasInstagram, whatsAppPackage = whatsApp)
    }

    suspend fun writeCachePng(context: Context, bitmap: Bitmap): Uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "stories").apply { mkdirs() }
        dir.listFiles()?.forEach { old -> if (old.isFile) old.delete() }
        writePng(context, dir, "tarane-story.png", bitmap)
    }

    suspend fun writeInstagramAssets(
        context: Context,
        assets: InstagramStoryAssets,
    ): Pair<Uri, Uri?> = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "stories").apply { mkdirs() }
        dir.listFiles()?.forEach { old -> if (old.isFile) old.delete() }
        val stickerUri = writePng(context, dir, "tarane-story-sticker.png", assets.sticker)
        val backgroundUri = assets.background?.let { writePng(context, dir, "tarane-story-bg.png", it) }
        stickerUri to backgroundUri
    }

    private fun writePng(context: Context, dir: File, fileName: String, bitmap: Bitmap): Uri {
        val file = File(dir, fileName)
        FileOutputStream(file).use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "Could not encode story image" }
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }

    fun openInstagramStory(
        context: Context,
        stickerUri: Uri,
        backgroundUri: Uri? = null,
        topBackgroundColor: String? = null,
        bottomBackgroundColor: String? = null,
    ): Boolean {
        val intent = Intent(INSTAGRAM_ACTION)
            .setPackage(INSTAGRAM)
            .putExtra("source_application", context.packageName)
            .putExtra("interactive_asset_uri", stickerUri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val clip = ClipData.newRawUri("Tarane Story", stickerUri)
        if (backgroundUri != null) {
            intent.setDataAndType(backgroundUri, "image/png")
            clip.addItem(ClipData.Item(backgroundUri))
            context.grantUriPermission(INSTAGRAM, backgroundUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            intent.type = "image/png"
            if (topBackgroundColor != null) intent.putExtra("top_background_color", topBackgroundColor)
            if (bottomBackgroundColor != null) intent.putExtra("bottom_background_color", bottomBackgroundColor)
        }
        intent.clipData = clip
        context.grantUriPermission(INSTAGRAM, stickerUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    fun openWhatsApp(context: Context, pkg: String, uri: Uri, caption: String): Boolean {
        val intent = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .setPackage(pkg)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, caption)
            .apply { clipData = ClipData.newRawUri("Tarane Story", uri) }
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    fun openSystemChooser(context: Context, uri: Uri, title: String, caption: String) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_SUBJECT, title)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, caption)
            .apply { clipData = ClipData.newRawUri("Tarane Story", uri) }
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(
            Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    fun copyLink(context: Context, title: String, url: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(title.ifBlank { "Tarane link" }, url))
    }

    suspend fun saveToGallery(context: Context, bitmap: Bitmap, title: String): Boolean = withContext(Dispatchers.IO) {
        val name = StoryFormatting.safeFileName(title)
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Tarane")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
            try {
                val ok = resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                } == true
                if (!ok) {
                    resolver.delete(uri, null, null)
                    return@withContext false
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED
            ) return@withContext false
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Tarane").apply {
                mkdirs()
            }
            val file = File(dir, name)
            val ok = FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
            if (ok) MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/png"), null)
            ok
        }
    }
}
