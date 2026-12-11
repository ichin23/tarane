package org.ytm.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.ytm.app.core.Dimens
import org.ytm.app.core.GlassButton
import org.ytm.app.core.GlassChip
import org.ytm.app.core.GlowButton
import org.ytm.app.core.Links
import org.ytm.app.core.LocalGlass
import org.ytm.app.core.PillSegmentedControl
import org.ytm.app.core.Shapes
import org.ytm.app.core.glassFill
import org.ytm.app.core.share

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StoryShareSheet(
    request: StoryRequest,
    onMessage: (String) -> Unit,
    close: () -> Unit,
) {
    val glass = LocalGlass.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val availability = remember(context) { StoryShare.detect(context) }

    val hasLyrics = request.lyricLines.isNotEmpty()
    var mode by remember(request) {
        mutableStateOf(if (request.initialLyricIndex != null && hasLyrics) StoryMode.LYRICS else StoryMode.SONG)
    }
    var backdrop by remember { mutableStateOf(StoryBackdrop.COVER_MESH) }
    var selection by remember(request) {
        mutableStateOf(LyricSelection.initial(request.lyricLines, request.initialLyricIndex))
    }
    var coverBitmap by remember(request.coverUrl) { mutableStateOf<Bitmap?>(null) }
    var coverLoaded by remember(request.coverUrl) { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }

    val selectedLines = remember(selection, request.lyricLines) {
        val range = selection ?: return@remember emptyList()
        range.mapNotNull { request.lyricLines.getOrNull(it) }
    }

    LaunchedEffect(request.coverUrl) {
        coverLoaded = false
        coverBitmap = StoryCardRenderer.loadCover(context, request.coverUrl)
        coverLoaded = true
    }

    LaunchedEffect(request, coverLoaded, coverBitmap, mode, backdrop, selectedLines) {
        preview = StoryCardRenderer.render(
            context = context,
            request = request,
            cover = coverBitmap,
            mode = mode,
            backdrop = backdrop,
            selectedLyrics = selectedLines,
            width = StoryCardRenderer.PREVIEW_WIDTH,
            height = StoryCardRenderer.PREVIEW_HEIGHT,
        )
    }

    fun exportAndRun(action: suspend (Bitmap) -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val cover = if (coverLoaded) coverBitmap else StoryCardRenderer.loadCover(context, request.coverUrl)
                val full = StoryCardRenderer.render(
                    context = context,
                    request = request,
                    cover = cover,
                    mode = mode,
                    backdrop = backdrop,
                    selectedLyrics = selectedLines,
                    width = StoryCardRenderer.WIDTH,
                    height = StoryCardRenderer.HEIGHT,
                )
                action(full)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onMessage("Could not prepare Story image.")
            } finally {
                busy = false
            }
        }
    }

    fun saveStory() = exportAndRun { full ->
        if (StoryShare.saveToGallery(context, full, request.title)) {
            onMessage("Saved to Pictures/Tarane.")
            close()
        } else {
            onMessage("Could not save Story image.")
        }
    }

    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) saveStory()
        else onMessage("Storage permission is required to save images on this Android version.")
    }

    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = glass.raised,
        contentColor = glass.ink,
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 4.dp).size(36.dp, 4.dp).background(glass.hairlineStrong, CircleShape))
        },
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .drawBehind {
                    drawRect(
                        Brush.radialGradient(
                            listOf(glass.glow.copy(alpha = 0.22f), Color.Transparent),
                            center = Offset(size.width * 0.15f, 0f),
                            radius = size.width * 0.8f,
                        ),
                    )
                }
                .padding(horizontal = Dimens.gutter)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Share to Story", style = MaterialTheme.typography.titleLarge, color = glass.ink)
                Text(
                    "9:16 card for Stories & Status",
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.inkDim,
                )
            }

            Box(
                Modifier.height(310.dp).aspectRatio(9f / 16f).align(Alignment.CenterHorizontally)
                    .clip(Shapes.card)
                    .background(glass.fill)
                    .border(1.dp, glass.hairlineStrong, Shapes.card),
                contentAlignment = Alignment.Center,
            ) {
                val frame = preview
                if (frame != null) {
                    Image(
                        bitmap = frame.asImageBitmap(),
                        contentDescription = "Story card preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp, color = glass.glow)
                }
            }

            if (hasLyrics) {
                PillSegmentedControl(
                    options = StoryMode.entries.map { it.label },
                    selected = mode.ordinal,
                    modifier = Modifier.fillMaxWidth(),
                ) { index ->
                    mode = StoryMode.entries[index]
                }
            }

            if (mode == StoryMode.LYRICS && hasLyrics) {
                Column(
                    Modifier.fillMaxWidth().glassFill(Shapes.card).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Tap to select up to ${LyricSelection.MAX_LINES} lines",
                        style = MaterialTheme.typography.labelMedium,
                        color = glass.inkDim,
                    )
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 156.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        request.lyricLines.forEachIndexed { index, line ->
                            val picked = selection?.contains(index) == true
                            Text(
                                text = line,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (picked) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (picked) glass.ink else glass.inkDim,
                                modifier = Modifier.fillMaxWidth()
                                    .clip(Shapes.small)
                                    .then(
                                        if (picked) {
                                            Modifier.background(glass.glow.copy(alpha = 0.22f))
                                                .border(1.dp, glass.glow.copy(alpha = 0.45f), Shapes.small)
                                        } else Modifier,
                                    )
                                    .clickable {
                                        selection = LyricSelection.toggle(selection, index, request.lyricLines.size)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                StoryBackdrop.entries.forEach { style ->
                    GlassChip(style.label, selected = backdrop == style) { backdrop = style }
                }
            }

            val caption = remember(request) { StoryFormatting.caption(request.title, request.artist, request.videoId) }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (availability.instagramStories) {
                    GlowButton(
                        text = "Instagram Stories",
                        icon = Icons.Filled.AutoAwesome,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                    ) {
                        exportAndRun { full ->
                            val uri = StoryShare.writeCachePng(context, full)
                            if (StoryShare.openInstagramStory(context, uri)) close()
                            else onMessage("Could not open Instagram Stories.")
                        }
                    }
                }

                val waPkg = availability.whatsAppPackage
                if (waPkg != null) {
                    val shareWa = {
                        exportAndRun { full ->
                            val uri = StoryShare.writeCachePng(context, full)
                            if (StoryShare.openWhatsApp(context, waPkg, uri, caption)) close()
                            else onMessage("Could not open WhatsApp.")
                        }
                    }
                    if (!availability.instagramStories) {
                        GlowButton(
                            text = "WhatsApp Status",
                            icon = Icons.Filled.Share,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy,
                            onClick = shareWa,
                        )
                    } else {
                        GlassButton(
                            text = "WhatsApp",
                            icon = Icons.Filled.Share,
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy,
                            onClick = shareWa,
                        )
                    }
                }

                val openMore = {
                    exportAndRun { full ->
                        val uri = StoryShare.writeCachePng(context, full)
                        StoryShare.openSystemChooser(context, uri, request.title, caption)
                        close()
                    }
                }
                if (!availability.instagramStories && waPkg == null) {
                    GlowButton(
                        text = "Share image",
                        icon = Icons.Filled.Share,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        onClick = openMore,
                    )
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton(
                        text = "Save",
                        icon = Icons.Filled.Download,
                        modifier = Modifier.weight(1f),
                        enabled = !busy,
                    ) {
                        if (Build.VERSION.SDK_INT < 29 &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                            != PackageManager.PERMISSION_GRANTED
                        ) {
                            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        } else {
                            saveStory()
                        }
                    }
                    if (availability.instagramStories || waPkg != null) {
                        GlassButton(
                            text = "More apps",
                            icon = Icons.Filled.Share,
                            modifier = Modifier.weight(1f),
                            enabled = !busy,
                            onClick = openMore,
                        )
                    } else {
                        GlassButton(
                            text = "Share link",
                            icon = Icons.Filled.Link,
                            modifier = Modifier.weight(1f),
                            enabled = !busy,
                        ) {
                            share(context, request.title, Links.song(request.videoId))
                            close()
                        }
                    }
                }

                if (availability.instagramStories || waPkg != null) {
                    GlassButton(
                        text = "Share link",
                        icon = Icons.Filled.Link,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                    ) {
                        share(context, request.title, Links.song(request.videoId))
                        close()
                    }
                }
            }
        }
    }
}
