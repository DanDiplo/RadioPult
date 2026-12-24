package de.radiopult.app

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI

/**
 * Logos of favorites, kept from the image the radio showed while they played. The radio does not name an image in its
 * list of favorites. Part of the opt-in for external artwork, and deleted when that is turned off.
 */
internal object LearnedLogos {
    private val files = Mutex()

    /** Raised when logos were learned or deleted, so that visible favorites load them again. */
    var revision by mutableIntStateOf(0)
        private set

    private fun dir(context: Context) = File(context.noBackupFilesDir, "learned-logos")
    private fun file(context: Context, logo: Artwork.Logo) = File(dir(context), "${logo.id}.png")

    fun read(context: Context, logo: Artwork.Logo): Bitmap? =
        if (ArtworkStore.allowExternal(context)) LogoFiles.read(file(context, logo), Long.MAX_VALUE) else null

    /** [image] is what the player shows anyway, so this usually needs no request of its own. */
    suspend fun learn(context: Context, logo: Artwork.Logo, image: Artwork.Live): Boolean {
        val bitmap = ArtworkStore.load(context, image) ?: return false
        val saved = withContext(Dispatchers.IO) {
            files.withLock {
                // The option may have been turned off during the download
                if (!ArtworkStore.allowExternal(context)) return@withLock false
                LogoFiles.write(file(context, logo), bitmap)
                file(context, logo).isFile
            }
        }
        if (saved) changed()
        return saved
    }

    suspend fun forget(context: Context, logo: Artwork.Logo) {
        withContext(Dispatchers.IO) { files.withLock { file(context, logo).delete() } }
        changed()
    }

    /** Call after the option was turned off. */
    suspend fun clear(context: Context) {
        withContext(Dispatchers.IO) {
            files.withLock { if (!ArtworkStore.allowExternal(context)) dir(context).deleteRecursively() }
        }
        changed()
    }

    private fun changed() {
        ArtworkStore.reloadLogos()
        revision++
    }
}

private val directoryPath = Regex("""/assets/\d+x\d+/(?:\d+/)+\d+\.(?:png|jpe?g)""", RegexOption.IGNORE_CASE)

/** The radio's own station directory. Images from elsewhere may be a song cover, an advert or a presenter. */
internal fun isDirectoryLogo(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    return uri.scheme.equals("https", true) && uri.rawAuthority.equals("assets.wifiradiofrontier.com", true) &&
        uri.rawQuery == null && directoryPath.matches(uri.rawPath.orEmpty())
}

/**
 * Tells when the image belongs to the station. After a change of station the radio may still report the old image, or
 * already the new one with the old name. Learning a wrong logo is worse than learning none.
 */
internal class LogoWatch {
    private var station: String? = null
    private var image: String? = null
    private var reads = 0
    /** Image of the last station that was heard long enough. */
    private var before: String? = null

    /** To be called with every read while a station plays. True if [url] can be trusted to show [station]. */
    fun settled(station: String, url: String?): Boolean {
        if (station != this.station) {
            if (reads >= READS) before = image
            this.station = station
            image = null
            reads = 0
        }
        if (url != image) {
            image = url
            reads = 0
        }
        if (url == null) return false
        reads++
        return reads >= READS && url != before
    }

    private companion object {
        /** About five seconds. */
        const val READS = 3
    }
}

/** The favorite that is playing, if the radio names the same station. The reported slot alone may be out of date. */
internal fun RadioUi.learnableLogo(): Artwork.Logo? {
    if (!connected || reconnecting || !power || !playing || buffering || !isInternetRadio(mode?.id)) return null
    val slot = presets.singleOrNull { !it.empty && isPlaying(it) } ?: return null
    val heard = StationName(station)
    val saved = StationName(slot.name)
    if (heard.match(saved) == StationMatch.NONE && saved.match(heard) == StationMatch.NONE) return null
    return logoFor(slot)
}
