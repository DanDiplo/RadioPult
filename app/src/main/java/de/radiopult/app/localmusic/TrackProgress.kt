package de.radiopult.app.localmusic

/**
 * How far a track has played, estimated from the renderer's state. The renderer reports STOPPED both when a track has
 * ended and when somebody pressed stop on the radio, so the time played has to tell them apart. Times in milliseconds.
 */
internal class TrackProgress(private val duration: Long) {
    private var played = 0L
    private var playingSince: Long? = null
    private var started = false

    /** The radio has begun with this track. Before that, STOPPED can still belong to the previous one. */
    var seen = false
        private set

    /** An unknown state (null) does not change the last known one. */
    fun update(state: String?, now: Long) {
        if (state == null) return
        playingSince?.let { played += now - it }
        playingSince = now.takeIf { state == "PLAYING" }
        if (state == "PLAYING") started = true
        if (state == "PLAYING" || state == "TRANSITIONING") seen = true
    }

    fun seek(position: Long, now: Long) {
        played = position
        if (playingSince != null) playingSince = now
    }

    /** Whether a stop now is the end of the track. A track that never played cannot be played, so go on as well. */
    fun finished(): Boolean = !started || duration <= 0 || played >= duration - maxOf(MARGIN, duration / 20)

    private companion object {
        /** The state is only read every two seconds, and lengths in the media library are not exact. */
        const val MARGIN = 10_000L
    }
}
