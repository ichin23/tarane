package org.ytm.app.update

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import org.ytm.app.core.Glass
import org.ytm.app.core.GlassButton
import org.ytm.app.core.GlowButton
import org.ytm.app.core.LocalGlass
import org.ytm.app.core.Motion
import org.ytm.app.core.Shapes
import org.ytm.app.core.SmoothCornerShape
import org.ytm.app.core.fadeEdges
import org.ytm.app.core.glassFill
import org.ytm.app.core.glassSurface
import org.ytm.app.core.grain
import org.ytm.app.core.pressable

private val CardShape = SmoothCornerShape(26.dp)

/** The update offer, and its download and install, as a frosted glass card over the active screen. */
@Composable
internal fun UpdateDialog() {
    val context = LocalContext.current
    val state by Updater.state.collectAsStateWithLifecycle()
    val shown by Updater.dialog.collectAsStateWithLifecycle()
    val currentUpdate = state.update
    var cached by remember { mutableStateOf<Update?>(null) }
    if (currentUpdate != null) cached = currentUpdate
    val visible = shown && currentUpdate != null
    val busy = state is UpdateState.Downloading || state is UpdateState.Installing

    BackHandler(enabled = visible) { if (!busy) Updater.hide() }

    val glass = LocalGlass.current
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(Motion.QUICK, easing = Motion.easeOut)),
        exit = fadeOut(tween(Motion.QUICK, easing = Motion.easeOut)),
    ) {
        val update = currentUpdate ?: cached ?: return@AnimatedVisibility
        val scrimInteraction = remember { MutableInteractionSource() }
        val cardInteraction = remember { MutableInteractionSource() }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = if (glass.dark) 0.60f else 0.36f))
                .clickable(scrimInteraction, indication = null) { if (!busy) Updater.hide() }
                .systemBarsPadding()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .animateEnterExit(
                        enter = scaleIn(initialScale = 0.94f, animationSpec = tween(Motion.STANDARD, easing = Motion.easeOut)),
                        exit = scaleOut(targetScale = 0.96f, animationSpec = tween(Motion.QUICK, easing = Motion.easeOut)),
                    )
                    .widthIn(max = 380.dp)
                    .fillMaxWidth()
                    .glassSurface(CardShape, strong = true)
                    .then(if (glass.dark) Modifier.grain(0.08f) else Modifier)
                    .drawBehind {
                        drawRect(
                            Brush.radialGradient(
                                colors = listOf(
                                    glass.glow.copy(alpha = if (glass.dark) 0.14f else 0.08f),
                                    Color.Transparent,
                                ),
                                center = Offset(size.width / 2f, 0f),
                                radius = size.width * 0.85f,
                            ),
                        )
                    }
                    .clickable(cardInteraction, indication = null) {},
            ) {
                // Header
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        "Software Update",
                        style = MaterialTheme.typography.titleLarge,
                        color = glass.ink,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        "Tarane ${update.version} is available to download.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = glass.inkDim,
                        textAlign = TextAlign.Center,
                    )
                    if (update.apk.size > 0 && !busy) {
                        Spacer(Modifier.height(4.dp))
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(glass.fill)
                                .border(1.dp, glass.hairline, CircleShape)
                                .padding(horizontal = 10.dp, vertical = 3.dp),
                        ) {
                            Text(
                                "%.1f MB".format(update.apk.size / 1048576.0),
                                style = MaterialTheme.typography.labelSmall,
                                color = glass.inkFaint,
                            )
                        }
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = glass.hairline)

                // Body
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp, vertical = 16.dp),
                ) {
                    when (val now = state) {
                        is UpdateState.Downloading -> DownloadProgress(now, glass)
                        is UpdateState.Installing -> InstallingNotice(glass)
                        is UpdateState.NeedsPermission -> StatusCallout(
                            "Android needs your permission first: turn on \"Allow from this source\" " +
                                "for Tarane on the page that opened, come back, and tap Download Now again.",
                            glass = glass,
                        )
                        is UpdateState.Failed -> StatusCallout(now.message, error = true, glass = glass)
                        else -> {
                            Text(
                                "What's new",
                                style = MaterialTheme.typography.labelMedium,
                                color = glass.inkFaint,
                            )
                            Spacer(Modifier.height(10.dp))
                            ReleaseNotes(update.notes, glass)
                        }
                    }
                }

                // Actions
                if (!busy) {
                    HorizontalDivider(thickness = 1.dp, color = glass.hairline)
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val failed = state is UpdateState.Failed
                        GlowButton(
                            text = if (failed) "Try Again" else "Download Now",
                            icon = if (failed) Icons.Rounded.Refresh else Icons.Rounded.Download,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Updater.install(context, update) }

                        GlassButton(
                            text = "Remind Me Later",
                            modifier = Modifier.fillMaxWidth(),
                        ) { Updater.later(context) }

                        if (!failed) {
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .pressable { Updater.skip(context) }
                                    .semantics { role = Role.Button }
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "Skip this version",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = glass.inkFaint,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadProgress(now: UpdateState.Downloading, glass: Glass) {
    val fraction = if (now.total > 0) (now.done.toFloat() / now.total).coerceIn(0f, 1f) else null
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "Downloading Tarane ${now.update.version}…",
            style = MaterialTheme.typography.titleSmall,
            color = glass.ink,
        )
        if (fraction != null) {
            val animated by animateFloatAsState(fraction, tween(Motion.QUICK, easing = Motion.easeOut), label = "dl")
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(glass.fillStrong),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(animated)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(glass.glow),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    "%.1f of %.1f MB".format(now.done / 1048576.0, now.total / 1048576.0),
                    style = MaterialTheme.typography.labelMedium,
                    color = glass.inkDim,
                )
                Text(
                    "${(fraction * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = glass.ink,
                )
            }
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                color = glass.glow,
                trackColor = glass.fillStrong,
                strokeCap = StrokeCap.Round,
            )
            Text(
                "%.1f MB downloaded".format(now.done / 1048576.0),
                style = MaterialTheme.typography.labelMedium,
                color = glass.inkDim,
            )
        }
    }
}

