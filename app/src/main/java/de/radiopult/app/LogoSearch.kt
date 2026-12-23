package de.radiopult.app

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.IOException
import java.net.InetAddress
import java.net.URI
import java.net.URLEncoder

internal data class LogoChoice(val name: String, val image: Bitmap)
internal data class StationResult(val name: String, val country: String, val imageUrl: String)

internal fun validStationQuery(query: String) = query.trim().length in 2..80 &&
    query.any { it.isLetter() } && query.none { it.isISOControl() || it in "/\\:@?&=" }

internal fun logoHost(address: String): String? {
    val uri = runCatching { URI(address) }.getOrNull() ?: return null
    if (uri.scheme != "https" || uri.port !in listOf(-1, 443) || uri.userInfo != null) return null
    return uri.host?.takeIf { it.contains('.') && !it.endsWith(".local", true) && !it.endsWith(".") }
}

/** Directories still list many HTTP addresses. Only their HTTPS version is ever requested. */
internal fun secureUrl(address: String) =
    if (address.startsWith("http://", ignoreCase = true)) "https://" + address.substring(7) else address

/** Placeholder generators and browser icons are not station logos. */
private fun genericImage(host: String, path: String) = host == "ui-avatars.com" || path.endsWith(".ico", true)

internal fun logoCandidates(query: String, rows: List<StationResult>, automatic: Boolean): List<StationResult> {
    val target = StationName(query)
    val ranked = rows.groupBy { target.match(StationName(it.name)) }
    val candidates = if (automatic) {
        val exact = ranked[StationMatch.EXACT].orEmpty()
        val strength = if (exact.none { logoHost(it.imageUrl) != null } && StationMatch.RADIO_VARIANT in ranked) {
            StationMatch.RADIO_VARIANT
        } else ranked.keys.maxOrNull() ?: return emptyList()
        if (strength == StationMatch.NONE) return emptyList()
        val matches = ranked.getValue(strength)
        // Count competing names and countries even when a row has no usable artwork.
        if (matches.map { stationMatchKey(it.name) }.distinct().size != 1 ||
            (matches + exact).map { it.country.uppercase() }.distinct().size != 1) return emptyList()
        matches
    } else {
        StationMatch.entries.reversed().flatMap { ranked[it].orEmpty() }
    }
    val images = candidates.mapNotNull { row ->
        val host = logoHost(row.imageUrl) ?: return@mapNotNull null
        val path = row.imageUrl.substringBefore('?')
        when {
            automatic && genericImage(host, path) -> null
            !path.endsWith(".svg", true) -> row
            // BBC Sounds publishes a PNG alongside the vector logo. BitmapFactory needs the raster version.
            host == "sounds.files.bbci.co.uk" && path.endsWith("/colour_default.svg") ->
                row.copy(imageUrl = path.substringBeforeLast('/') + "/colour_450x450.png")
            else -> null
        }
    }.distinctBy { it.imageUrl }
    // Some directory listings reuse a parent network's icon for a different service.
    return if (automatic) {
        images.sortedByDescending { logoHost(it.imageUrl) == "sounds.files.bbci.co.uk" }
    } else images
}

/** Download from a public HTTPS host only, never from an address inside the home network. */
internal fun publicDownload(address: String, limit: Int, image: Boolean = false): ByteArray? {
    val host = logoHost(address) ?: return null
    if (InetAddress.getAllByName(host).any {
            it.isSiteLocalAddress || it.isLinkLocalAddress || it.isAnyLocalAddress || it.isLoopbackAddress ||
                it.isMulticastAddress || (it.address.size == 16 && it.address[0].toInt() and 0xfe == 0xfc)
        }) return null
    return ArtworkStore.download(address, limit, redirects = false, image = image)
}

internal fun downloadLogo(address: String): Bitmap? =
    publicDownload(address, 1024 * 1024, image = true)?.let { ArtworkStore.decode(it, 256) }

private const val RESULT_LIMIT = 200

private fun directorySearch(term: String, country: String?): List<StationResult> {
    val name = URLEncoder.encode(term, "UTF-8")
    val url = "https://de1.api.radio-browser.info/json/stations/search?name=$name&hidebroken=true&limit=$RESULT_LIMIT" +
        country?.let { "&countrycode=$it" }.orEmpty()
    val data = ArtworkStore.download(url, 1024 * 1024, redirects = false) ?: throw IOException()
    val rows = JSONArray(String(data, Charsets.UTF_8))
    return buildList {
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            add(StationResult(row.optString("name"), row.optString("countrycode"), secureUrl(row.optString("favicon").trim())))
        }
    }
}

/** Send only variants of the public name, never stream addresses or playback metadata. */
internal suspend fun searchLogos(
    query: String,
    automatic: Boolean = false,
    country: String? = null,
    allowRequest: suspend (directory: Boolean) -> Boolean = { true },
) = withContext(Dispatchers.IO) {
    require(validStationQuery(query))
    val stations = mutableListOf<StationResult>()
    // The directory cannot find "Anthms". Look through the network's other stations if nothing else matched.
    for (term in stationQueries(query) + listOfNotNull(networkQuery(query))) {
        ensureActive()
        if (term == networkQuery(query) && logoCandidates(query, stations, automatic = true).isNotEmpty()) break
        if (!allowRequest(true)) return@withContext emptyList<LogoChoice>()
        val rows = directorySearch(term, country)
        // A full result page may hide another country or a competing expansion.
        if (automatic && rows.size >= RESULT_LIMIT) return@withContext emptyList<LogoChoice>()
        stations += rows
        // A short suffix may expand differently in another spelling. Only a full name can end the search early.
        val best = logoCandidates(query, stations, automatic = true).firstOrNull()
        if (best != null && StationName(query).match(StationName(best.name)) != StationMatch.ABBREVIATION) break
    }
    val choices = mutableListOf<LogoChoice>()
    for (row in logoCandidates(query, stations, automatic).take(if (automatic) 2 else 6)) {
        ensureActive()
        if (!allowRequest(false)) break
        val image = runCatching { downloadLogo(row.imageUrl) }.getOrNull() ?: continue
        val label = listOf(row.name, row.country).filter { it.isNotBlank() }
        choices += LogoChoice(label.joinToString(" · "), image)
        if (automatic || choices.size == 4) break
    }
    choices
}
