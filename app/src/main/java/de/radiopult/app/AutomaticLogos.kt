package de.radiopult.app

import android.content.Context
import android.graphics.Bitmap
import android.icu.util.TimeZone
import android.os.SystemClock
import android.telephony.TelephonyManager
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Directory results are disposable. Never replace a user-selected logo or persist a list of names. */
internal object AutomaticLogos {
    const val PREFERENCE = "automatic_station_logos"
    private const val WEEK = 7 * 24 * 60 * 60 * 1000L
    private val lookup = Mutex()
    private val retryAfter = LruCache<String, Long>(256)
    private var nextRequest = 0L

    fun enabled(context: Context) = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
        .getBoolean(PREFERENCE, false)

    /** Two-letter code of the country the phone is in, without asking for its location. */
    fun country(context: Context): String? {
        val network = context.getSystemService(TelephonyManager::class.java)?.networkCountryIso
        return listOf(network, runCatching { TimeZone.getRegion(TimeZone.getDefault().id) }.getOrNull())
            .firstNotNullOfOrNull { code -> code?.uppercase()?.takeIf { it.matches(Regex("[A-Z]{2}")) } }
    }

    /** [country] limits the search for DAB stations, which can only be received locally. */
    suspend fun find(context: Context, name: String, country: String? = null): Bitmap? = withContext(Dispatchers.IO) {
        if (!enabled(context) || !validStationQuery(name)) return@withContext null
        val id = artworkId(listOfNotNull(stationMatchKey(name), country).joinToString("\u0000"))
        val dir = File(context.cacheDir, "station-logos")
        val file = File(dir, "$id.png")
        LogoFiles.read(file, WEEK)?.let { return@withContext it }

        // Bound requests from large preset grids and collapse simultaneous player/tile misses.
        lookup.withLock {
            if (!enabled(context)) return@withLock null
            LogoFiles.read(file, WEEK)?.let { return@withLock it }
            val now = SystemClock.elapsedRealtime()
            if ((retryAfter.get(id) ?: 0L) > now) return@withLock null
            val image = try {
                searchLogos(name, automatic = true, country = country) { directory ->
                    if (directory) {
                        delay((nextRequest - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                        nextRequest = SystemClock.elapsedRealtime() + 1000
                    }
                    enabled(context)
                }.firstOrNull()?.image
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                null
            }
            if (!enabled(context)) return@withLock null
            if (image == null) {
                retryAfter.put(id, SystemClock.elapsedRealtime() + 10 * 60_000)
                return@withLock null
            }
            LogoFiles.write(file, image)
            image
        }
    }
}
