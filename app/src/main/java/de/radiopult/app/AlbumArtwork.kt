package de.radiopult.app

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The remote and media notification often request the same song. Keep lookups and misses in memory only. */
internal object AlbumArtwork {
    // Consent is specific to these providers, even for upgrades from earlier test builds.
    const val PREFERENCE = "musicbrainz_album_art"
    private val provider = CoverLookup(SystemClock::elapsedRealtime)
    private val lookup = Mutex()
    private val covers = object : LruCache<Song, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: Song, value: Bitmap) = value.allocationByteCount
    }
    private val misses = LruCache<Song, Long>(128)

    fun enabled(context: Context) =
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE).getBoolean(PREFERENCE, false)

    fun clear() {
        covers.evictAll()
        misses.evictAll()
        provider.clear()
    }

    suspend fun find(context: Context, song: Song, local: Artwork.Local? = null): Bitmap? {
        if (!enabled(context)) return null
        if (local != null && ArtworkStore.load(context, local) != null) return null
        covers.get(song)?.let { return it }
        // Give the receiver time to finish changing stations or updating the two fields.
        delay(1500)
        return provider.retryWhileBusy { load(context, song) }
    }

    private suspend fun load(context: Context, song: Song): CoverResult<Bitmap> =
        withContext(Dispatchers.IO) {
            lookup.withLock {
                if (!enabled(context)) return@withLock CoverResult.None
                covers.get(song)?.let { return@withLock CoverResult.Found(it) }
                if ((misses.get(song) ?: 0L) > SystemClock.elapsedRealtime()) return@withLock CoverResult.None
                val result = provider.find(song, { enabled(context) }) { ArtworkStore.decode(it) }
                currentCoroutineContext().ensureActive()
                if (!enabled(context)) return@withLock CoverResult.None
                when (result) {
                    is CoverResult.Found -> covers.put(song, result.image)
                    CoverResult.None -> misses.put(song, SystemClock.elapsedRealtime() + 30 * 60_000)
                    is CoverResult.Busy -> Unit
                }
                result
            }
        }
}
