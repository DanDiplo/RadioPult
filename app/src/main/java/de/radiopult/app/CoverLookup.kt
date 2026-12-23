package de.radiopult.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import de.radiopult.app.fsapi.DebugLog
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.random.Random

internal data class ArtworkResponse(
    val status: Int,
    val body: ByteArray? = null,
    val location: String? = null,
    val retryAfter: String? = null,
    /** Which limit of MusicBrainz refused the request. */
    val zone: String? = null,
)

internal sealed interface CoverResult<out T> {
    data class Found<T>(val image: T) : CoverResult<T>
    /** The services answered and have no suitable cover. */
    data object None : CoverResult<Nothing>
    /** Nothing is known yet. No request is sent before [wait] is over. */
    data class Busy(val wait: Long) : CoverResult<Nothing>
}

private fun requestArtwork(url: String, limit: Int): ArtworkResponse {
    val host = URI(url).host
    val connection = ArtworkStore.connection(url, redirects = false)
    // The archive often needs several seconds, and nobody waits for a cover
    connection.connectTimeout = 6000
    connection.readTimeout = 10_000
    connection.useCaches = false
    var reusable = false
    return try {
        val status = connection.responseCode
        val data = if (connection.contentLengthLong > limit) null else {
            (if (status >= 400) connection.errorStream else connection.inputStream)?.use { it.readBounded(limit) }
        }
        // A fully read answer leaves the connection open, which saves a TLS handshake for the next request
        reusable = data != null
        val zone = connection.getHeaderField("X-RateLimit-Zone")
        if (status >= 400) DebugLog.d("cover $host: $status ${zone.orEmpty()}")
        ArtworkResponse(
            status, data.takeIf { status == HttpURLConnection.HTTP_OK },
            connection.getHeaderField("Location"), connection.getHeaderField("Retry-After"), zone,
        )
    } catch (e: IOException) {
        DebugLog.d("cover $host: ${e.javaClass.simpleName}")
        throw e
    } finally {
        if (!reusable) connection.disconnect()
    }
}

internal fun retryDelay(value: String?, now: Long = System.currentTimeMillis()): Long {
    val header = value?.trim() ?: return 0
    header.toLongOrNull()?.let { return TimeUnit.SECONDS.toMillis(it.coerceAtLeast(0)) }
    return runCatching {
        val until = ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
        (until.toEpochMilli() - now).coerceAtLeast(0)
    }.getOrDefault(0)
}

internal fun archiveRedirect(base: String, location: String): String? {
    val uri = runCatching { URI(base).resolve(location) }.getOrNull() ?: return null
    val host = uri.host ?: return null
    if (uri.scheme != "https" || uri.rawAuthority != host) return null
    if (host != "coverartarchive.org" && host != "archive.org" && !host.endsWith(".archive.org")) return null
    return uri.toASCIIString()
}

/** Pauses requests to one service. Must only be changed under AlbumArtwork's lookup mutex. */
private class Backoff(private val clock: () -> Long, private val jitter: () -> Double) {
    @Volatile private var resumeAt = 0L
    private var song: Song? = null
    private var failures = 0
    private var longPause = LONG_PAUSE
    val remaining get() = (resumeAt - clock()).coerceAtLeast(0)

    fun succeeded() {
        failures = 0
        longPause = LONG_PAUSE
    }

    /** Try again soon after a passing fault. Stop for longer if it lasts, or if [strict]: this device is being limited. */
    fun failed(song: Song, retryAfter: String? = null, strict: Boolean = false): CoverResult.Busy {
        if (song != this.song) failures = 0
        this.song = song
        val short = RETRIES.getOrNull(failures++).takeUnless { strict }
        // The shared quota of MusicBrainz starts afresh every second and is often used up early. Waiting for whole
        // seconds would hit the same moment again, so spread each retry over at least one second.
        val pause = short?.let { it + (maxOf(it / 4, 1000L) * jitter()).toLong() }
            ?: longPause.also { longPause = minOf(longPause * 2, 10 * 60_000L) }
        val now = clock()
        resumeAt = now + minOf(maxOf(pause, retryDelay(retryAfter)), Long.MAX_VALUE - now)
        return CoverResult.Busy(remaining)
    }

    private companion object {
        val RETRIES = listOf(2000L, 5000L, 10_000L, 20_000L, 40_000L, 60_000L)
        const val LONG_PAUSE = 120_000L
    }
}

