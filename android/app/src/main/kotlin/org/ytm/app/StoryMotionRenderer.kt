package org.ytm.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import java.text.Bidi
import java.text.BreakIterator
import kotlin.math.roundToInt

/**
 * Reusable offscreen scene for rendering frames of Figma "Instagram story - 3" at any timestamp.
 *
 * Heavy work (scaling cover/vinyl, preparing backdrop, computing StaticLayout + glyph positions)
 * is performed once on creation so per-frame [drawFrame] runs fast for both 60fps preview and
 * 30fps MP4 encoding.
 */
internal class StoryMotionScene private constructor(
    val width: Int,
    val height: Int,
    private val scale: Float,
    private val backdropBitmap: Bitmap,
    private val coverBitmap: Bitmap,
    private val vinylBitmap: Bitmap?,
    private val titleBlock: AnimatedTextBlock,
    private val artistBlock: AnimatedTextBlock,
) {
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val charPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val blurCache = HashMap<Int, BlurMaskFilter>()

    private val groupX = StoryMotionTimeline.GROUP_X * scale
    private val groupY = StoryMotionTimeline.GROUP_Y * scale
    private val groupSize = StoryMotionTimeline.GROUP_SIZE * scale
    private val groupCenterX = groupX + groupSize * 0.5f
    private val groupCenterY = groupY + groupSize * 0.5f

    fun drawFrame(canvas: Canvas, timeMs: Float) {
        if (backdropBitmap.isRecycled || coverBitmap.isRecycled) return
        val state = StoryMotionTimeline.evaluate(timeMs)

        // 1. Dimmed full-bleed cover backdrop (Figma frame fill opacity 0.5 over #1E1E1E).
        canvas.drawBitmap(backdropBitmap, 0f, 0f, null)

        // 2. Group 1 (vinyl disc behind album cover), sharing translation + fly-in rotation.
        val groupSave = canvas.save()
        canvas.translate(state.groupTranslateX * scale, state.groupTranslateY * scale)
        canvas.rotate(state.groupRotationDeg, groupCenterX, groupCenterY)

        if (vinylBitmap != null && !vinylBitmap.isRecycled) {
            val vinylSave = canvas.save()
            canvas.translate(state.vinylTranslateX * scale, 0f)
            canvas.rotate(state.vinylRotationDeg, groupCenterX, groupCenterY)
            canvas.drawBitmap(vinylBitmap, groupX, groupY, bitmapPaint)
            canvas.restoreToCount(vinylSave)
        }

        canvas.drawBitmap(coverBitmap, groupX, groupY, bitmapPaint)
        canvas.restoreToCount(groupSave)

        // 3. Title and artist character-stagger reveal animations.
        drawAnimatedText(
            canvas = canvas,
            block = titleBlock,
            timeMs = timeMs,
            startMs = StoryMotionTimeline.TITLE_START_MS,
            presetDurationMs = StoryMotionTimeline.TITLE_DURATION_MS,
        )
        drawAnimatedText(
            canvas = canvas,
            block = artistBlock,
            timeMs = timeMs,
            startMs = StoryMotionTimeline.ARTIST_START_MS,
            presetDurationMs = StoryMotionTimeline.ARTIST_DURATION_MS,
        )
    }

    private fun drawAnimatedText(
        canvas: Canvas,
        block: AnimatedTextBlock,
        timeMs: Float,
        startMs: Float,
        presetDurationMs: Float,
    ) {
        if (block.glyphs.isEmpty() || timeMs < startMs) return

        // Fast path: once the entire text reveal finishes, draw the precomputed layout statically.
        if (timeMs >= startMs + presetDurationMs) {
            val save = canvas.save()
            canvas.translate(block.x, block.y)
            block.layout.draw(canvas)
            canvas.restoreToCount(save)
            return
        }

        val total = block.glyphs.size
        charPaint.typeface = block.paint.typeface
        charPaint.textSize = block.paint.textSize
        charPaint.letterSpacing = block.paint.letterSpacing
        val baseRgb = block.paint.color and 0x00FFFFFF

        for (i in 0 until total) {
            val glyph = block.glyphs[i]
            val cState = StoryMotionTimeline.evaluateCharacter(
                timeMs = timeMs,
                charIndex = i,
                totalChars = total,
                startMs = startMs,
                presetDurationMs = presetDurationMs,
            )
            if (cState.alpha <= 0.004f) continue

            val alphaInt = (cState.alpha * 255f).roundToInt().coerceIn(0, 255)
            charPaint.color = (alphaInt shl 24) or baseRgb

            val blurPx = cState.blurPx * scale
            charPaint.maskFilter = if (blurPx >= 0.75f) {
                val key = (blurPx * 2f).roundToInt().coerceIn(1, 120)
                blurCache.getOrPut(key) {
                    BlurMaskFilter(key / 2f, BlurMaskFilter.Blur.NORMAL)
                }
            } else {
                null
            }

            canvas.drawTextRun(
                glyph.text,
                glyph.start,
                glyph.end,
                glyph.contextStart,
                glyph.contextEnd,
                block.x + glyph.x,
                block.y + glyph.baselineY + cState.offsetYPx * scale,
                glyph.isRtl,
                charPaint,
            )
        }
        charPaint.maskFilter = null
    }

    fun recycle() {
        backdropBitmap.recycle()
        coverBitmap.recycle()
        vinylBitmap?.recycle()
    }

    companion object {
        fun create(
            context: Context,
            request: StoryRequest,
            cover: Bitmap?,
            background: StoryBackground = StoryBackground.COVER,
            customBackground: Bitmap? = null,
            showLogo: Boolean = false,
            width: Int = StoryCardRenderer.WIDTH,
            height: Int = StoryCardRenderer.HEIGHT,
        ): StoryMotionScene {
            val s = width / StoryMotionTimeline.CANVAS_WIDTH
            val groupSizePx = (StoryMotionTimeline.GROUP_SIZE * s).roundToInt().coerceAtLeast(1)

            val backdrop = buildBackdrop(context, width, height, cover, background, customBackground, showLogo, s)
            val coverBmp = buildCover(context, cover, groupSizePx)
            val vinylBmp = buildVinyl(context, groupSizePx)

            val displayFont = loadDisplayFont(context)
            val titleText = request.title.ifBlank { "Untitled" }
            val artistText = request.artist.trim()

            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                typeface = displayFont
                textSize = StoryMotionTimeline.TITLE_FONT_PX * s
                color = Color.WHITE
            }
            val titleBlock = buildTextBlock(
                text = titleText,
                paint = titlePaint,
                x = StoryMotionTimeline.TITLE_X * s,
                y = StoryMotionTimeline.TITLE_Y * s,
                maxWidth = (StoryMotionTimeline.TITLE_WIDTH * s).roundToInt().coerceAtLeast(1),
                maxLines = 3,
            )

            val artistY = StoryMotionTimeline.artistTop(titleBlock.y + titleBlock.layout.height, s)
            val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                typeface = displayFont
                textSize = StoryMotionTimeline.ARTIST_FONT_PX * s
                color = StoryMotionTimeline.ARTIST_COLOR
            }
            val artistBlock = buildTextBlock(
                text = artistText,
                paint = artistPaint,
                x = StoryMotionTimeline.ARTIST_X * s,
                y = artistY,
                maxWidth = (StoryMotionTimeline.ARTIST_WIDTH * s).roundToInt().coerceAtLeast(1),
                maxLines = 2,
            )

            return StoryMotionScene(
                width = width,
                height = height,
                scale = s,
                backdropBitmap = backdrop,
                coverBitmap = coverBmp,
                vinylBitmap = vinylBmp,
                titleBlock = titleBlock,
                artistBlock = artistBlock,
            )
        }

        private fun buildBackdrop(
            context: Context,
            width: Int,
            height: Int,
            cover: Bitmap?,
            background: StoryBackground,
            customBackground: Bitmap?,
            showLogo: Boolean,
            s: Float,
        ): Bitmap {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            StoryCardRenderer.drawStoryBackground(canvas, width.toFloat(), height.toFloat(), background, cover, customBackground)
            if (showLogo) {
                drawVinylBrandMark(context, canvas, s)
            }
            return bitmap
        }

        private fun drawVinylBrandMark(context: Context, canvas: Canvas, s: Float) {
            val left = StoryMotionTimeline.TITLE_X * s
            val iconSize = 40f * s
            val top = 1756f * s
            val radius = iconSize * 0.5f
            val tint = 0xCCFFFFFF.toInt()
            val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tint }
            canvas.drawCircle(left + radius, top + radius, radius, circlePaint)

            ContextCompat.getDrawable(context, R.drawable.tarane_icon_monochrome)?.mutate()?.let { mark ->
                mark.setTint(0xFF141016.toInt())
                val pad = (-4f * s).roundToInt()
                mark.setBounds(
                    (left + pad).roundToInt(),
                    (top + pad).roundToInt(),
                    (left + iconSize - pad).roundToInt(),
                    (top + iconSize - pad).roundToInt(),
                )
                mark.draw(canvas)
            }

            val semiBold = try {
                ResourcesCompat.getFont(context, R.font.inter_semibold) ?: Typeface.DEFAULT_BOLD
            } catch (_: Exception) {
                Typeface.DEFAULT_BOLD
            }
            val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                typeface = semiBold
                textSize = 30f * s
                color = tint
                letterSpacing = -0.02f
            }
            val baseline = top + radius - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText("Tarane", left + iconSize + 12f * s, baseline, textPaint)
        }

        private fun buildCover(context: Context, cover: Bitmap?, sizePx: Int): Bitmap {
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            if (cover != null) {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(cover, null, RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()), paint)
            } else {
                canvas.drawColor(0xFF1A1214.toInt())
                ContextCompat.getDrawable(context, R.drawable.tarane_icon_foreground)?.let { mark ->
                    val pad = (sizePx * 0.2f).roundToInt()
                    mark.setBounds(pad, pad, sizePx - pad, sizePx - pad)
                    mark.draw(canvas)
                }
            }
            return bitmap
        }

        private fun buildVinyl(context: Context, sizePx: Int): Bitmap? {
            val opts = BitmapFactory.Options().apply { inScaled = false }
            val raw = BitmapFactory.decodeResource(context.resources, R.drawable.story_vinyl_disc, opts)
                ?: return null
            if (raw.width == sizePx && raw.height == sizePx) return raw
            val scaled = Bitmap.createScaledBitmap(raw, sizePx, sizePx, true)
            if (scaled !== raw) raw.recycle()
            return scaled
        }

        private fun loadDisplayFont(context: Context): Typeface = try {
            ResourcesCompat.getFont(context, R.font.gasoek_one_regular)
                ?: ResourcesCompat.getFont(context, R.font.inter_extrabold)
                ?: Typeface.DEFAULT_BOLD
        } catch (_: Exception) {
            Typeface.DEFAULT_BOLD
        }

        private fun buildTextBlock(
            text: String,
            paint: TextPaint,
            x: Float,
            y: Float,
            maxWidth: Int,
            maxLines: Int,
        ): AnimatedTextBlock {
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, maxWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setIncludePad(false)
                .setMaxLines(maxLines)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()

            if (text.isEmpty()) {
                return AnimatedTextBlock(x, y, paint, layout, emptyList())
            }

            val glyphs = ArrayList<GlyphPlacement>(text.length)
            for (line in 0 until layout.lineCount) {
                val lineStart = layout.getLineStart(line)
                val lineEnd = layout.getLineEnd(line)
                val ellipsisCount = layout.getEllipsisCount(line)
                val visibleEnd = if (ellipsisCount > 0) {
                    (lineStart + layout.getEllipsisStart(line)).coerceAtMost(lineEnd)
                } else {
                    lineEnd
                }
                val baseline = layout.getLineBaseline(line).toFloat()
                val rawLine = text.substring(lineStart, visibleEnd).trimEnd('\n', '\r')
                val displayLine = if (ellipsisCount > 0) "$rawLine…" else rawLine
                if (displayLine.isEmpty()) continue

                val paragraphRtl = layout.getParagraphDirection(line) == Layout.DIR_RIGHT_TO_LEFT
                val lineLeft = layout.getLineLeft(line)
                glyphs.addAll(
                    layoutLineRuns(
                        displayLine = displayLine,
                        paragraphRtl = paragraphRtl,
                        lineLeft = lineLeft,
                        baselineY = baseline,
                    ) { runStart, runEnd, isRtl, offset ->
                        paint.getRunAdvance(displayLine, runStart, runEnd, runStart, runEnd, isRtl, offset)
                    },
                )
            }

            return AnimatedTextBlock(x, y, paint, layout, glyphs)
        }

        internal fun layoutLineRuns(
            displayLine: String,
            paragraphRtl: Boolean,
            lineLeft: Float,
            baselineY: Float,
            measureAdvance: (runStart: Int, runEnd: Int, isRtl: Boolean, offset: Int) -> Float,
        ): List<GlyphPlacement> {
            if (displayLine.isEmpty()) return emptyList()

            val baseDir = if (paragraphRtl) Bidi.DIRECTION_RIGHT_TO_LEFT else Bidi.DIRECTION_LEFT_TO_RIGHT
            val bidi = Bidi(displayLine, baseDir)
            val runCount = bidi.runCount.coerceAtLeast(1)

            class RunSpan(
                val start: Int,
                val end: Int,
                val level: Byte,
                val isRtl: Boolean,
                val width: Float,
                var left: Float = 0f,
            )

            val logicalRuns = Array(runCount) { index ->
                val start = bidi.getRunStart(index)
                val end = bidi.getRunLimit(index)
                val level = bidi.getRunLevel(index)
                val isRtl = (level and 1) == 1
                val width = measureAdvance(start, end, isRtl, end)
                RunSpan(start, end, level.toByte(), isRtl, width)
            }

            val levels = ByteArray(runCount) { logicalRuns[it].level }
            val visualRuns = logicalRuns.copyOf()
            if (runCount > 1) {
                Bidi.reorderVisually(levels, 0, visualRuns, 0, runCount)
            }

            var cursorX = lineLeft
            for (run in visualRuns) {
                run.left = cursorX
                cursorX += run.width
            }

            val clusterBounds = ArrayList<Int>(displayLine.length + 1)
            val iterator = BreakIterator.getCharacterInstance()
            iterator.setText(displayLine)
            var boundary = iterator.first()
            while (boundary != BreakIterator.DONE) {
                clusterBounds.add(boundary)
                boundary = iterator.next()
            }

            val result = ArrayList<GlyphPlacement>(displayLine.length)
            for (run in logicalRuns) {
                if (run.start >= run.end) continue
                for (i in 0 until clusterBounds.size - 1) {
                    val segStart = clusterBounds[i].coerceAtLeast(run.start)
                    val segEnd = clusterBounds[i + 1].coerceAtMost(run.end)
                    if (segStart >= segEnd) continue

                    val segX = if (run.isRtl) {
                        val advEnd = measureAdvance(run.start, run.end, true, segEnd)
                        run.left + (run.width - advEnd)
                    } else {
                        val advStart = measureAdvance(run.start, run.end, false, segStart)
                        run.left + advStart
                    }

                    result.add(
                        GlyphPlacement(
                            text = displayLine,
                            start = segStart,
                            end = segEnd,
                            contextStart = run.start,
                            contextEnd = run.end,
                            isRtl = run.isRtl,
                            x = segX,
                            baselineY = baselineY,
                        ),
                    )
                }
            }
            return result
        }
    }
}

internal data class GlyphPlacement(
    val text: String,
    val start: Int,
    val end: Int,
    val contextStart: Int,
    val contextEnd: Int,
    val isRtl: Boolean,
    val x: Float,
    val baselineY: Float,
)

private data class AnimatedTextBlock(
    val x: Float,
    val y: Float,
    val paint: TextPaint,
    val layout: StaticLayout,
    val glyphs: List<GlyphPlacement>,
)
