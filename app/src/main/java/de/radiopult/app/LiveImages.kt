package de.radiopult.app

/**
 * Decides when an image under an unchanged address has to be loaded again. A broadcaster's text changes every few
 * seconds and says little about the image, so only a new song does this at once and other texts at most once a minute.
 * The screen and the media service share it, and with it the loaded image. Only used on the main thread.
 */
internal class LiveImages {
    private var source = ""
    private var song: Song? = null
    private var detail = ""
    private var since = 0L

    /** Changes when the image should be loaded again. [source] identifies radio, station and address. */
    fun detail(source: String, song: Song?, text: String, now: Long): String {
        val other = source != this.source
        val newSong = song != null && song != this.song
        if (other || newSong || (text != detail && now - since >= PAUSE)) {
            this.song = song ?: this.song.takeUnless { other }
            this.source = source
            detail = text
            since = now
        }
        return detail
    }

    companion object {
        private const val PAUSE = 60_000L
        val shared = LiveImages()

        fun source(host: String, mode: Int?, station: String, url: String?) = listOf(host, mode, station, url).joinToString("\u0000")
    }
}
