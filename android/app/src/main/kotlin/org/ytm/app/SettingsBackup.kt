package org.ytm.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.ytm.app.core.LoadState
import org.ytm.app.core.PlaybackSettings
import org.ytm.app.core.load

@Composable
internal fun SettingsBackup(settings: PlaybackSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val result = load {
                val file = settings.exportPreferences()
                withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(file) }
                }
            }
            message = (result as? LoadState.Failed)?.message ?: "Settings exported"
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val result = load {
                val file = withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                        val buffer = ByteArray(65_537)
                        var size = 0
                        while (size < buffer.size) {
                            val read = input.read(buffer, size, buffer.size - size)
                            if (read <= 0) break
                            size += read
                        }
                        buffer.copyOf(size)
                    }
                }
                require(file.size <= 65_536) { "This settings file is too large." }
                settings.importPreferences(file.decodeToString())
            }
            message = (result as? LoadState.Failed)?.message ?: "Settings imported"
        }
    }
    SettingsGroup("Settings backup") {
        SettingAction("Export settings", "Save playback and appearance preferences to a file") {
            export.launch("tarane-settings.json")
        }
        SettingAction("Import settings", "Apply the preferences in a Tarane settings file") {
            restore.launch(arrayOf("application/json", "text/plain"))
        }
        message?.let { org.ytm.app.core.MessageRow(it) }
    }
}
