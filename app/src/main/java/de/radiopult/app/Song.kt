package de.radiopult.app

import de.radiopult.app.localmusic.LocalPlayerUi
import java.text.Normalizer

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

private fun String.matchKey() = lowercase().replace('’', '\'').replace('–', '-').replace('—', '-').trim().replace(spaces, " ")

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

internal data class AlbumResult(
    val song: Song, val groupId: String, val isAlbum: Boolean, val score: Int,
    val artistRelease: Boolean = true, val date: String = "",
)

private val marks = Regex("""\p{M}+""")
private val symbols = Regex("""[^\p{L}\p{N}]+""")
private val credits = Regex("""(?i)\s*[(\[]\s*(?:feat|ft|featuring|with)\b[^)\]]*[)\]]|\s+(?:feat\.?|ft\.?|featuring)\s.*$""")
private val suffix = Regex("""\s*(?:[(\[]([^)\]]*)[)\]]|\s-\s+([^-]*))\s*$""")
private val release = Regex("""(?i)\b(?:remaster(?:ed)?|radio edit|single version|album version|original version|explicit)\b""")
private val recording = Regex("""(?i)\b(?:live|acoustic|demo|remix|instrumental|karaoke|cover|tribute|session|unplugged)\b""")
private val joint = Regex("""(?i)\s*(?:[,;/&+]|\b(?:feat|ft|featuring|with|vs|and|x)\b\.?)\s*""")

internal fun String.withoutCredits() = replace(credits, "").trim().ifEmpty { this }
internal fun String.mainArtist() = split(joint).first().trim().ifEmpty { this }

// Some station feeds sort bands as "Automatic, The" or "Automatic The".
private val trailingArticle = Regex("""(?i),?\s+the$""")
internal fun String.artistName() = if (equals("The The", ignoreCase = true)) this else replace(trailingArticle, "").ifBlank { this }

internal fun String.creditKeys() = artistName().split(joint).filter(String::isNotBlank)
    .map { it.looseKey() }.sorted()

/** Drop notes that only describe the release. A live version, remix or cover is another recording and keeps its note. */
internal fun String.withoutRelease(): String {
    var title = withoutCredits()
    while (true) {
        val match = suffix.find(title) ?: return title
        val note = match.groupValues[1] + match.groupValues[2]
        if (match.range.first > 0 && note.trim().equals("original mix", ignoreCase = true)) {
            title = title.substring(0, match.range.first).trim()
            continue
        }
        if (match.range.first == 0 || !release.containsMatchIn(note) || recording.containsMatchIn(note)) return title
        title = title.substring(0, match.range.first).trim()
    }
}

/** Compare without case, accents and punctuation. Titles made of symbols only are compared as they are. */
internal fun String.looseKey(): String {
    val plain = Normalizer.normalize(lowercase(), Normalizer.Form.NFD).replace(marks, "").replace("&", " and ").replace("+", " and ")
    return plain.replace(symbols, " ").trim().removePrefix("the ").replace(" ", "").ifEmpty { matchKey() }
}

/** Never substitute a cover version, remix or different supplied album for the song that is playing. */
internal fun Song.coverGroups(results: List<AlbumResult>): List<String> {
    val artistKey = artist.artistName().looseKey()
    val mainKey = artist.artistName().mainArtist().looseKey()
    val titleKey = title.withoutRelease().looseKey()
    val albumKey = album.withoutRelease().looseKey()
    return results.filter {
        it.song.artist.looseKey() in setOf(artistKey, mainKey) && it.song.title.withoutRelease().looseKey() == titleKey &&
            (album.isBlank() || it.song.album.withoutRelease().looseKey() == albumKey)
    }.sortedWith(
        // A search score can be identical for a studio track, a live performance and a video.
        compareByDescending<AlbumResult> { it.artistRelease }
            .thenByDescending { it.song.artist.looseKey() == artistKey }
            .thenByDescending { it.song.title.matchKey() == title.matchKey() }
            .thenByDescending { it.isAlbum }
            // The original album rather than a later re-recording or anniversary release
            .thenBy { it.date.ifEmpty { "9999" } }
            .thenByDescending { it.score },
    ).map { it.groupId }.distinct().take(2)
}
