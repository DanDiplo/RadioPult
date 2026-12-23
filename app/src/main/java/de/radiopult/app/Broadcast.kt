package de.radiopult.app

/**
 * What a station has sent recently. Radio stations have a single line of text and take turns showing the song,
 * the programme and slogans in it. Remembering them keeps the song visible while another text is on air.
 */
data class Broadcast(
    private val station: String = "",
    val song: Song? = null,
    private val songAt: Long = 0,
    /** Latest text that is not a song. */
    val message: String = "",
    /** Newest first, each text once. */
    val recent: List<String> = emptyList(),
) {
    /** [station] identifies source and station, [now] is in milliseconds. */
    fun heard(station: String, text: String, song: Song?, now: Long): Broadcast {
        val before = if (station == this.station) this else Broadcast(station)
        val line = song?.line ?: text.trim()
        return before.copy(
            song = song ?: before.song?.takeIf { now - before.songAt <= HOLD },
            songAt = if (song != null) now else before.songAt,
            message = if (song == null && line.isNotEmpty()) line else before.message,
            recent = if (line.isEmpty()) before.recent else (listOf(line) + (before.recent - line)).take(8),
        )
    }

    private companion object {
        /** Stations do not say when a song ends. Long enough for a slogan in between, too short to outlast most news. */
        const val HOLD = 3 * 60_000L
    }
}

internal val Song.line get() = "$artist – $title"

/** Newer radios name the source after its station directory. Podcasts from there are a source of their own. */
internal fun isInternetRadio(mode: String?) = mode?.uppercase() in setOf("IR", "AIRABLE_RADIO")

internal fun isBroadcast(mode: String?) = isInternetRadio(mode) || mode?.uppercase() in setOf("DAB", "DAB+", "FM")
