package de.radiopult.app

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore
import android.util.AtomicFile
import android.util.LruCache
import de.radiopult.app.fsapi.DebugLog
import de.radiopult.app.fsapi.RadioRequests
import de.radiopult.app.fsapi.closeAfterReply
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.job
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Shared by Compose and the media service. Chosen logos are saved here, others by [LearnedLogos]. */
object ArtworkStore {
    fun allowExternal(context: Context) =
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE).getBoolean("external_art", false)

    private const val MAX_BYTES = 5 * 1024 * 1024
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val permits = Semaphore(3)
    private val cache = object : LruCache<Artwork, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: Artwork, value: Bitmap) = value.allocationByteCount
    }
    private val misses = LruCache<Artwork, Long>(256)
    private val pending = mutableMapOf<Artwork, Deferred<Bitmap?>>()

    suspend fun load(context: Context, source: Artwork): Bitmap? {
        val key = if (source is Artwork.Logo) source.copy(query = null) else source
        val app = context.applicationContext
        val work = synchronized(this) {
            cache.get(key)?.let { return it }
            if ((misses.get(key) ?: 0L) > SystemClock.elapsedRealtime()) return null
            pending.getOrPut(key) {
                scope.async(start = CoroutineStart.LAZY) {
                    val result = permits.withPermit {
                        runCatching {
                            when (key) {
                                is Artwork.Live -> liveImage(app, key)?.let { decode(it) }
                                is Artwork.Local -> embedded(app, key.id)
                                is Artwork.Logo -> chosen(app, key) ?: LearnedLogos.read(app, key)
                            }
                        }.getOrNull()
                    }
                    synchronized(this@ArtworkStore) {
                        if (pending[key] === coroutineContext.job) {
                            pending.remove(key)
                            if (result == null) misses.put(key, SystemClock.elapsedRealtime() + 60_000)
                            else cache.put(key, result)
                        }
                    }
                    result
                }
            }
        }
        return work.await()
    }

    private fun chosen(context: Context, key: Artwork.Logo) =
        runCatching { file(context, key).openRead().use { it.readBounded(MAX_BYTES) }?.let { decode(it) } }.getOrNull()

    /** Forget which logos exist, after some were learned or deleted. */
    internal fun reloadLogos() = synchronized(this) {
        cache.snapshot().keys.filterIsInstance<Artwork.Logo>().forEach { cache.remove(it) }
        misses.snapshot().keys.filterIsInstance<Artwork.Logo>().forEach { misses.remove(it) }
        // A load that has already begun must not bring the old state back
        pending.keys.removeAll { it is Artwork.Logo }
        Unit
    }

    private suspend fun liveImage(app: Context, key: Artwork.Live): ByteArray? {
        if (!URL(key.url).host.equals(key.host, true)) {
            return if (allowExternal(app)) download(key.url, MAX_BYTES) else null
        }
        return RadioRequests.run(key.host) {
            val start = SystemClock.elapsedRealtime()
            try {
                download(key.url, MAX_BYTES, redirects = allowExternal(app), fromRadio = true)
            } finally {
                DebugLog.d("radio artwork request: ${SystemClock.elapsedRealtime() - start}ms")
            }
        }
    }

    private fun embedded(context: Context, id: Long): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id))
            retriever.embeddedPicture?.takeIf { it.size <= MAX_BYTES }?.let { decode(it) }
        } finally {
            retriever.release()
        }
    }

    internal fun connection(url: String, redirects: Boolean) =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 3500
            readTimeout = 4500
            instanceFollowRedirects = redirects
            setRequestProperty("User-Agent", "RadioPult/1.8 (https://github.com/CSchoch/RadioPult)")
        }

    internal fun download(url: String, limit: Int, redirects: Boolean = true, image: Boolean = false, fromRadio: Boolean = false): ByteArray? {
        val connection = connection(url, redirects)
        if (fromRadio) connection.closeAfterReply()
        return try {
            val code = connection.responseCode
            if (code !in 200..299 || connection.contentLengthLong > limit) return null
            // Some directory entries name the audio stream as the logo
            val type = connection.contentType?.lowercase().orEmpty()
            if (image && (type.startsWith("audio/") || type.startsWith("video/") || type.startsWith("text/"))) return null
            connection.inputStream.use { it.readBounded(limit) }
        } finally {
            connection.disconnect()
        }
    }

    internal fun decode(data: ByteArray, target: Int = 512): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, opts)
        if (opts.outWidth !in 1..16384 || opts.outHeight !in 1..16384) return null
        opts.inSampleSize = sampleSize(opts.outWidth, opts.outHeight, target)
        opts.inJustDecodeBounds = false
        val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size, opts) ?: return null
        val scale = target.toFloat() / maxOf(bitmap.width, bitmap.height)
        return if (scale >= 1) bitmap else Bitmap.createScaledBitmap(
            bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true,
        )
    }

    suspend fun importImage(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBounded(MAX_BYTES) }?.let { decode(it, 256) }
        }.getOrNull()
    }

    private fun file(context: Context, key: Artwork.Logo) =
        AtomicFile(File(context.noBackupFilesDir, "logo-${key.id}.png"))

    suspend fun save(context: Context, logo: Artwork.Logo, bitmap: Bitmap?) = withContext(Dispatchers.IO) {
        val key = logo.copy(query = null)
        val file = file(context, key)
        if (bitmap == null) {
            // Without a chosen logo it is the learned one that the user wants to get rid of
            if (chosen(context, key) != null) file.delete() else LearnedLogos.forget(context, key)
        } else {
            val stream = file.startWrite()
            try {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
                file.finishWrite(stream)
            } catch (e: Exception) {
                file.failWrite(stream)
                throw e
            }
        }
        synchronized(this@ArtworkStore) {
            pending.remove(key)
            misses.remove(key)
            if (bitmap != null) cache.put(key, bitmap) else cache.remove(key)
        }
    }
}
