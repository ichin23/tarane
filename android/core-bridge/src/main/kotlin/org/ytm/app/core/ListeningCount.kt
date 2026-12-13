package org.ytm.app.core

import java.util.UUID

/**
 * The "listening now" count on the Tarane website. While music plays, the app tells the Jam
 * server about every four minutes using a random ID. The server discards inactive IDs after
 * ten minutes and retains aggregate counts.
 */
object ListeningCount {
    const val URL = "https://jam.gettarane.workers.dev/listening"
    const val INTERVAL_MS = 4 * 60 * 1000L

    enum class Say { PLAYING, STOPPED, NOTHING }

    /**
     * What to tell the server now. [counted] is whether it was last told PLAYING, at [lastSaidAt].
     */
    fun next(playing: Boolean, enabled: Boolean, counted: Boolean, lastSaidAt: Long?, now: Long): Say = when {
        playing && enabled ->
            if (!counted || lastSaidAt == null || now - lastSaidAt >= INTERVAL_MS) Say.PLAYING else Say.NOTHING
        counted -> Say.STOPPED
        else -> Say.NOTHING
    }

    /** A new ID for this run of the app: letters, digits and dashes, as the server accepts. */
    fun newId(): String = UUID.randomUUID().toString()

    fun body(id: String, stop: Boolean): String = """{"id":"$id","stop":$stop}"""
}
