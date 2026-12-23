package de.radiopult.app.localmusic

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.radiopult.app.R
import de.radiopult.app.RadioService
import de.radiopult.app.fsapi.DebugLog
import de.radiopult.app.fsapi.FsApiClient
import de.radiopult.app.fsapi.Nodes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.DatagramSocket
import java.net.InetAddress

data class LocalPlayerUi(
    val active: Boolean = false,
    val starting: Boolean = false,
    val radioHost: String? = null,
    val radioName: String = "",
    val queue: List<Track> = emptyList(),
    val index: Int = -1,
    val playing: Boolean = false,
    val error: String? = null,
    /** The radio's source for phone music. Not every radio lists it, so it may only be known once something plays. */
    val modeKey: Int? = null,
) {
    /** Whether [host] on source [mode] is playing this queue, so that the controls belong to it. */
    fun playsOn(host: String?, mode: Int?) = active && host != null && radioHost == host && mode != null && mode == modeKey

    val track get() = queue.getOrNull(index)
    val hasNext get() = index < queue.lastIndex
    val hasPrevious get() = index > 0
}

private const val START_ATTEMPTS = 3
private const val SOURCE_CHANGE_MS = 1500L

/**
 * Spielt Musik vom Handy auf dem Radio: das Handy stellt die Stücke per HTTP bereit,
 * der UPnP-Abspieler des Radios holt sie ab. Die Warteschlange läuft hier weiter, auch wenn
 * die App im Hintergrund ist (dafür hält [RadioService] den Prozess am Leben).
 */
object LocalPlayer {

    var ui by mutableStateOf(LocalPlayerUi())
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var app: Context? = null
    private var locks: PlaybackLocks? = null
    private var server: MusicServer? = null
    private var renderer: Renderer? = null
    private var rendererHost: String? = null
    private var address: InetAddress? = null
    private var monitor: Job? = null
    private var progress = TrackProgress(0)

    /** See [release]. The radio that still holds on to phone music, and a source to switch to for a moment. */
    private var heldHost: String? = null
    private var detour: Int? = null

    /** The radio is not ready yet. Choosing another track until then only changes where to begin. */
    private var preparing = false
    var pin: String = "1234"
        private set

    private fun show(next: LocalPlayerUi) {
        ui = next
        if (next.active && (next.playing || next.starting)) locks?.hold() else locks?.release()
    }

    /** Warteschlange [queue] ab [index] auf dem Radio [host] abspielen. */
    fun play(context: Context, host: String, pin: String, radioName: String, dmrModeKey: Int?, detourKey: Int?, queue: List<Track>, index: Int) {
        val ctx = context.applicationContext
        app = ctx
        if (locks == null) locks = PlaybackLocks(ctx)
        this.pin = pin
        detour = detourKey
        monitor?.cancel()
        if (rendererHost != host) {
            // The queue moves to another radio
            val previous = renderer.takeIf { ui.active }
            scope.launch { runCatching { previous?.stop() } }
            renderer = null
            rendererHost = null
        }
        preparing = true
        show(LocalPlayerUi(active = true, starting = true, radioHost = host, radioName = radioName, queue = queue, index = index, modeKey = dmrModeKey))
        // Now, while the app is still open: Android refuses to start the service from the background
        RadioService.update(ctx)
        monitor = scope.launch {
            try {
                if (renderer == null) {
                    renderer = Renderer.find(ctx, host) ?: throw IOException(ctx.getString(R.string.error_local_no_renderer))
                    rendererHost = host
                }
                switchToDmr(host)
                prepareServer(ctx, host)
                preparing = false
                startTrack(ui.index)
            } catch (e: IOException) {
                fail(e.message ?: ctx.getString(R.string.error_local_play))
                return@launch
            }
            watch()
        }
    }

    /** The phone can get another address while the queue plays. */
    private suspend fun prepareServer(ctx: Context, host: String) {
        val addr = localAddressFor(host)
        val radio = withContext(Dispatchers.IO) { InetAddress.getByName(host) }
        if (server == null || address != addr) {
            server?.stop()
            server = null
            server = MusicServer(DebugLog::d) { ctx.contentResolver.openInputStream(it.uri) }.also { withContext(Dispatchers.IO) { it.start(addr) } }
            address = addr
        }
        server?.client = radio
        server?.allowed = ui.queue.associateBy { it.id }
    }