/** Shared by player and service under AlbumArtwork's lookup mutex.
 *
 * MusicBrainz allows one request per second and refuses everything while a device is faster. It also refuses
 * many requests of well-behaved clients when it is busy itself, and names the reason in X-RateLimit-Zone. */
internal class CoverLookup(
    private val clock: () -> Long,
    private val request: (String, Int) -> ArtworkResponse = ::requestArtwork,
    private val waitFor: suspend (Long) -> Unit = { delay(it) },
    jitter: () -> Double = { Random.nextDouble() },
) {
    private var nextSearch = 0L
    private val searches = Backoff(clock, jitter)
    private val covers = Backoff(clock, jitter)

    /** Release groups by song, so that a failed image or a repeated song does not need another search. */
    private val known = object : LinkedHashMap<Song, List<String>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Song, List<String>>?) = size > 128
    }

    fun clear() = synchronized(known) { known.clear() }

    /** Wait outside the shared mutex. Changing song or disabling artwork cancels the caller's job.
     * Player and service may both wait for the same song: whoever comes second sees the pause set by the first. */
    suspend fun <T : Any> retryWhileBusy(lookup: suspend () -> CoverResult<T>): T? {
        while (true) {
            when (val result = lookup()) {
                is CoverResult.Found -> return result.image
                CoverResult.None -> return null
                is CoverResult.Busy -> {
                    if (result.wait > 90_000L) return null
                    waitFor(result.wait.coerceAtLeast(100))
                    currentCoroutineContext().ensureActive()
                }
            }
        }
    }

    private fun ArtworkResponse.busy() = status == 429 || status in 500..599

    suspend fun <T : Any> find(song: Song, enabled: () -> Boolean, decode: (ByteArray) -> T?): CoverResult<T> {
        if (!enabled()) return CoverResult.None
        val groups = synchronized(known) { known[song] } ?: try {
            if (searches.remaining > 0) return CoverResult.Busy(searches.remaining)
            val early = nextSearch - clock()
            if (early > 0) waitFor(early)
            currentCoroutineContext().ensureActive()
            if (!enabled()) return CoverResult.None
            nextSearch = clock() + 1100
            val response = request(song.searchUrl(), 4 * 1024 * 1024)
            // Counted from the answer as well, as a slow request may reach the server late
            nextSearch = clock() + 1100
            if (response.busy()) {
                val overloaded = response.status != 429 && response.zone?.lowercase()
                    .let { it == "global" || it?.startsWith("search") == true }
                return searches.failed(song, response.retryAfter, strict = !overloaded)
            }
            val found = song.musicBrainzGroups(response.body ?: return CoverResult.None)
            searches.succeeded()
            if (!enabled()) return CoverResult.None
            found.also { synchronized(known) { known[song] = it } }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Offline, timeout, failed handshake or malformed response. Not the same as a missing cover.
            nextSearch = clock() + 1100
            return searches.failed(song)
        }
        if (groups.isEmpty()) return CoverResult.None
        if (covers.remaining > 0) return CoverResult.Busy(covers.remaining)
        return try {
            image(song, groups, enabled, decode)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            covers.failed(song)
        }
    }

    private suspend fun <T : Any> image(
        song: Song, groups: List<String>, enabled: () -> Boolean, decode: (ByteArray) -> T?,
    ): CoverResult<T> {
        for (id in groups) {
            var cover = "https://coverartarchive.org/release-group/$id/front-500"
            val visited = mutableSetOf<String>()
            while (true) {
                if (visited.size >= 5 || !visited.add(cover)) return CoverResult.None
                currentCoroutineContext().ensureActive()
                if (!enabled()) return CoverResult.None
                val response = request(cover, 2 * 1024 * 1024)
                if (response.busy()) return covers.failed(song, response.retryAfter, strict = response.status == 429)
                when (response.status) {
                    301, 302, 303, 307, 308 -> {
                        cover = response.location?.let { archiveRedirect(cover, it) } ?: return CoverResult.None
                    }
                    404, 410 -> break
                    200 -> {
                        val image = response.body?.let(decode) ?: break
                        covers.succeeded()
                        return CoverResult.Found(image)
                    }
                    else -> return CoverResult.None
                }
            }
        }
        covers.succeeded()
        return CoverResult.None
    }
}