@Composable
private fun InstallingNotice(glass: Glass) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = glass.glow,
            )
            Text(
                "Ready to install",
                style = MaterialTheme.typography.titleSmall,
                color = glass.ink,
            )
        }
        Text(
            "Confirm the update in the window Android shows. Tarane restarts when it's done.",
            style = MaterialTheme.typography.bodyMedium,
            color = glass.inkDim,
        )
    }
}

@Composable
private fun StatusCallout(message: String, error: Boolean = false, glass: Glass) {
    val tint = if (error) MaterialTheme.colorScheme.error else glass.ink
    Box(
        Modifier
            .fillMaxWidth()
            .then(
                if (error) Modifier
                    .clip(Shapes.small)
                    .background(tint.copy(alpha = 0.12f))
                    .border(1.dp, tint.copy(alpha = 0.28f), Shapes.small)
                else Modifier.glassFill(Shapes.small),
            )
            .padding(14.dp),
    ) {
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = if (error) tint else glass.ink,
        )
    }
}

/** What's new in the update, from its release on GitHub, or a plain line when it says nothing. */
@Composable
private fun ReleaseNotes(notes: String, glass: Glass) {
    val blocks = remember(notes) { parseNotes(notes) }
    val scroll = rememberScrollState()
    val bodyStyle = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 300.dp)
            .then(if (scroll.maxValue > 0) Modifier.fadeEdges(14.dp) else Modifier)
            .verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (blocks.isEmpty()) {
            Text(
                "A newer version of Tarane is ready to install. Your library and downloads stay as they are.",
                style = bodyStyle,
                color = glass.inkDim,
            )
        }
        blocks.forEachIndexed { i, block ->
            when (block) {
                is NoteBlock.Image -> AsyncImage(
                    model = block.url,
                    contentDescription = block.alt.ifBlank { null },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp)
                        .clip(Shapes.art)
                        .border(1.dp, glass.hairline, Shapes.art),
                )
                is NoteBlock.Heading -> Text(
                    block.text,
                    Modifier.padding(top = if (i == 0) 0.dp else 6.dp),
                    style = MaterialTheme.typography.titleSmall,
                    color = glass.ink,
                )
                is NoteBlock.Bullet -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("•", style = bodyStyle, color = glass.inkDim)
                    Text(block.runs.annotated(glass), style = bodyStyle, color = glass.ink)
                }
                is NoteBlock.Paragraph -> Text(
                    block.runs.annotated(glass),
                    style = bodyStyle,
                    color = glass.ink,
                )
            }
        }
    }
}

private fun List<NoteRun>.annotated(glass: Glass): AnnotatedString = buildAnnotatedString {
    for (run in this@annotated) {
        when {
            run.code -> withStyle(
                SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.5.sp,
                    color = glass.ink,
                    background = glass.fillStrong,
                ),
            ) { append(" ${run.text} ") }
            run.bold -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = glass.ink)) {
                append(run.text)
            }
            else -> append(run.text)
        }
    }
}

/** What the Settings row says about updates. */
internal fun UpdateState.summary(): String = when (this) {
    UpdateState.Idle -> "Looks for a newer release of Tarane on GitHub"
    UpdateState.Checking -> "Checking…"
    UpdateState.UpToDate -> "Tarane is up to date"
    is UpdateState.Available -> "Tarane ${update.version} is out. Tap to update"
    is UpdateState.NeedsPermission -> "Allow Tarane to install apps, then tap to update"
    is UpdateState.Downloading -> "Downloading Tarane ${update.version}…"
    is UpdateState.Installing -> "Installing Tarane ${update.version}…"
    is UpdateState.Failed -> message
}
