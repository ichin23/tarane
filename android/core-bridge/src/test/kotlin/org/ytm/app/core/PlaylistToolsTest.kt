package org.ytm.app.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistToolsTest {
    @Test
    fun bookmarkFindsTheClosestOccurrenceOfARepeatedSong() {
        val repeated = SessionSong("aaaaaaaaaaa", "Repeat").track()
        val other = SessionSong("bbbbbbbbbbb", "Other").track()
        val playlist = listOf(repeated, other, other, repeated)
        assertEquals(3, PlaylistBookmark(repeated.id, 3, repeated.title).find(playlist))
        assertEquals(2, PlaylistBookmark(repeated.id, 3, repeated.title).find(playlist.drop(1)))
        assertEquals(null, PlaylistBookmark(repeated.id, 3, repeated.title).find(listOf(other)))
    }

    @Test
    fun exportRetainsOrderAndQuotesSpreadsheetFormulas() {
        val song = SessionSong("aaaaaaaaaaa", "=1+1", listOf("One, Two" to null)).track()
        val tracks = listOf(song, song)
        val json = JSONObject(playlistDocument("Mix", tracks, PlaylistExport.JSON)).getJSONArray("tracks")
        assertEquals(2, json.length())
        assertEquals(2, json.getJSONObject(1).getInt("position"))
        assertEquals("=1+1", json.getJSONObject(1).getString("title"))
        val csv = playlistDocument("Mix", tracks, PlaylistExport.CSV)
        assertTrue(csv.contains("\"1\",\"'=1+1\",\"One, Two\""))
        assertTrue(csv.contains("\"2\",\"'=1+1\",\"One, Two\""))
    }
}