    private fun closeServer() {
        server?.stop()
        server = null
        address = null
    }

    /** Start fehlgeschlagen: aufräumen, nur die Meldung bleibt stehen. */
    private fun fail(message: String) {
        closeServer()
        // Search again next time, as the radio may have changed its address
        renderer = null
        rendererHost = null
        preparing = false
        show(LocalPlayerUi(radioHost = ui.radioHost, radioName = ui.radioName, error = message))
        app?.let { RadioService.update(it) }
    }

    fun next() {
        if (ui.hasNext) jump(ui.index + 1)
    }

    fun previous() {
        if (ui.hasPrevious) jump(ui.index - 1) else jump(ui.index)
    }

    /** Wiedergabe anhalten bzw. das aktuelle Stück wieder starten. */
    fun toggle() {
        if (ui.playing) {
            // First, or the stop looks like the end of the track
            show(ui.copy(playing = false))
            scope.launch { runCatching { renderer?.stop() } }
        } else {
            jump(ui.index)
        }
    }

    private fun jump(i: Int) {
        if (!ui.active || i !in ui.queue.indices) return
        show(ui.copy(index = i, error = null))
        if (preparing) return
        monitor?.cancel()
        monitor = scope.launch {
            startOrPause(i)
            watch()
        }
    }

    /** The app moved within the track. */
    fun seeked(ms: Long) = progress.seek(ms, SystemClock.elapsedRealtime())

    /** Alles beenden: Radio stoppen, Server zu, Benachrichtigung weg. */
    fun stop() {
        val r = renderer
        scope.launch { runCatching { r?.stop() } }
        leave()
    }

    /**
     * End the queue before the radio plays something else. Some radios (Majority Quadriga) accept the choice of a
     * station while a phone track plays, but carry on with the track, so that has to stop first.
     */
    suspend fun end() {
        val r = renderer
        leave()
        try {
            r?.stop()
        } catch (ignored: IOException) {
            // The next command shows whether the radio is still there
        }
    }

    /** The source of [host] has changed anyway, so [release] is not needed any more. */
    fun sourceChanged(host: String) {
        if (holds(host)) heldHost = null
    }

    /** Whether [release] has something to do. */
    fun holds(host: String?) = host != null && host == heldHost

    /**
     * Radios without a source of their own for phone music (Majority Quadriga) play it within internet radio. After that
     * they accept every station, but play none until the source has changed. Returns true if that was necessary. The
     * radio then continues with its last station.
     */
    suspend fun release(c: FsApiClient): Boolean {
        if (!holds(c.host)) return false
        val own = c.get(Nodes.MODE)?.trim()?.toIntOrNull() ?: return false
        val other = detour?.takeIf { it != own } ?: return false
        // Never leave the radio on the other source
        withContext(NonCancellable) {
            DebugLog.d("releasing the radio after phone music: source $own, $other, $own")
            try {
                c.set(Nodes.MODE, other.toString())
                delay(SOURCE_CHANGE_MS)
            } finally {
                c.set(Nodes.MODE, own.toString())
            }
            heldHost = null
            delay(SOURCE_CHANGE_MS)
        }
        return true
    }

    /** The radio has moved on to something else, so end the queue without sending it another command. */
    fun leave() {
        monitor?.cancel()
        preparing = false
        closeServer()
        show(LocalPlayerUi())
        app?.let { RadioService.update(it) }
    }

    private suspend fun startTrack(i: Int) {
        val track = ui.queue.getOrNull(i) ?: return
        val host = ui.radioHost ?: return
        val ctx = app ?: return
        show(ui.copy(index = i, starting = true, error = null))
        prepareServer(ctx, host)
        val url = "http://${address?.hostAddress}:${server?.port}/track/${track.id}.${extension(track.mime)}"
        progress = TrackProgress(track.durationMs)
        renderer?.play(url, track)
        if (ui.modeKey == null || heldHost == host) heldHost = host
        DebugLog.d("phone music track ${i + 1} of ${ui.queue.size} started")
        show(ui.copy(starting = false, playing = true))
        app?.let { RadioService.update(it) }
    }

    /** A radio or Wi-Fi that is briefly unavailable must not cost the whole queue. */
    private suspend fun startOrPause(i: Int) {
        repeat(START_ATTEMPTS) { attempt ->
            try {
                return startTrack(i)
            } catch (e: IOException) {
                if (attempt < START_ATTEMPTS - 1) delay(2000)
                else show(ui.copy(starting = false, playing = false, error = e.message ?: app?.getString(R.string.error_local_play)))
            }
        }
        app?.let { RadioService.update(it) }
    }

