package org.ytm.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackHistoryTest {
    @Test
    fun previousFollowsPlaybackAcrossQueueChanges() {
        val history = PlaybackHistory<String> { it }
        history.played("first playlist track")
        history.played("second playlist track")
        history.played("new playlist selection")

        assertEquals("second playlist track", history.previous("new playlist selection") { true })
        history.played("second playlist track")
        assertEquals("first playlist track", history.previous("second playlist track") { true })
        assertNull(history.previous("first playlist track") { true })
    }

    @Test
    fun previousSkipsUnavailableTracksAndWorksBeforeNewSelectionStarts() {
        val history = PlaybackHistory<String> { it }
        history.played("downloaded")
        history.played("streamed")

        assertEquals("downloaded", history.previous("buffering selection") { it == "downloaded" })
    }
}
