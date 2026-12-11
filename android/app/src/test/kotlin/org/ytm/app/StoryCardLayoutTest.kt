package org.ytm.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryCardLayoutTest {
    @Test fun initialSelectionPrefersProvidedLineOrFirstNonBlank() {
        val lines = listOf("", "First line", "Second line")
        assertEquals(2..2, LyricSelection.initial(lines, index = 2))
        assertEquals(1..1, LyricSelection.initial(lines, index = 0))
        assertEquals(1..1, LyricSelection.initial(lines, index = null))
        assertNull(LyricSelection.initial(listOf("", "  "), index = null))
    }

    @Test fun toggleSelectionExpandsUpToFourLinesAndResetsBeyond() {
        val total = 8
        var range = LyricSelection.initial(List(total) { "Line $it" }, index = 1)
        assertEquals(1..1, range)

        // Expand contiguously up to 4 lines.
        range = LyricSelection.toggle(range, tapped = 3, totalLines = total)
        assertEquals(1..3, range)
        range = LyricSelection.toggle(range, tapped = 4, totalLines = total)
        assertEquals(1..4, range)

        // Expanding beyond MAX_LINES starts a fresh single-line selection.
        range = LyricSelection.toggle(range, tapped = 5, totalLines = total)
        assertEquals(5..5, range)

        // Single selected line cannot be cleared to empty.
        assertEquals(5..5, LyricSelection.toggle(range, tapped = 5, totalLines = total))

        // Trimming edges and narrowing inside an existing range.
        range = 2..5
        assertEquals(3..5, LyricSelection.toggle(range, tapped = 2, totalLines = total))
        assertEquals(2..4, LyricSelection.toggle(range, tapped = 5, totalLines = total))
        assertEquals(3..3, LyricSelection.toggle(range, tapped = 3, totalLines = total))
    }

    @Test fun formattingScalesQuoteBuildsCaptionAndSanitizesFilename() {
        val shortSize = StoryFormatting.quoteFontPx(listOf("Short line"), canvasWidth = 1080)
        val longSize = StoryFormatting.quoteFontPx(
            listOf(
                "A much longer lyric verse that spans across the card",
                "Followed by a second long verse and a third line too",
                "And a fourth long line pushing past one hundred seventy characters",
            ),
            canvasWidth = 1080,
        )
        assertTrue(shortSize > longSize)
        assertEquals(shortSize / 2f, StoryFormatting.quoteFontPx(listOf("Short line"), canvasWidth = 540), 1e-3f)

        assertEquals(
            "Midnight City — M83\nhttps://music.youtube.com/watch?v=dX3k_QDnzHE",
            StoryFormatting.caption("Midnight City", "M83", "dX3k_QDnzHE"),
        )
        assertEquals(
            "https://music.youtube.com/watch?v=dX3k_QDnzHE",
            StoryFormatting.caption("", "", "dX3k_QDnzHE"),
        )

        assertEquals("tarane-midnight-city-live.png", StoryFormatting.safeFileName("Midnight City (Live!)"))
        assertEquals("tarane-story.png", StoryFormatting.safeFileName("!!!"))
    }
}
