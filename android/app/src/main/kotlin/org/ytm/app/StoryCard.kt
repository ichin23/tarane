package org.ytm.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.ytm.app.core.ArtAccent
import org.ytm.app.core.Covers
import org.ytm.app.core.Links
import org.ytm.app.core.SquareCrop
import org.ytm.app.core.vivid
import uniffi.ytm_ffi.Lyrics
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

internal enum class StoryBackdrop(val label: String) {
    COVER_MESH("Cover mesh"),
    DUSK("Dusk"),
    DARK("Dark"),
}

internal enum class StoryMode(val label: String) {
    SONG("Song"),
    LYRICS("Lyrics"),
}

internal data class StoryRequest(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val coverUrl: String? = null,
    val lyricLines: List<String> = emptyList(),
    val initialLyricIndex: Int? = null,
)

/** Contiguous selection of up to [MAX_LINES] lyric lines for a Story card. */
internal object LyricSelection {
    const val MAX_LINES = 4

    fun initial(lines: List<String>, index: Int?): IntRange? {
        if (index != null && index in lines.indices && lines[index].isNotBlank()) return index..index
        val first = lines.indexOfFirst { it.isNotBlank() }
        return if (first >= 0) first..first else null
    }

    fun toggle(current: IntRange?, tapped: Int, totalLines: Int): IntRange? {
        if (tapped !in 0 until totalLines) return current
        if (current == null) return tapped..tapped
        if (tapped == current.first && tapped == current.last) return current
        if (tapped == current.first) return (current.first + 1)..current.last
        if (tapped == current.last) return current.first..(current.last - 1)
        if (tapped in current) return tapped..tapped
        val expanded = min(current.first, tapped)..max(current.last, tapped)
        return if (expanded.last - expanded.first + 1 <= MAX_LINES) expanded else tapped..tapped
    }

    fun extractLines(lyrics: Lyrics?): List<String> {
        if (lyrics == null) return emptyList()
        if (lyrics.lines.isNotEmpty()) {
            return lyrics.lines.sortedBy { it.startMs }.map { it.text.trim() }.filter { it.isNotEmpty() }
        }
        return lyrics.plainText.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
    }
}

internal object StoryFormatting {
    fun quoteFontPx(lines: List<String>, canvasWidth: Int): Float {
        val scale = canvasWidth / 1080f
        val chars = lines.sumOf { it.length }
        val base = when {
            lines.size <= 2 && chars <= 48 -> 52f
            chars <= 100 -> 46f
            chars <= 170 -> 40f
            else -> 35f
        }
        return base * scale
    }

    fun caption(title: String, artist: String, videoId: String): String {
        val header = listOf(title.trim(), artist.trim()).filter { it.isNotEmpty() }.joinToString(" — ")
        val link = Links.song(videoId)
        return if (header.isEmpty()) link else "$header\n$link"
    }

    fun safeFileName(title: String): String {
        val slug = title.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(40)
        return if (slug.isEmpty()) "tarane-story.png" else "tarane-$slug.png"
    }
}

/**
 * Renders 9:16 PNG Story/Status cards off the main thread in Tarane's glass & dusk visual style.
 */
internal object StoryCardRenderer {
    const val WIDTH = 1080
    const val HEIGHT = 1920
    const val PREVIEW_WIDTH = 540
    const val PREVIEW_HEIGHT = 960

    private val MESH_ANCHORS = listOf(0.15f to 0.12f, 0.88f to 0.22f, 0.18f to 0.78f, 0.85f to 0.90f)
    private val DUSK_COLORS = intArrayOf(
        0xFF0B0A1A.toInt(),
        0xFF15112E.toInt(),
        0xFF2B1745.toInt(),
        0xFF5A2752.toInt(),
        0xFFA8435C.toInt(),
        0xFFE2735A.toInt(),
        0xFFFFB347.toInt(),
        0xFF3A1A3A.toInt(),
        0xFF0B0A1A.toInt(),
    )
    private val DUSK_STOPS = floatArrayOf(0.0f, 0.16f, 0.32f, 0.46f, 0.58f, 0.67f, 0.73f, 0.85f, 1.0f)

    private const val INK = 0xFFF6EFE9.toInt()
    private const val INK_DIM = 0xFFC9BCB3.toInt()
    private const val INK_FAINT = 0xFF8F8079.toInt()

