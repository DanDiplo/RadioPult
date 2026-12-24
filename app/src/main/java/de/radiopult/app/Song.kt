package de.radiopult.app

import de.radiopult.app.localmusic.LocalPlayerUi

data class Song(val artist: String, val title: String, val album: String = "")

private val trackModes = setOf("CD", "USB", "DMR", "DMP", "UPNP", "BLUETOOTH", "SPOTIFY", "AIRPLAY")
private val prefix = Regex("""(?i)^(?:now playing|now|playing|jetzt läuft)\s*:\s*""")
private val separator = Regex("""\s+[-–—]\s+""")
private val byArtist = Regex("""(?i)\s+(?:by|von)\s+""")
private val unsafe = Regex("""(?i)://|www\.|[\\@="<>]|\b\d{1,3}(?:\.\d{1,3}){3}\b|\.(mp3|m4a|flac|wav|ogg)$""")
private val placeholders = setOf("unknown", "unknown artist", "unknown title", "unknown album", "n/a", "null", "-", "unbekannt")
private val spaces = Regex("""\s+""")

private fun String.cleanField(): String? = trim().takeIf { value ->
    value.length in 1..120 && value.any { it.isLetterOrDigit() } &&
        value.none { it.isISOControl() } && !unsafe.containsMatchIn(value) &&
        !value.startsWith("/") && value.count { it == '/' } < 2 && value.lowercase() !in placeholders
}?.replace(spaces, " ")

private fun song(artist: String, title: String, album: String): Song? {
    val a = artist.cleanField() ?: return null
    val t = title.cleanField() ?: return null
    if (a.equals(t, true)) return null
    return Song(a, t, album.cleanField().orEmpty())
}

internal fun LocalPlayerUi.currentSong(): Song? {
    if (!active || starting || !playing || error != null) return null
    return track?.let { song(it.artist, it.title, it.album) }
}

internal fun RadioUi.currentSong(): Song? {
    if (!connected || !power || !playing || buffering || error != null) return null
    return radioSong(mode?.id, station, artist, text, album) ?: broadcast.song
}

/** INFO_NAME is the station on broadcast sources. Never use it as a track title there. */
internal fun radioSong(mode: String?, name: String, artist: String, text: String, album: String): Song? {
    if (mode?.uppercase() in trackModes && artist.isNotBlank()) return song(artist, name, album)
    val line = text.ifBlank { artist }.trim().replaceFirst(prefix, "")
    val hint = if (text.isBlank() || text.equals(artist, true)) "" else artist.trim()
    if (line.isBlank() || line.length > 250 || line.any { it.isISOControl() }) return null
    val parts = line.split(separator)
    val credit = line.split(byArtist)
    val result = when {
        parts.size > 2 -> null
        parts.size == 2 -> when {
            hint.isEmpty() || hint.equals(parts[0], true) -> song(parts[0], parts[1], album)
            hint.equals(parts[1], true) -> song(parts[1], parts[0], album)
            else -> null
        }
        credit.size == 2 && (hint.isEmpty() || hint.equals(credit[1], true)) -> song(credit[1], credit[0], album)
        hint.isNotEmpty() -> song(hint, line, album)
        else -> null
    }
    return result?.takeUnless { it.artist.equals(name, true) || it.title.equals(name, true) }
}
