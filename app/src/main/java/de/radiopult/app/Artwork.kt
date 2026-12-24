package de.radiopult.app

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest

/** A receiver image can change with the song. Only [LearnedLogos] may keep one as a station logo. */
sealed interface Artwork {
    data class Live(val host: String, val url: String, val title: String, val artist: String, val text: String) : Artwork
    data class Local(val id: Long) : Artwork
    data class Logo(val id: String, val query: String? = null, val dab: Boolean = false) : Artwork
}

fun radioImage(host: String, url: String?, title: String, artist: String, text: String, external: Boolean = false): Artwork.Live? {
    if (url == null) return null
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (uri.scheme?.lowercase() !in listOf("https", "http") || uri.host.isNullOrBlank() || uri.userInfo != null) return null
    if (!external && !uri.host.equals(host, ignoreCase = true)) return null
    return Artwork.Live(host, url, title, artist, text)
}

/** The radio's current image. */
fun RadioUi.liveImage(external: Boolean) =
    radioImage(host, coverUrl, station, if (coverDetail == null) artist else "", coverDetail ?: text, external)

/** The radio's slot number can change. Prefer stream identity, then an unambiguous name within this radio/source. */
fun RadioUi.logoFor(slot: Preset): Artwork.Logo? {
    if (slot.empty || host.isBlank() || modeKey == null) return null
    val identity = if (slot.url.isNotBlank()) "url:${slot.url}" else {
        if (presets.count { it.name.equals(slot.name, ignoreCase = true) } != 1) return null
        "name:${slot.name.trim().lowercase()}"
    }
    val key = "$host\u0000$modeKey\u0000$identity"
    val station = isDab || isInternetRadio(mode?.id)
    return Artwork.Logo(artworkId(key), slot.name.takeIf { station && publicName(it) }, isDab)
}

private fun publicName(name: String) = validStationQuery(name) && name.none { it in "#%" }

/** Logo of the playing station. DAB labels are public station names, so they work without a favorite as well. */
fun RadioUi.playingLogo(): Artwork.Logo? {
    presets.singleOrNull { !it.empty && isPlaying(it) }?.let { return logoFor(it) }
    return if (power) dabLogo(station) else null
}

/** Logo of a station in the DAB list or on air. */
fun RadioUi.dabLogo(name: String): Artwork.Logo? {
    if (!isDab || host.isBlank() || !publicName(name)) return null
    return Artwork.Logo(artworkId("$host\u0000$modeKey\u0000label:${name.trim().lowercase()}"), name, dab = true)
}

internal fun artworkId(key: String): String {
    val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
    return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(hash)
}

fun initials(name: String): String {
    val words = name.trim().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    return when (words.size) {
        0 -> ""
        1 -> words.first().take(2)
        else -> "${words.first().first()}${words.last().first()}"
    }.uppercase().take(2)
}

internal fun InputStream.readBounded(limit: Int): ByteArray? {
    val bytes = ByteArrayOutputStream()
    val block = ByteArray(8192)
    while (true) {
        val count = read(block)
        if (count < 0) return bytes.toByteArray()
        if (count > limit - bytes.size()) return null
        bytes.write(block, 0, count)
    }
}

internal fun sampleSize(width: Int, height: Int, target: Int): Int {
    var sample = 1
    while (maxOf(width, height) / sample > target * 2) sample *= 2
    return sample
}
