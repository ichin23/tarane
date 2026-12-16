package org.ytm.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.ytm.app.core.Dimens
import org.ytm.app.core.GlassChip
import org.ytm.app.core.Links
import org.ytm.app.core.LocalGlass
import org.ytm.app.core.PillSegmentedControl
import org.ytm.app.core.Shapes
import org.ytm.app.core.glassFill
import kotlin.math.absoluteValue

private enum class BusyAction {
    INSTAGRAM,
    WHATSAPP,
    SAVE,
    MORE,
}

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
    val styles = remember { StoryBackdrop.entries }

    val hasLyrics = request.lyricLines.isNotEmpty()
    var mode by remember(request) {
        mutableStateOf(if (request.initialLyricIndex != null && hasLyrics) StoryMode.LYRICS else StoryMode.SONG)
    }
    val pagerState = rememberPagerState(initialPage = 0) { styles.size }
    val activeStyle = styles[pagerState.currentPage]
    var selection by remember(request) {
        mutableStateOf(LyricSelection.initial(request.lyricLines, request.initialLyricIndex))
    }
    var coverBitmap by remember(request.coverUrl) { mutableStateOf<Bitmap?>(null) }
    var coverLoaded by remember(request.coverUrl) { mutableStateOf(false) }
    var previews by remember { mutableStateOf<Map<StoryBackdrop, Bitmap>>(emptyMap()) }
    var busyAction by remember { mutableStateOf<BusyAction?>(null) }

    val selectedLines = remember(selection, request.lyricLines) {
        val range = selection ?: return@remember emptyList()
        range.mapNotNull { request.lyricLines.getOrNull(it) }
    }

    LaunchedEffect(request.coverUrl) {
        coverLoaded = false
        coverBitmap = StoryCardRenderer.loadCover(context, request.coverUrl)
        coverLoaded = true
    }

    LaunchedEffect(request, coverLoaded, coverBitmap, mode, selectedLines) {
        val current = styles[pagerState.currentPage]
        val first = StoryCardRenderer.render(
            context = context,
            request = request,
            cover = coverBitmap,
            mode = mode,
            backdrop = current,
            selectedLyrics = selectedLines,
            width = StoryCardRenderer.PREVIEW_WIDTH,
            height = StoryCardRenderer.PREVIEW_HEIGHT,
        )
        previews = previews + (current to first)

        val rest = coroutineScope {
            styles.filter { it != current }.map { style ->
                async {
                    style to StoryCardRenderer.render(
                        context = context,
                        request = request,
                        cover = coverBitmap,
                        mode = mode,
                        backdrop = style,
                        selectedLyrics = selectedLines,
                        width = StoryCardRenderer.PREVIEW_WIDTH,
                        height = StoryCardRenderer.PREVIEW_HEIGHT,
                    )
                }
            }.awaitAll()
        }
        previews = buildMap {
            put(current, first)
            rest.forEach { (style, bmp) -> put(style, bmp) }
        }
    }

    fun exportAndRun(target: BusyAction, action: suspend (Bitmap) -> Unit) {
        if (busyAction != null) return
        busyAction = target
        scope.launch {
            try {
                val cover = if (coverLoaded) coverBitmap else StoryCardRenderer.loadCover(context, request.coverUrl)
                val full = StoryCardRenderer.render(
                    context = context,
                    request = request,
                    cover = cover,
                    mode = mode,
                    backdrop = activeStyle,
                    selectedLyrics = selectedLines,
                    width = StoryCardRenderer.WIDTH,
                    height = StoryCardRenderer.HEIGHT,
                )
                action(full)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onMessage("Could not prepare share image.")
            } finally {
                busyAction = null
            }
        }
    }

    fun exportInstagram() {
        if (busyAction != null) return
        busyAction = BusyAction.INSTAGRAM
        scope.launch {
            try {
                val cover = if (coverLoaded) coverBitmap else StoryCardRenderer.loadCover(context, request.coverUrl)
                val assets = StoryCardRenderer.renderForInstagram(
                    context = context,
                    request = request,
                    cover = cover,
                    mode = mode,
                    backdrop = activeStyle,
                    selectedLyrics = selectedLines,
                )
                val (stickerUri, backgroundUri) = StoryShare.writeInstagramAssets(context, assets)
                if (StoryShare.openInstagramStory(
                        context = context,
                        stickerUri = stickerUri,
                        backgroundUri = backgroundUri,
                        topBackgroundColor = assets.topBackgroundColor,
                        bottomBackgroundColor = assets.bottomBackgroundColor,
                    )
                ) {
                    close()
                } else {
                    onMessage("Could not open Instagram Stories.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                onMessage("Could not prepare share image.")
            } finally {
                busyAction = null
            }
        }
    }

    fun saveStory() = exportAndRun(BusyAction.SAVE) { full ->
        if (StoryShare.saveToGallery(context, full, request.title)) {
            onMessage("Saved to Pictures/Tarane.")
            close()
        } else {
            onMessage("Could not save share image.")
        }
    }

    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) saveStory()
        else onMessage("Storage permission is required to save images on this Android version.")
    }

    val subtitle = remember(request.title, request.artist) {
        listOf(request.title.trim(), request.artist.trim()).filter { it.isNotEmpty() }.joinToString(" · ")
    }
    val caption = remember(request) { StoryFormatting.caption(request.title, request.artist, request.videoId) }
    val link = remember(request.videoId) { Links.song(request.videoId) }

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
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(
                Modifier.padding(horizontal = Dimens.gutter),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text("Share", style = MaterialTheme.typography.titleLarge, color = glass.ink)
                if (subtitle.isNotEmpty()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = glass.inkDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val cardHeight = 296.dp
                val cardWidth = cardHeight * (9f / 16f)
                val sidePadding = ((maxWidth - cardWidth) / 2).coerceAtLeast(Dimens.gutter)
                HorizontalPager(
                    state = pagerState,
                    pageSize = PageSize.Fixed(cardWidth),
                    contentPadding = PaddingValues(horizontal = sidePadding),
                    pageSpacing = 14.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) { page ->
                    val style = styles[page]
                    val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                        .absoluteValue.coerceIn(0f, 1f)
                    val scale = 1f - 0.10f * pageOffset
                    val alpha = 1f - 0.32f * pageOffset
                    val isSelected = page == pagerState.currentPage
                    val frame = previews[style]

                    Box(
                        Modifier
                            .height(cardHeight)
                            .aspectRatio(9f / 16f)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                this.alpha = alpha
                            }
                            .clip(Shapes.card)
                            .background(glass.fill)
                            .border(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) glass.glow.copy(alpha = 0.55f) else glass.hairline,
                                shape = Shapes.card,
                            )
                            .clickable(enabled = !isSelected) {
                                scope.launch { pagerState.animateScrollToPage(page) }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (frame != null) {
                            Image(
                                bitmap = frame.asImageBitmap(),
                                contentDescription = "${style.label} share card preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.dp, color = glass.glow)
                        }
                    }
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = Dimens.gutter),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                styles.forEachIndexed { index, style ->
                    GlassChip(style.label, selected = pagerState.currentPage == index) {
                        scope.launch { pagerState.animateScrollToPage(index) }
                    }
                }
            }

            if (hasLyrics) {
                PillSegmentedControl(
                    options = StoryMode.entries.map { it.label },
                    selected = mode.ordinal,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.gutter),
                ) { index ->
                    mode = StoryMode.entries[index]
                }
            }

            if (mode == StoryMode.LYRICS && hasLyrics) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = Dimens.gutter)
                        .glassFill(Shapes.card).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Tap to select up to ${LyricSelection.MAX_LINES} lines",
                        style = MaterialTheme.typography.labelMedium,
                        color = glass.inkDim,
                    )
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 140.dp).verticalScroll(rememberScrollState()),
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

            HorizontalDivider(
                Modifier.padding(horizontal = Dimens.gutter, vertical = 2.dp),
                color = glass.hairline,
            )

            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = Dimens.gutter),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.Top,
            ) {
                if (availability.instagramStories) {
                    ShareDrawableAction(
                        label = "Stories",
                        iconRes = R.drawable.ic_share_instagram,
                        backgroundBrush = Brush.linearGradient(
                            listOf(
                                Color(0xFFF58529).copy(alpha = 0.28f),
                                Color(0xFFDD2A7B).copy(alpha = 0.28f),
                                Color(0xFF8134AF).copy(alpha = 0.28f),
                            ),
                        ),
                        borderColor = Color(0xFFDD2A7B).copy(alpha = 0.45f),
                        loading = busyAction == BusyAction.INSTAGRAM,
                        enabled = busyAction == null,
                        onClick = ::exportInstagram,
                    )
                }

                val waPkg = availability.whatsAppPackage
                if (waPkg != null) {
                    ShareDrawableAction(
                        label = "WhatsApp",
                        iconRes = R.drawable.ic_share_whatsapp,
                        backgroundColor = Color(0xFF25D366).copy(alpha = 0.22f),
                        borderColor = Color(0xFF25D366).copy(alpha = 0.45f),
                        loading = busyAction == BusyAction.WHATSAPP,
                        enabled = busyAction == null,
                    ) {
                        exportAndRun(BusyAction.WHATSAPP) { full ->
                            val uri = StoryShare.writeCachePng(context, full)
                            if (StoryShare.openWhatsApp(context, waPkg, uri, caption)) close()
                            else onMessage("Could not open WhatsApp.")
                        }
                    }
                }

                ShareVectorAction(
                    label = "Copy link",
                    icon = Icons.Filled.Link,
                    loading = false,
                    enabled = busyAction == null,
                ) {
                    StoryShare.copyLink(context, request.title, link)
                    onMessage("Link copied.")
                    close()
                }

                ShareVectorAction(
                    label = "Save",
                    icon = Icons.Filled.Download,
                    loading = busyAction == BusyAction.SAVE,
                    enabled = busyAction == null,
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

                ShareVectorAction(
                    label = "More",
                    icon = Icons.Filled.Share,
                    loading = busyAction == BusyAction.MORE,
                    enabled = busyAction == null,
                ) {
                    exportAndRun(BusyAction.MORE) { full ->
                        val uri = StoryShare.writeCachePng(context, full)
                        StoryShare.openSystemChooser(context, uri, request.title, caption)
                        close()
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareVectorAction(
    label: String,
    icon: ImageVector,
    loading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val glass = LocalGlass.current
    ShareActionShell(
        label = label,
        backgroundModifier = Modifier.glassFill(CircleShape, strong = true),
        loading = loading,
        enabled = enabled,
        onClick = onClick,
    ) {
        Icon(icon, contentDescription = label, tint = glass.ink, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun ShareDrawableAction(
    label: String,
    @DrawableRes iconRes: Int,
    backgroundColor: Color? = null,
    backgroundBrush: Brush? = null,
    borderColor: Color,
    loading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val glass = LocalGlass.current
    val bgMod = Modifier
        .clip(CircleShape)
        .then(
            when {
                backgroundBrush != null -> Modifier.background(backgroundBrush)
                backgroundColor != null -> Modifier.background(backgroundColor)
                else -> Modifier.background(glass.fillStrong)
            },
        )
        .border(1.dp, borderColor, CircleShape)
    ShareActionShell(
        label = label,
        backgroundModifier = bgMod,
        loading = loading,
        enabled = enabled,
        onClick = onClick,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = label,
            tint = glass.ink,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun ShareActionShell(
    label: String,
    backgroundModifier: Modifier,
    loading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    val glass = LocalGlass.current
    Column(
        modifier = Modifier
            .width(68.dp)
            .alpha(if (enabled || loading) 1f else 0.45f)
            .clip(Shapes.small)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier.size(52.dp).then(backgroundModifier),
            contentAlignment = Alignment.Center,
        ) {
            if (loading) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = glass.ink)
            } else {
                icon()
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = glass.inkDim,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