    private val grainBitmap: Bitmap by lazy {
        val n = 96
        val random = Random(7)
        val pixels = IntArray(n * n) {
            val v = random.nextInt(256)
            (random.nextInt(40, 90) shl 24) or (v shl 16) or (v shl 8) or v
        }
        Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888)
    }

    suspend fun loadCover(context: Context, coverUrl: String?): Bitmap? {
        if (coverUrl.isNullOrBlank()) return null
        val request = ImageRequest.Builder(context)
            .data(coverUrl)
            .size(Covers.HUGE)
            .transformations(SquareCrop)
            .allowHardware(false)
            .build()
        return try {
            val result = context.imageLoader.execute(request) as? SuccessResult ?: return null
            val drawable = result.drawable
            val side = max(drawable.intrinsicWidth, drawable.intrinsicHeight).coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, side, side)
            drawable.draw(canvas)
            bitmap
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun render(
        context: Context,
        request: StoryRequest,
        cover: Bitmap?,
        mode: StoryMode,
        backdrop: StoryBackdrop,
        selectedLyrics: List<String>,
        width: Int = WIDTH,
        height: Int = HEIGHT,
    ): Bitmap = withContext(Dispatchers.Default) {
        val s = width / 1080f
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val extraBold = loadFont(context, R.font.inter_extrabold, Typeface.DEFAULT_BOLD)
        val semiBold = loadFont(context, R.font.inter_semibold, Typeface.DEFAULT_BOLD)
        val medium = loadFont(context, R.font.inter_medium, Typeface.DEFAULT)

        val accentInt = cover?.let(ArtAccent::of) ?: ArtAccent.DEFAULT
        val vividAccent = vivid(androidx.compose.ui.graphics.Color(accentInt)).toArgb()
        val meshInts = cover?.let(ArtAccent::mesh) ?: IntArray(4) { vividAccent }

        drawBackdrop(canvas, width.toFloat(), height.toFloat(), backdrop, vividAccent, meshInts)

        val cardW = 864f * s
        val cardLeft = (width - cardW) / 2f
        val cardPad = 68f * s
        val contentW = (cardW - cardPad * 2f).toInt().coerceAtLeast(1)

        val useLyrics = mode == StoryMode.LYRICS && selectedLyrics.isNotEmpty()
        if (useLyrics) {
            drawLyricsCard(
                context, canvas, request, cover, backdrop, vividAccent,
                selectedLyrics, extraBold, semiBold, medium,
                cardLeft, cardW, cardPad, contentW, height.toFloat(), width, s,
            )
        } else {
            drawSongCard(
                context, canvas, request, cover, vividAccent,
                extraBold, semiBold, medium,
                cardLeft, cardW, cardPad, contentW, height.toFloat(), s,
            )
        }
        bitmap
    }

    private fun drawBackdrop(
        canvas: Canvas,
        w: Float,
        h: Float,
        backdrop: StoryBackdrop,
        vividAccent: Int,
        meshInts: IntArray,
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        when (backdrop) {
            StoryBackdrop.COVER_MESH -> {
                canvas.drawColor(0xFF07050A.toInt())
                val reach = max(w, h) * 0.75f
                meshInts.forEachIndexed { i, color ->
                    val (ax, ay) = MESH_ANCHORS[i]
                    val cx = w * ax
                    val cy = h * ay
                    paint.shader = RadialGradient(
                        cx, cy, reach,
                        withAlpha(color, 217), withAlpha(color, 0),
                        Shader.TileMode.CLAMP,
                    )
                    canvas.drawRect(0f, 0f, w, h, paint)
                }
                paint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    intArrayOf(0x2E000000, 0x4D000000, 0x94000000.toInt()),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)
            }
            StoryBackdrop.DUSK -> {
                paint.shader = LinearGradient(0f, 0f, 0f, h, DUSK_COLORS, DUSK_STOPS, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, w, h, paint)
                val sunR = max(w, h) * 0.48f
                paint.shader = RadialGradient(
                    w * 0.66f, h * 0.72f, sunR,
                    intArrayOf(0x8CFFCC80.toInt(), 0x44FF8C5A, 0x00FF8C5A),
                    floatArrayOf(0f, 0.42f, 1f),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)
                paint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    intArrayOf(0x3D000000, 0x5E000000),
                    null,
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)
            }
            StoryBackdrop.DARK -> {
                canvas.drawColor(0xFF0B0707.toInt())
                paint.shader = RadialGradient(
                    w * 0.5f, h * 0.36f, w * 0.88f,
                    withAlpha(vividAccent, 64), withAlpha(vividAccent, 0),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)
            }
        }
        val grainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(grainBitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            alpha = 26
        }
        canvas.drawRect(0f, 0f, w, h, grainPaint)
    }

    private fun drawSongCard(
        context: Context,
        canvas: Canvas,
        request: StoryRequest,
        cover: Bitmap?,
        vividAccent: Int,
        extraBold: Typeface,
        semiBold: Typeface,
        medium: Typeface,
        cardLeft: Float,
        cardW: Float,
        cardPad: Float,
        contentW: Int,
        totalH: Float,
        s: Float,
    ) {
        val artSize = cardW - cardPad * 2f
        val titleText = request.title.ifBlank { "Untitled" }
        val artistText = request.artist
        val albumText = request.album?.trim()?.takeIf { it.isNotEmpty() && it != titleText }

        val titlePaint = textPaint(extraBold, 48f * s, INK, -0.03f)
        val artistPaint = textPaint(semiBold, 33f * s, INK_DIM, -0.01f)
        val albumPaint = textPaint(medium, 25f * s, INK_FAINT, 0f)

        val titleLayout = staticLayout(titleText, titlePaint, contentW, maxLines = 2, lineSpacingMult = 1.08f)
        val artistLayout = if (artistText.isNotBlank()) staticLayout(artistText, artistPaint, contentW, maxLines = 1) else null
        val albumLayout = albumText?.let { staticLayout(it, albumPaint, contentW, maxLines = 1) }

        val gapArtToText = 48f * s
        val gapTitleToArtist = 14f * s
        val gapArtistToAlbum = 10f * s
        val gapTextToDivider = 42f * s
        val dividerToFooter = 34f * s
        val footerH = 48f * s

        var contentH = artSize + gapArtToText + titleLayout.height
        if (artistLayout != null) contentH += gapTitleToArtist + artistLayout.height
        if (albumLayout != null) contentH += gapArtistToAlbum + albumLayout.height
        contentH += gapTextToDivider + dividerToFooter + footerH

        val cardH = (contentH + cardPad * 2f).coerceIn(920f * s, 1460f * s)
        val cardTop = (totalH - cardH) / 2f
        val cardBottom = cardTop + cardH
        val cardRight = cardLeft + cardW

        drawGlassCard(canvas, cardLeft, cardTop, cardRight, cardBottom, 52f * s, s)

        val x = cardLeft + cardPad
        var y = cardTop + cardPad

        drawCover(context, canvas, cover, x, y, artSize, 34f * s, s)
        y += artSize + gapArtToText

        drawLayout(canvas, titleLayout, x, y)
        y += titleLayout.height
        if (artistLayout != null) {
            y += gapTitleToArtist
            drawLayout(canvas, artistLayout, x, y)
            y += artistLayout.height
        }
        if (albumLayout != null) {
            y += gapArtistToAlbum
            drawLayout(canvas, albumLayout, x, y)
        }

        val dividerY = cardBottom - cardPad - footerH - dividerToFooter
        drawDivider(canvas, x, cardRight - cardPad, dividerY, s)
        drawFooter(context, canvas, x, cardRight - cardPad, dividerY + dividerToFooter, footerH, vividAccent, semiBold, medium, s, rightLabel = "Listening on Tarane")
    }

    private fun drawLyricsCard(
        context: Context,
        canvas: Canvas,
        request: StoryRequest,
        cover: Bitmap?,
        backdrop: StoryBackdrop,
        vividAccent: Int,
        selectedLyrics: List<String>,
        extraBold: Typeface,
        semiBold: Typeface,
        medium: Typeface,
        cardLeft: Float,
        cardW: Float,
        cardPad: Float,
        contentW: Int,
        totalH: Float,
        canvasWidth: Int,
        s: Float,
    ) {
        val thumbSize = 124f * s
        val headerGap = 28f * s
        val headerTextW = (contentW - thumbSize - headerGap).toInt().coerceAtLeast(1)

        val headerTitlePaint = textPaint(extraBold, 33f * s, INK, -0.02f)
        val headerArtistPaint = textPaint(medium, 26f * s, INK_DIM, 0f)
        val headerTitle = staticLayout(request.title.ifBlank { "Untitled" }, headerTitlePaint, headerTextW, maxLines = 2, lineSpacingMult = 1.08f)
        val headerArtist = if (request.artist.isNotBlank()) staticLayout(request.artist, headerArtistPaint, headerTextW, maxLines = 1) else null
        val headerTextH = headerTitle.height + (headerArtist?.let { 8f * s + it.height } ?: 0f)
        val headerH = max(thumbSize, headerTextH)

        val barW = 7f * s
        val barGap = 28f * s
        val quoteW = (contentW - barW - barGap).toInt().coerceAtLeast(1)
        val quotePaint = textPaint(extraBold, StoryFormatting.quoteFontPx(selectedLyrics, canvasWidth), INK, -0.025f)
        val quoteLayouts = selectedLyrics.map { staticLayout(it, quotePaint, quoteW, maxLines = 3, lineSpacingMult = 1.15f) }
        val lineGap = 18f * s
        val quoteBlockH = quoteLayouts.sumOf { it.height } + lineGap * (quoteLayouts.size - 1).coerceAtLeast(0)

        val gapHeaderToDivider = 36f * s
        val gapDividerToQuote = 44f * s
        val gapQuoteToDivider = 48f * s
        val dividerToFooter = 34f * s
        val footerH = 48f * s

        val contentH = headerH + gapHeaderToDivider + gapDividerToQuote + quoteBlockH + gapQuoteToDivider + dividerToFooter + footerH
        val cardH = (contentH + cardPad * 2f).coerceIn(760f * s, 1480f * s)
        val cardTop = (totalH - cardH) / 2f
        val cardBottom = cardTop + cardH
        val cardRight = cardLeft + cardW

        drawGlassCard(canvas, cardLeft, cardTop, cardRight, cardBottom, 52f * s, s)

        val x = cardLeft + cardPad
        var y = cardTop + cardPad

        drawCover(context, canvas, cover, x, y + (headerH - thumbSize) / 2f, thumbSize, 22f * s, s)
        val textStartY = y + (headerH - headerTextH) / 2f
        drawLayout(canvas, headerTitle, x + thumbSize + headerGap, textStartY)
        if (headerArtist != null) {
            drawLayout(canvas, headerArtist, x + thumbSize + headerGap, textStartY + headerTitle.height + 8f * s)
        }

        y += headerH + gapHeaderToDivider
        drawDivider(canvas, x, cardRight - cardPad, y, s)
        y += gapDividerToQuote

        val quoteTop = y
        val quoteBottom = quoteTop + quoteBlockH
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            if (backdrop == StoryBackdrop.DUSK) {
                shader = LinearGradient(
                    x, quoteTop, x, quoteBottom,
                    0xFFFFB347.toInt(), 0xFFFF5C8A.toInt(),
                    Shader.TileMode.CLAMP,
                )
            } else {
                color = vividAccent
            }
        }
        canvas.drawRoundRect(RectF(x, quoteTop + 4f * s, x + barW, quoteBottom - 4f * s), barW / 2f, barW / 2f, barPaint)

        var lineY = quoteTop
        val quoteX = x + barW + barGap
        quoteLayouts.forEachIndexed { idx, layout ->
            drawLayout(canvas, layout, quoteX, lineY)
            lineY += layout.height
            if (idx < quoteLayouts.lastIndex) lineY += lineGap
        }

        val footerDividerY = cardBottom - cardPad - footerH - dividerToFooter
        drawDivider(canvas, x, cardRight - cardPad, footerDividerY, s)
        drawFooter(context, canvas, x, cardRight - cardPad, footerDividerY + dividerToFooter, footerH, vividAccent, semiBold, medium, s, rightLabel = "Lyrics")
    }

    private fun drawGlassCard(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float,
        s: Float,
    ) {
        val path = smoothRoundedRectPath(left, top, right, bottom, radius)

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x55000000
            setShadowLayer(42f * s, 0f, 24f * s, 0x99000000.toInt())
        }
        canvas.drawPath(path, shadowPaint)

        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x96120B0B.toInt()
        }
        canvas.drawPath(path, basePaint)

        val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                left, top, right, bottom,
                0x1AFFF0E6, 0x0AFFF0E6,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawPath(path, tintPaint)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f * s
            shader = LinearGradient(
                left, top, left, bottom,
                0x3BFFECE1, 0x1CFFECE1,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawPath(path, strokePaint)
    }

    private fun drawCover(
        context: Context,
        canvas: Canvas,
        cover: Bitmap?,
        left: Float,
        top: Float,
        size: Float,
        radius: Float,
        s: Float,
    ) {
        val path = smoothRoundedRectPath(left, top, left + size, top + size, radius)
        val save = canvas.save()
        canvas.clipPath(path)
        if (cover != null) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(cover, null, RectF(left, top, left + size, top + size), paint)
        } else {
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1A1214.toInt() }
            canvas.drawRect(left, top, left + size, top + size, bg)
            ContextCompat.getDrawable(context, R.drawable.tarane_icon_foreground)?.let { mark ->
                val pad = (size * 0.2f).toInt()
                mark.setBounds(
                    (left + pad).toInt(),
                    (top + pad).toInt(),
                    (left + size - pad).toInt(),
                    (top + size - pad).toInt(),
                )
                mark.draw(canvas)
            }
        }
        canvas.restoreToCount(save)

        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * s
            color = 0x24FFECE1
        }
        canvas.drawPath(path, border)
    }

    private fun drawDivider(canvas: Canvas, left: Float, right: Float, y: Float, s: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x1FFFECF0
            strokeWidth = 1.5f * s
        }
        canvas.drawLine(left, y, right, y, paint)
    }

    private fun drawFooter(
        context: Context,
        canvas: Canvas,
        left: Float,
        right: Float,
        top: Float,
        height: Float,
        vividAccent: Int,
        semiBold: Typeface,
        medium: Typeface,
        s: Float,
        rightLabel: String,
    ) {
        val iconSize = 46f * s
        val iconTop = top + (height - iconSize) / 2f
        val badgePath = smoothRoundedRectPath(left, iconTop, left + iconSize, iconTop + iconSize, 13f * s)
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1A1214.toInt() }
        canvas.drawPath(badgePath, badgePaint)
        val badgeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f * s
            color = 0x26FFECE1
        }
        canvas.drawPath(badgePath, badgeBorder)

        ContextCompat.getDrawable(context, R.drawable.tarane_icon_foreground)?.let { mark ->
            val pad = (-4f * s).toInt()
            mark.setBounds(
                (left + pad).toInt(),
                (iconTop + pad).toInt(),
                (left + iconSize - pad).toInt(),
                (iconTop + iconSize - pad).toInt(),
            )
            mark.draw(canvas)
        }

        val brandPaint = textPaint(semiBold, 27f * s, withAlpha(INK, 230), -0.02f)
        val brandY = top + height / 2f - (brandPaint.descent() + brandPaint.ascent()) / 2f
        canvas.drawText("Tarane", left + iconSize + 14f * s, brandY, brandPaint)

        val tagPaint = textPaint(medium, 22f * s, withAlpha(INK_DIM, 190), 0f)
        val tagW = tagPaint.measureText(rightLabel)
        val tagY = top + height / 2f - (tagPaint.descent() + tagPaint.ascent()) / 2f
        canvas.drawText(rightLabel, right - tagW, tagY, tagPaint)

        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = vividAccent }
        canvas.drawCircle(right - tagW - 14f * s, top + height / 2f, 4.5f * s, dotPaint)
    }

    private fun smoothRoundedRectPath(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float,
        smoothing: Float = 0.6f,
    ): Path {
        val w = right - left
        val h = bottom - top
        val half = min(w, h) / 2f
        val r = min(radius, half)
        val p = min(r * (1f + smoothing), half)
        val c = p * (0.5523f + 0.25f * smoothing)
        return Path().apply {
            moveTo(left + p, top)
            lineTo(right - p, top)
            cubicTo(right - p + c, top, right, top + p - c, right, top + p)
            lineTo(right, bottom - p)
            cubicTo(right, bottom - p + c, right - p + c, bottom, right - p, bottom)
            lineTo(left + p, bottom)
            cubicTo(left + p - c, bottom, left, bottom - p + c, left, bottom - p)
            lineTo(left, top + p)
            cubicTo(left, top + p - c, left + p - c, top, left + p, top)
            close()
        }
    }

    private fun textPaint(typeface: Typeface, sizePx: Float, color: Int, letterSpacingEm: Float) =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            this.typeface = typeface
            textSize = sizePx
            this.color = color
            letterSpacing = letterSpacingEm
        }

    private fun staticLayout(
        text: String,
        paint: TextPaint,
        width: Int,
        maxLines: Int,
        lineSpacingMult: Float = 1f,
    ): StaticLayout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setLineSpacing(0f, lineSpacingMult)
        .setIncludePad(false)
        .setMaxLines(maxLines)
        .setEllipsize(TextUtils.TruncateAt.END)
        .build()

    private fun drawLayout(canvas: Canvas, layout: StaticLayout, x: Float, y: Float) {
        val save = canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restoreToCount(save)
    }

    private fun loadFont(context: Context, id: Int, fallback: Typeface): Typeface = try {
        ResourcesCompat.getFont(context, id) ?: fallback
    } catch (_: Exception) {
        fallback
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)
}
