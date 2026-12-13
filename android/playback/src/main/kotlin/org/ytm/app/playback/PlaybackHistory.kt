package org.ytm.app.playback

/** The tracks that started playing, in order, across queue changes. */
internal class PlaybackHistory<T : Any>(private val trackId: (T) -> String) {
    private val heard = ArrayDeque<T>()

    fun played(track: T) {
        if (heard.lastOrNull()?.let(trackId) == trackId(track)) heard.removeLast()
        heard.addLast(track)
        if (heard.size > 100) heard.removeFirst()
    }

    fun previous(current: T, playable: (T) -> Boolean): T? {
        val currentId = trackId(current)
        val index = heard.indexOfLast { trackId(it) != currentId && playable(it) }
        if (index < 0) return null
        while (heard.lastIndex > index) heard.removeLast()
        return heard[index]
    }
}