    /**
     * Ende eines Stücks erkennen und das nächste starten. Wechselt jemand am Radio die Quelle
     * oder schaltet es aus, endet die Wiedergabe vom Handy.
     */
    private suspend fun watch() {
        val host = ui.radioHost ?: return
        val fs = FsApiClient(host, pin)
        var rounds = 0
        while (ui.active) {
            // Nothing can end while paused, so leave the radio alone for longer
            delay(if (ui.playing) 2000 else 10_000)
            val state = runCatching { renderer?.state() }.getOrNull()
            currentCoroutineContext().ensureActive()
            progress.update(state, SystemClock.elapsedRealtime())
            if (state == "PLAYING" && ui.modeKey == null) learnMode(fs)
            if (ui.playing) locks?.hold()
            val stopped = ui.playing && progress.seen && (state == "STOPPED" || state == "NO_MEDIA_PRESENT")
            // A stop can also mean that the radio plays something else now
            val idle = state == "STOPPED" || state == "NO_MEDIA_PRESENT"
            if ((stopped || !ui.playing || ++rounds % 3 == 0) && !stillOurs(fs, idle)) return leave()
            if (!stopped || !ui.playing) continue
            DebugLog.d("phone music stopped: $state, finished=${progress.finished()}")
            if (progress.finished() && ui.hasNext) {
                startOrPause(ui.index + 1)
            } else {
                show(ui.copy(playing = false))
                app?.let { RadioService.update(it) }
            }
        }
    }

    private suspend fun learnMode(fs: FsApiClient) {
        val mode = runCatching { fs.get(Nodes.MODE)?.trim()?.toIntOrNull() }.getOrNull()
        currentCoroutineContext().ensureActive()
        DebugLog.d("phone music plays on source $mode")
        show(ui.copy(modeKey = mode))
    }

    /**
     * False only if the radio says that it is off, on another source or, with its player for phone music [idle],
     * playing something else. Some radios play phone music as part of their internet radio source.
     */
    private suspend fun stillOurs(fs: FsApiClient, idle: Boolean): Boolean {
        val v = try {
            fs.getAll(listOf(Nodes.POWER, Nodes.MODE, Nodes.PLAY_STATUS, Nodes.INFO_NAME))
        } catch (ignored: IOException) {
            return true
        }
        val mode = v[Nodes.MODE]?.trim()?.toIntOrNull()
        val own = ui.modeKey
        val name = v[Nodes.INFO_NAME]?.trim().orEmpty()
        val track = ui.track?.title?.trim().orEmpty()
        if (idle && v[Nodes.PLAY_STATUS]?.trim() == "2" && name.isNotEmpty() && name != track) return false
        return v[Nodes.POWER]?.trim() != "0" && (own == null || mode == null || mode == own)
    }

    /** Das Radio auf seine UPnP-Quelle umschalten, damit es die Stücke annimmt. */
    private suspend fun switchToDmr(host: String) {
        val key = ui.modeKey ?: return
        val fs = FsApiClient(host, pin)
        if (fs.get(Nodes.POWER)?.trim() != "1") fs.set(Nodes.POWER, "1")
        if (fs.get(Nodes.MODE)?.trim()?.toIntOrNull() != key) {
            fs.set(Nodes.MODE, key.toString())
            delay(1500)
        }
    }

    /** Die eigene Adresse in dem Netz, in dem das Radio ist (dort muss der Server lauschen). */
    private suspend fun localAddressFor(host: String): InetAddress = withContext(Dispatchers.IO) {
        DatagramSocket().use { s ->
            s.connect(InetAddress.getByName(host), 9)
            s.localAddress.also { if (it.isAnyLocalAddress) throw IOException() }
        }
    }

    private fun extension(mime: String) = when (mime.lowercase()) {
        "audio/flac", "audio/x-flac" -> "flac"
        "audio/mp4", "audio/m4a", "audio/x-m4a" -> "m4a"
        "audio/aac" -> "aac"
        "audio/ogg", "application/ogg" -> "ogg"
        "audio/wav", "audio/x-wav" -> "wav"
        else -> "mp3"
    }
}
