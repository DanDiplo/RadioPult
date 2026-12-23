package de.radiopult.app

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.LruCache
import android.util.Xml
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.radiopult.app.fsapi.DebugLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Public RadioDNS service lists. Their names help when a station is not playing or the radio reports no IDs. */
internal val BROADCASTERS = mapOf(
    "GB" to listOf(
        "radiospi.api.bbci.co.uk", // BBC
        "epg.musicradio.com", // Global: Capital, Classic FM, Heart, LBC, Radio X, Smooth
        "listenapi.planetradio.co.uk", // Bauer: Absolute, Greatest Hits, Jazz FM, KISS, Magic
        "wireless.radiodns.metadata.radio", // News Broadcasting: talkSPORT, Times Radio, Virgin
    ),
    "DE" to listOf("br", "hr", "mdr", "ndr", "rb", "rbb", "sr", "swr", "wdr").map { "de$it.radiodns.ard.de" } +
        "rdns.deutschlandradio.de",
)

/**
 * Official DAB logos from the broadcasters' own RadioDNS service lists. The ID of the playing station is the
 * surest match. The radio does not report it for other stations, so they are found by their DAB label.
 */
internal object BroadcasterLogos {
    const val PREFERENCE = "broadcaster_logos"
    private const val DAY = 24 * 60 * 60 * 1000L
    private const val RETRY = 10 * 60_000L
    private const val MAX_LIST = 2 * 1024 * 1024
    private val lookup = Mutex()
    private val downloads = Semaphore(3)
    private val retryAfter = LruCache<String, Long>(256)

    private val loading = Mutex()
    /** Known stations, also used to show full names instead of DAB labels. */
    var index by mutableStateOf(BroadcasterIndex())
        private set
    private var listsCountry: String? = null
    private var listsUntil = 0L

    /** Raised when a logo is learned from an ID, so that visible favorites pick it up. */
    var learned by mutableIntStateOf(0)
        private set

    fun enabled(context: Context) = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
        .getBoolean(PREFERENCE, false)

    /** Load the station lists for [index] before any logo is missing. */
    suspend fun prepare(context: Context) {
        withContext(Dispatchers.IO) { if (enabled(context)) stations(context) }
    }

    suspend fun clear() = loading.withLock {
        index = BroadcasterIndex()
        listsCountry = null
        listsUntil = 0
    }

    /** [service] is only known for the playing station. */
    suspend fun find(context: Context, name: String, service: DabService?): Bitmap? = withContext(Dispatchers.IO) {
        if (!enabled(context) || !validStationQuery(name)) return@withContext null
        val id = artworkId(stationMatchKey(name))
        val dir = File(context.cacheDir, "broadcaster-logos")
        byId(context, File(dir, "$id.png"), service) ?: byName(context, File(dir, "$id-name.png"), name)
    }

    private suspend fun byId(context: Context, file: File, service: DabService?): Bitmap? {
        val known = LogoFiles.read(file, 90 * DAY)
        if (service == null || (known != null && LogoFiles.fresh(file, 7 * DAY))) return known
        return lookup.withLock {
            LogoFiles.read(file, 7 * DAY)?.let { return@withLock it }
            val image = fetch(context, file, service.bearer) { logoUrl(context, service) }
            if (image != null) learned++
            image ?: known
        }
    }

    private suspend fun byName(context: Context, file: File, name: String): Bitmap? {
        LogoFiles.read(file, 7 * DAY)?.let { return it }
        return downloads.withPermit {
            LogoFiles.read(file, 7 * DAY) ?: fetch(context, file, file.name) { stations(context).byName(name)?.logo }
        }
    }

    private suspend fun fetch(context: Context, file: File, key: String, address: suspend () -> String?): Bitmap? {
        if ((retryAfter.get(key) ?: 0L) > SystemClock.elapsedRealtime()) return null
        val image = try {
            address()?.takeIf { enabled(context) }?.let(::downloadLogo)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        currentCoroutineContext().ensureActive()
        if (!enabled(context)) return null
        if (image == null) retryAfter.put(key, SystemClock.elapsedRealtime() + RETRY)
        else LogoFiles.write(file, image)
        return image
    }

    private suspend fun stations(context: Context): BroadcasterIndex = loading.withLock {
        val country = AutomaticLogos.country(context)
        if (country != listsCountry || SystemClock.elapsedRealtime() > listsUntil) {
            val hosts = BROADCASTERS[country].orEmpty()
            val loaded = coroutineScope {
                hosts.map { host -> async { runCatching { serviceList(context, host, 7 * DAY) }.getOrNull() } }.awaitAll()
            }
            val lists = loaded.filterNotNull()
            if (!enabled(context)) return@withLock index
            index = BroadcasterIndex(lists)
            listsCountry = country
            listsUntil = SystemClock.elapsedRealtime() + if (null in loaded) RETRY else DAY
            DebugLog.d("broadcaster lists $country: ${loaded.count { it != null }} of ${hosts.size}, ${lists.sumOf { it.size }} stations")
        }
        index
    }

    private suspend fun logoUrl(context: Context, service: DabService): String? {
        val broadcaster = dnsLookup(service.domain, DNS_CNAME).lastOrNull()?.target ?: return null
        for (type in listOf("_radiospi", "_radioepg")) {
            if (!enabled(context)) return null
            val record = dnsLookup("$type._tcp.$broadcaster", DNS_SRV).minByOrNull { it.priority } ?: continue
            // Older entries announce port 80. Broadcasters serve the same list over HTTPS.
            if (record.port != 80 && record.port != 443) continue
            val station = serviceList(context, record.target, DAY)?.firstOrNull { service.bearer in it.bearers }
            if (station != null) return station.logo
        }
        return null
    }

    private fun serviceList(context: Context, host: String, maxAge: Long): List<BroadcasterStation>? {
        val address = "https://$host/radiodns/spi/3.1/SI.xml"
        val file = File(File(context.cacheDir, "broadcaster-lists"), "${artworkId(address)}.xml")
        if (LogoFiles.fresh(file, maxAge)) {
            // Evicted or damaged in the meantime: load it again.
            runCatching { file.inputStream().use { it.readBounded(MAX_LIST) }?.let(::parse) }.getOrNull()?.let { return it }
        }
        if (!enabled(context)) return null
        val data = publicDownload(address, MAX_LIST) ?: return null
        val stations = parse(data)
        LogoFiles.write(file, keep = 20) { it.write(data); true }
        return stations
    }

    private fun parse(data: ByteArray): List<BroadcasterStation> {
        val parser = Xml.newPullParser()
        parser.setInput(data.inputStream(), null)
        return broadcasterStations(parser)
    }
}
