package de.radiopult.app

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.radiopult.app.fsapi.Discovery
import de.radiopult.app.fsapi.FormResult
import de.radiopult.app.fsapi.FsApiClient
import de.radiopult.app.fsapi.FsApiException
import de.radiopult.app.fsapi.MenuBusyException
import de.radiopult.app.fsapi.RadioHttpException
import de.radiopult.app.fsapi.DebugLog
import de.radiopult.app.fsapi.Nodes
import de.radiopult.app.fsapi.PlayCaps
import de.radiopult.app.fsapi.RadioDevice
import de.radiopult.app.fsapi.RadioSetup
import de.radiopult.app.fsapi.Values
import de.radiopult.app.fsapi.WrongPinException
import de.radiopult.app.fsapi.pollPauseMs
import de.radiopult.app.fsapi.sendForm
import de.radiopult.app.localmusic.LocalPlayer
import de.radiopult.app.localmusic.Track
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

data class Mode(val key: Int, val label: String, val id: String = "") {

    /** Meldet das Radio netRemote.nav.caps nicht: Quellen ohne Liste (UKW, AUX, Bluetooth …) am Namen erkennen. */
    val browsable: Boolean
        get() {
            val i = id.uppercase()
            return i != "FM" && NOT_BROWSABLE.none { i.contains(it) }
        }

    /** UPnP-Abspieler („Musik-Abspieler“, DMR): hier spielt das Radio Musik vom Handy. */
    val isDmr get() = id.uppercase().contains("DMR")

    val isInternetRadio get() = isInternetRadio(id)

    /** Überschrift der Liste dieser Quelle; null, wenn der Name der Quelle passt. */
    @get:StringRes
    val listTitleRes: Int?
        get() = when {
            isInternetRadio(id) || id.equals("DAB", ignoreCase = true) -> R.string.browse_station_list
            id.equals("CD", ignoreCase = true) -> R.string.browse_track_list
            else -> null
        }
}

/** Newer radios name the source after its station directory. Podcasts from there are a source of their own. */
internal fun isInternetRadio(mode: String?) = mode?.uppercase() in setOf("IR", "AIRABLE_RADIO")

private val NOT_BROWSABLE = listOf("AUX", "BLUETOOTH", "SPDIF", "OPTICAL", "LINE", "SPOTIFY", "AIRPLAY", "HDMI", "DMR")

/**
 * Speicherplatz für einen Favoriten; [name] ist leer, wenn der Platz frei ist.
 * [type] und [url] liefern nur neuere Radios (für „Name und Adresse ändern“).
 */
data class Preset(val key: Int, val name: String, val type: String = "", val url: String = "") {
    val empty get() = name.isEmpty()
}

internal fun List<Preset>.swapped(i: Int, j: Int) = toMutableList().apply {
    val a = this[i]
    val b = this[j]
    this[i] = b.copy(key = a.key)
    this[j] = a.copy(key = b.key)
}

/** UKW-Bereich des Radios in kHz. */
data class FmRange(val lower: Int, val upper: Int, val step: Int)

/** Mehr zum laufenden Titel (Infoknopf), wie UNDOK es zeigt. */
data class TrackDetails(
    val album: String = "",
    val description: String = "",
    val artistDescription: String = "",
    val albumDescription: String = "",
    val provider: String = "",
    /** Only for DAB: ID of the station, empty if the radio does not report it. */
    val dabId: String? = null,
) {
    val empty get() = listOf(album, description, artistDescription, albumDescription, provider).all { it.isBlank() }
}

/** Read with every poll, whatever the source is. At most ten, so that they fit into one request. */
private val COMMON_NODES = listOf(
    Nodes.POWER, Nodes.MODE, Nodes.VOLUME, Nodes.MUTE, Nodes.INFO_NAME, Nodes.INFO_TEXT, Nodes.INFO_ARTIST,
    Nodes.PLAY_STATUS, Nodes.INFO_GRAPHIC, Nodes.NAV_CAPS,
)

data class RadioUi(
    val host: String = "",
    val connected: Boolean = false,
    /** The radio stopped answering. All other values are the last known ones. */
    val reconnecting: Boolean = false,
    val error: String? = null,
    val name: String = "",
    val power: Boolean = false,
    val modeKey: Int? = null,
    val modes: List<Mode> = emptyList(),
    val volume: Int = 0,
    val volumeMax: Int = 32,
    val muted: Boolean = false,
    val station: String = "",
    val text: String = "",
    val artist: String = "",
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val coverUrl: String? = null,
    /** Only for broadcasters: changes when the image under the same address should be loaded again. */
    val coverDetail: String? = null,
    val presets: List<Preset> = emptyList(),
    val presetsLoading: Boolean = true,
    /** The radio did not get its menu ready, so an empty list does not mean that there are no favorites. */
    val presetsUnread: Boolean = false,
    /** Ob das Radio für die aktuelle Quelle eine Liste anbietet (netRemote.nav.caps); null = meldet es nicht. */
    val navigable: Boolean? = null,
    /** Ob sich Favoriten direkt ändern lassen (Name, Adresse; netRemote.nav.caps Bit 2); null = meldet es nicht. */
    val presetsEditable: Boolean? = null,
    /**
     * Ob das Radio Favoriten löschen bzw. verschieben kann (netRemote.nav.preset.delete / .swap);
     * ältere Radios (z. B. FS2026 mit Firmware V2.14) kennen beides nicht. null = noch unbekannt.
     */
    val presetDelete: Boolean? = null,
    val presetMove: Boolean? = null,
    /** Fähigkeiten der laufenden Quelle; null = meldet das Radio nicht (dann alles anbieten). */
    val caps: PlayCaps? = null,
    val shuffle: Boolean? = null,
    /** 0 = aus, 1 = alle, 2 = einen Titel. */
    val repeat: Int? = null,
    val positionMs: Long? = null,
    val durationMs: Long? = null,
    /** Zeitpunkt (SystemClock.elapsedRealtime), zu dem [positionMs] gelesen wurde – zum Weiterzählen. */
    val positionReadAt: Long = 0,
    val album: String = "",
    /** Identity of the playing DAB station; null = unknown, or not reported by the radio. */
    val dabService: DabService? = null,
    /** Recent texts of the station; empty for sources without a broadcaster. */
    val broadcast: Broadcast = Broadcast(),
    /** UKW: eingestellte Frequenz in kHz. */
    val frequency: Int? = null,
    val fmRange: FmRange? = null,
    /** Favorit, der laut Radio gerade läuft (netRemote.nav.preset.currentPreset). */
    val currentPreset: Int? = null,
    val details: TrackDetails? = null,
) {
    val mode get() = modes.firstOrNull { it.key == modeKey }

    /** Wie UNDOK der Angabe des Radios folgen; ohne sie nach dem Namen der Quelle raten. */
    val listAvailable get() = navigable ?: mode?.browsable ?: false

    val isDab get() = mode?.id?.uppercase() in setOf("DAB", "DAB+")
    val isFm get() = mode?.id.equals("FM", ignoreCase = true)
    val isBluetooth get() = mode?.id?.contains("BLUETOOTH", ignoreCase = true) == true

    /** Ohne Angabe des Radios zeigen wie bisher; sonst wie UNDOK nur, was die Quelle kann. */
    val canSkip get() = caps == null || caps.bits == 0L || caps.skipNext || caps.skipPrevious
    val canShuffle get() = caps?.shuffle == true && shuffle != null
    val canRepeat get() = caps?.repeat == true && repeat != null
    val canSeek get() = !reconnecting && caps?.seek == true && (durationMs ?: 0) > 0

    fun validPresets(): List<Preset> {
        val counts = presets.groupingBy { it.key }.eachCount()
        return presets.filter { it.key >= 0 && counts[it.key] == 1 }
    }

    /** Ist [preset] der laufende Sender? Erst die Angabe des Radios, sonst der Name. */
    private val playingSlot by lazy {
        val selected = presets.singleOrNull { it.key == currentPreset && !it.empty }
        selected ?: run {
            val current = StationName(station)
            presets.singleOrNull {
                val preset = StationName(it.name)
                !it.empty && (current.match(preset) != StationMatch.NONE || preset.match(current) != StationMatch.NONE)
            }
        }
    }

    fun isPlaying(preset: Preset) = preset == playingSlot
}

/**
 * Eintrag der Sender-/Titelliste: Ordner, Abspielbares, Suche, Formular oder Hinweis.
 * [contextMenu]: das Radio bietet für den Eintrag ein Kontextmenü an.
 */
data class NavItem(val key: Int, val name: String, val type: Int, val contextMenu: Boolean = false) {
    val folder get() = type == 0
    val search get() = type == 2
    val form get() = type == 4
    val message get() = type == 5
    val playable get() = type == 1
}

/** Feld eines Formulars des Radios (z. B. Anmeldung bei einem Musikdienst). */
data class FormField(
    val key: Int,
    /** 0 Text, 1 Passwort, 2 Auswahl, 3 Knopf, 4 Beschreibung, 5 Abo, 6 Mehrfachauswahl */
    val type: Int,
    val id: String,
    val label: String,
    val description: String,
    val options: List<Choice> = emptyList(),
) {
    val text get() = type == 0 || type == 1
    val password get() = type == 1
    val choice get() = type == 2 || type == 6
    val button get() = type == 3 || type == 5
}

data class NavForm(val title: String, val fields: List<FormField>)

/** Kontextmenü eines Eintrags: eigene kleine Liste, die das Radio dafür aufbaut. */
data class ContextMenuUi(
    val title: String,
    val loading: Boolean = true,
    val items: List<NavItem> = emptyList(),
    val error: String? = null,
)

data class BrowseUi(
    val loading: Boolean = false,
    /** [loading] only continues the list already shown. */
    val loadingMore: Boolean = false,
    val scanning: Boolean = false,
    /** Beim DAB-Suchlauf: bisher gefundene Sender (netRemote.nav.dabScanUpdate). */
    val scanFound: Int? = null,
    val path: List<String> = emptyList(),
    /** Only ordinary Internet radio folders are eligible for a preview. */
    val folderTrail: List<NavItem>? = null,
    val radioDepth: Int? = null,
    val items: List<NavItem> = emptyList(),
    val receivedCount: Int = 0,
    val reportedTotal: Int? = null,
    /** The list continues after this key. */
    val next: Int? = null,
    /** There are more entries, but the radio does not return them. */
    val stuck: Boolean = false,
    val error: String? = null,
    /** Beschreibung des geöffneten Ordners (z. B. Album- oder Künstlertext) und Erscheinungsdatum. */
    val description: String = "",
    val releaseDate: Long? = null,
    val form: NavForm? = null,
    /** Button of [form] that waits for permission to send a password unencrypted. */
    val plainFormButton: FormField? = null,
    val contextMenu: ContextMenuUi? = null,
)

data class Choice(val key: Int, val label: String)

/** The last attempt to connect to [host] failed. */
data class ConnectFailure(val host: String, val wrongPin: Boolean)

/** Eintrag der Zeitzonenliste des Radios: Abstand zu UTC in Sekunden und Name der Region. */
data class TimeZoneChoice(val key: Int, val offset: Int, val region: String)

data class SettingsUi(
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val model: String? = null,
    val version: String? = null,
    val ip: String? = null,
    val mac: String? = null,
    val network: String? = null,
    val signal: Int? = null,
    val languages: List<Choice> = emptyList(),
    val languageKey: Int? = null,
    /** Schlummer-Restzeit in Sekunden; null = vom Radio nicht unterstützt. */
    val sleepSeconds: Int? = null,
    val clock24: Boolean? = null,
    val clockSources: List<Choice> = emptyList(),
    val clockSourceKey: Int? = null,
    /** Rohname der Zeitquellen (DAB, FM, NETWORK, NO_UPDATE …) je Schlüssel. */
    val clockSourceIds: Map<Int, String> = emptyMap(),
    val timeZones: List<TimeZoneChoice> = emptyList(),
    val timeZone: String? = null,
    val utcOffset: Int? = null,
    val dst: Boolean? = null,
    /** Ob sich Datum und Uhrzeit von Hand stellen lassen (netRemote.sys.clock.localDate). */
    val manualClock: Boolean = false,
    // Netzwerk
    val wired: Boolean = false,
    val dhcp: Boolean? = null,
    val subnet: String? = null,
    val gateway: String? = null,
    val dns1: String? = null,
    val dns2: String? = null,
    // Klang
    /** Verzögerung für externe Lautsprecher in ms; null = vom Radio nicht unterstützt. */
    val extDelay: Int? = null,
    val extDelayMax: Int? = null,
    /** Qualität der Internet-Streams: 0 niedrig, 1 normal, 2 hoch. */
    val streamQuality: Int? = null,
)

/** Bluetooth des Radios: sichtbar zum Koppeln und die verbundenen Geräte. */
data class BluetoothUi(
    val loading: Boolean = false,
    val discoverable: Boolean? = null,
    val devices: List<BluetoothDevice> = emptyList(),
)

/** [state]: 0 getrennt, 1 verbunden, 2 gekoppelt. */
data class BluetoothDevice(val key: Int, val name: String, val state: Int)

data class EqPreset(val key: Int, val label: String)
data class EqBand(val index: Int, val label: String, val min: Int, val max: Int, val value: Int = 0)

data class EqualizerUi(
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val presets: List<EqPreset> = emptyList(),
    val presetKey: Int? = null,
    val customKey: Int? = null,
    val bands: List<EqBand> = emptyList(),
    val loudness: Boolean? = null,
) {
    val available get() = presets.isNotEmpty() || bands.isNotEmpty() || loudness != null

    /** Bänder und Loudness wirken nur im eigenen Preset („My EQ“) – falls das Radio eines hat. */
    val customActive get() = customKey == null || customKey == presetKey
}

/** Das Radio liefert lange Beschreibungen in Stücken; dieses Zeichen heißt „es kommt noch mehr“. */
private const val MORE_MARKER = "~!@#$~"

/**
 * Abspielen bzw. anhalten. Das Radio kennt kein Pause/Fortsetzen, nur Abspielen (1) und Stopp (0);
 * manche lehnen Stopp bei Internetradio ab oder ignorieren es, dort beendet Pause (2) den Stream.
 */
internal suspend fun FsApiClient.playOrStop(play: Boolean) {
    if (play) {
        if (!set(Nodes.PLAY_CONTROL, "1")) throw FsApiException(R.string.error_play_rejected)
        return
    }
    val accepted = set(Nodes.PLAY_CONTROL, "0")
    if (accepted) delay(800)
    if (!accepted || get(Nodes.PLAY_STATUS)?.trim() == "2") {
        if (!set(Nodes.PLAY_CONTROL, "2")) throw FsApiException(R.string.error_stop_rejected)
    }
}

private val CUSTOM_EQ = Regex("my ?eq|mein|eigen|benutzer|custom|user", RegexOption.IGNORE_CASE)

class RadioViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("radiopult", Context.MODE_PRIVATE)
    private val pins = PinStore(app)
    private val rememberedFavorites = RememberedFavorites(app)
    private val logoWatch = LogoWatch()
    private var learnedLogo: Pair<String, String>? = null

    val appearance = Appearance(app)

    var devices by mutableStateOf<List<RadioDevice>>(emptyList())
        private set
    var scanning by mutableStateOf(false)
        private set
    var connecting by mutableStateOf(false)
        private set
    var connectError by mutableStateOf<String?>(null)
        private set

    /** Das Radio, mit dem gerade verbunden wird. */
    var connectingHost by mutableStateOf<String?>(null)
        private set
    var current by mutableStateOf<RadioDevice?>(null)
        private set
    var ui by mutableStateOf(RadioUi())
        private set

    /** Last known favorites of the current radio by source, see [RememberedFavorites]. */
    private var remembered by mutableStateOf<Map<Int, List<Preset>>>(emptyMap())

    /** Source whose remembered favorites are shown while the radio stays on another one. */
    private var previewMode by mutableStateOf<Int?>(null)
    var eq by mutableStateOf(EqualizerUi())
        private set
    var browse by mutableStateOf(BrowseUi())
        private set
    var settings by mutableStateOf(SettingsUi())
        private set
    var bluetooth by mutableStateOf(BluetoothUi())
        private set

    /** Kurze Rückmeldung für die Unterseiten (Snackbar); [consumeNotice] löscht sie. */
    var notice by mutableStateOf<String?>(null)
        private set

    /** Shown beside the radio in the device list. */
    var connectFailure by mutableStateOf<ConnectFailure?>(null)
        private set
    private var connectJob: Job? = null
    private var connectAttempt = 0

    private var client: FsApiClient? = null

    /** Andere Radios (Multiroom, Stereo) mit ihrer gespeicherten PIN. */
    private val otherClients = mutableMapOf<String, FsApiClient>()

    val multiroom = MultiroomController(
        viewModelScope,
        clientFor = { host ->
            client?.takeIf { host == current?.host } ?: otherClients.getOrPut(host) { FsApiClient(host, savedPin(host)) }
        },
        text = { id, args -> str(id, *args) },
        onNotice = { notice = it },
    )
    private var pollJob: Job? = null
    private val refreshRequests = Channel<Unit>(Channel.CONFLATED)
    private val commands = CommandGate()
    private val eqCommands = CommandGate()
    private val settingCommands = CommandGate()
    private var failedReads = 0
    var changingPreset by mutableStateOf(false)
        private set

    /** What the app is doing while [changingPreset]. */
    @get:StringRes
    var presetBusyText by mutableStateOf(R.string.preset_busy)
        private set
    private var presetJob: Job? = null
    private var visible = false
    private val presetTracker = PresetTracker()
    private var loggedPlayer: String? = null
    private val dabTracker = DabTracker()
    private var browseJob: Job? = null
    private val previews = DirectoryPreviews(SystemClock::elapsedRealtime)
    var browsePreview by mutableStateOf<BrowseUi?>(null)
        private set
    private var browserVisible = false

    /** Source whose list is open, so that rotating the phone does not start at the top again. */
    private var browserMode: Int? = null
    private var browseNumber = 0
    private var contextNumber = 0

    private fun str(@StringRes id: Int, vararg args: Any): String = getApplication<Application>().getString(id, *args)

    private fun plural(@PluralsRes id: Int, n: Int): String = getApplication<Application>().resources.getQuantityString(id, n, n)

    /** Meldung für die Anzeige: Fehler des Radios übersetzt, sonst die Systemmeldung oder [fallback]. */
    private fun describe(e: IOException, @StringRes fallback: Int): String =
        if (e is FsApiException) e.describe(getApplication()) else e.message ?: str(fallback)

    init {
        prefs.getString("last_host", null)?.let { host ->
            val last = RadioDevice(host, savedRadioName(host) ?: host)
            devices = listOf(last)
            // Beim Start gleich mit dem zuletzt genutzten Radio verbinden; klappt das nicht, bleibt die Liste.
            if (hasSavedPin(host)) connect(last, savedPin(host))
        }
        scan()
    }

    fun savedPin(host: String): String = pins[host] ?: "1234"

    /** Wurde mit diesem Radio schon einmal erfolgreich verbunden, ist seine PIN gespeichert. */
    fun hasSavedPin(host: String): Boolean = pins[host] != null

    private fun savedRadioName(host: String): String? =
        prefs.getString("name_$host", null) ?: if (prefs.getString("last_host", null) == host) {
            resolveRadioName(host, prefs.getString("last_name", null)).takeUnless { it == host }
        } else null

    /** Nach der Ersteinrichtung: neues Radio vorn in die Liste. */
    fun addDevice(device: RadioDevice) {
        devices = (listOf(device) + devices).distinctBy { it.host }
    }

    fun clearError() {
        connectError = null
    }

    fun scan() {
        if (scanning) return
        viewModelScope.launch {
            scanning = true
            try {
                val found = Discovery.discover(getApplication<Application>())
                val namedDevices = found.map { device ->
                    device.copy(name = resolveRadioName(device.host, device.name, savedRadioName(device.host)))
                }
                devices = (namedDevices + devices).distinctBy { it.host }
            } catch (ignored: Exception) {
                // Suche fehlgeschlagen – manuelle IP bleibt möglich
            } finally {
                scanning = false
            }
        }
    }

    /** [onFailed] läuft, wenn die Verbindung nicht klappt; true, wenn die (gespeicherte) PIN nicht stimmt. */
    fun connect(device: RadioDevice, pin: String, onFailed: (wrongPin: Boolean) -> Unit = {}) {
        if (connecting) return
        val attempt = ++connectAttempt
        connecting = true
        connectingHost = device.host
        connectError = null
        connectFailure = null
        connectJob = viewModelScope.launch {
            fun failed(message: String, wrongPin: Boolean) {
                // A request already on its way cannot be stopped and may still fail after Cancel
                if (attempt != connectAttempt) return
                connectError = message
                connectFailure = ConnectFailure(device.host, wrongPin)
                if (devices.none { it.host == device.host }) devices = devices + device
                onFailed(wrongPin)
            }
            val c = FsApiClient(device.host, pin)
            try {
                val fallbackName = resolveRadioName(device.host, device.name, savedRadioName(device.host))
                val name = resolveRadioName(device.host, c.get(Nodes.FRIENDLY_NAME), fallbackName)
                val initial = readCapabilities(c).copy(host = device.host, name = name)
                // wie UNDOK: dem Radio sagen, wer es steuert (manche zeigen das an)
                runCatching { c.set(Nodes.CONTROLLER_NAME, controllerName()) }
                // Nothing is changed before this point, so a cancelled attempt leaves no trace
                currentCoroutineContext().ensureActive()
                if (attempt != connectAttempt) return@launch
                pins[device.host] = pin
                prefs.edit()
                    .putString("last_host", device.host)
                    .putString("name_${device.host}", name.takeUnless { it == device.host })
                    .putString("last_name", name)
                    .apply()
                val dev = device.copy(name = name)
                devices = (listOf(dev) + devices).distinctBy { it.host }
                clearRadio()
                client = c
                ui = initial
                remembered = rememberedFavorites[dev.host]
                current = dev
                RadioService.attach(getApplication(), dev.host, pin, name, ui.modes)
                startPolling()
            } catch (e: FsApiException) {
                val wrongPin = e is WrongPinException
                failed(if (wrongPin) str(R.string.error_wrong_pin_connect) else e.describe(getApplication()), wrongPin)
            } catch (ignored: IOException) {
                failed(str(R.string.error_unreachable, device.host), wrongPin = false)
            } finally {
                if (attempt == connectAttempt) {
                    connecting = false
                    connectingHost = null
                }
            }
        }
    }

    fun cancelConnect() {
        if (!connecting) return
        connectAttempt++
        connectJob?.cancel()
        connecting = false
        connectingHost = null
        connectError = null
    }

    fun disconnect() {
        cancelConnect()
        RadioService.detach(getApplication())
        clearRadio()
    }

    /** Forget everything about the current radio. Requests still on their way are ignored from now on. */
    private fun clearRadio() {
        RadioService.setAppPolling(null)
        browserMode = null
        pollJob?.cancel()
        pollJob = null
        browseJob?.cancel()
        previews.clear()
        browsePreview = null
        presetJob?.cancel()
        markPresetBusy(false)
        client = null
        current = null
        commands.reset()
        eqCommands.reset()
        settingCommands.reset()
        presetTracker.reset()
        dabTracker.reset()
        failedReads = 0
        loggedPlayer = null
        browseNumber++
        contextNumber++
        ui = RadioUi()
        remembered = emptyMap()
        previewMode = null
        eq = EqualizerUi()
        browse = BrowseUi()
        settings = SettingsUi()
        bluetooth = BluetoothUi()
        multiroom.reset()
        otherClients.clear()
    }

    private fun markPresetBusy(on: Boolean) {
        changingPreset = on
        RadioService.presetBusy = on
    }

    /** Medien-Benachrichtigung und Sperrbildschirm-Steuerung (aus ab Werk). */
    var notificationOn by mutableStateOf(RadioService.notificationEnabled(app))
        private set

    fun setNotification(on: Boolean) {
        notificationOn = on
        RadioService.setNotificationEnabled(getApplication(), on)
    }

    /** Musik vom Handy auf diesem Radio abspielen: [queue] ab Stück [index]. */
    fun playLocal(queue: List<Track>, index: Int) {
        val dev = current ?: return
        LocalPlayer.play(
            getApplication(), dev.host, savedPin(dev.host), dev.name,
            ui.modes.firstOrNull { it.isDmr }?.key, detourSource(), queue, index,
        )
    }

    fun loadMultiroom() {
        current?.host?.let { multiroom.load(it, ui.volumeMax) }
    }

    /** Name dieses Handys, so wie der Nutzer es in den Einstellungen genannt hat. */
    private fun controllerName(): String {
        val device = runCatching {
            Settings.Global.getString(getApplication<Application>().contentResolver, Settings.Global.DEVICE_NAME)
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: Build.MODEL
        return "RadioPult ($device)".take(32)
    }

    fun consumeNotice() {
        notice = null
    }

    fun onVisible() {
        visible = true
        DebugLog.d("app visible")
        if (client != null) startPolling()
    }

    fun onHidden() {
        visible = false
        DebugLog.d("app hidden")
        RadioService.setAppPolling(null)
        pollJob?.cancel()
        pollJob = null
    }

    fun retryConnection() {
        if (client == null || ui.connected || ui.error == null) return
        ui = ui.copy(error = null)
        startPolling()
    }

    private fun startPolling() {
        if (!visible) return
        RadioService.setAppPolling(client?.host)
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            while (isActive) {
                refreshRequests.tryReceive()
                refresh()
                // Try again soon after a single failure, so that a real loss shows up quickly
                val pause = if (failedReads == 1) 500L else pollPauseMs(failedReads, 2500L)
                if (withTimeoutOrNull(pause) { refreshRequests.receive() } != null) delay(80)
            }
        }
    }

    private suspend fun readCapabilities(c: FsApiClient): RadioUi {
        val steps = c.get(Nodes.VOLUME_STEPS)?.trim()?.toIntOrNull() ?: 33
        val modes = try {
            c.list(Nodes.VALID_MODES)
                .also { all ->
                    DebugLog.d("sources: " + all.joinToString { "${it.key}=${it.fields["id"]?.trim()}" + if (it.fields["selectable"]?.trim() == "0") " (hidden)" else "" })
                }
                .filter { it.fields["selectable"]?.trim() != "0" }
                .map { item ->
                    val label = item.fields["label"]?.trim().orEmpty()
                    val id = item.fields["id"]?.trim().orEmpty()
                    Mode(item.key, label.ifEmpty { id }, id)
                }
                .filter { it.key >= 0 }.distinctBy { it.key }
        } catch (ignored: IOException) {
            emptyList()
        }
        val fm = c.getAll(listOf(Nodes.FM_LOWER, Nodes.FM_UPPER, Nodes.FM_STEP))
        val lower = fm[Nodes.FM_LOWER]?.trim()?.toIntOrNull()
        val upper = fm[Nodes.FM_UPPER]?.trim()?.toIntOrNull()
        val range = if (lower != null && upper != null && upper > lower) {
            FmRange(lower, upper, fm[Nodes.FM_STEP]?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: 50)
        } else null
        // fehlt der Knoten, antwortet das Radio FS_NODE_DOES_NOT_EXIST – dann Löschen/Verschieben gar nicht anbieten
        val delete = runCatching { c.has(Nodes.PRESET_DELETE) }.getOrNull()
        val move = runCatching { c.has(Nodes.PRESET_SWAP) }.getOrNull()
        DebugLog.d("preset caps: delete=$delete move=$move")
        return RadioUi(
            volumeMax = (steps - 1).coerceAtLeast(1), modes = modes, fmRange = range,
            presetDelete = delete, presetMove = move,
        )
    }

    /** Favoriten der Quelle [mode] laden; bis die Liste zweimal gleich ankommt, bei jeder Abfrage erneut. */
    private suspend fun loadPresets(c: FsApiClient, mode: Int, version: Long): List<Preset> {
        val loaded = try {
            readPresets(c, mode)
        } catch (ignored: MenuBusyException) {
            // Also remember this if a command came in between, or the next poll restarts the menu
            if (client === c && !changingPreset) presetTracker.onBusy(mode)
            return ui.presets.takeIf { ui.modeKey == mode }.orEmpty()
        }
        if (client !== c || changingPreset || !commands.accepts(version)) return ui.presets
        return presetTracker.onLoaded(mode, loaded)
            ?: if (ui.modeKey == mode) ui.presets else emptyList()
    }

    /** One attempt to read the favorites. Null if that failed or the radio is on another source than [mode]. */
    private suspend fun readPresets(c: FsApiClient, mode: Int): List<Preset>? =
        try {
            // nach einem Quellenwechsel hängt die Liste im Radio sonst noch an der alten Quelle
            if (presetTracker.isWaiting(mode)) {
                // Only look again. The other values should not have to wait for the menu.
                awaitNav(c, maxMs = 300)
            } else {
                if (presetTracker.needsReset(mode)) c.set(Nodes.NAV_STATE, "0")
                c.set(Nodes.NAV_STATE, "1")
                awaitNav(c, maxMs = 3000)
            }
            // auch freie Plätze behalten – dort kann ein Sender gespeichert werden
            val list = c.list(Nodes.PRESETS, strict = true).map { item ->
                Preset(item.key, item.text("name"), item.text("type"), item.text("url"))
            }
            DebugLog.d("presets mode=$mode: " + list.joinToString { "${it.key}=${it.name}" })
            list.takeIf { c.get(Nodes.MODE)?.trim()?.toIntOrNull() == mode } // inzwischen umgeschaltet
        } catch (e: MenuBusyException) {
            throw e
        } catch (ignored: IOException) {
            null // beim nächsten Durchlauf erneut versuchen
        }

    /** Keep the favorites of [mode] for the time when the radio plays another source. */
    private fun rememberFavorites(host: String, mode: Int, presets: List<Preset>) {
        val filled = presets.filter { it.key >= 0 && !it.empty }
        if (filled == remembered[mode].orEmpty()) return
        remembered = if (filled.isEmpty()) remembered - mode else remembered + (mode to filled)
        rememberedFavorites[host] = remembered
    }

    /** Keep the station's image as the logo of the playing favorite, once per change of either. */
    private fun learnLogo() {
        val now = ui
        val url = now.coverUrl?.takeIf(::isDirectoryLogo)
        val settled = logoWatch.settled("${now.host}\u0000${now.modeKey}\u0000${now.station}", url)
        val image = now.liveImage(appearance.externalArt)
        if (!appearance.externalArt || image == null) {
            learnedLogo = null
            return
        }
        if (!settled) return
        val logo = now.learnableLogo() ?: return
        val found = logo.id to image.url
        if (found == learnedLogo) return
        learnedLogo = found
        viewModelScope.launch {
            val saved = LearnedLogos.learn(getApplication(), logo, image)
            // A failed image is not requested again for a minute
            if (saved) DebugLog.d("station logo saved") else if (learnedLogo == found) learnedLogo = null
        }
    }

    /** The radio may behave differently without a station, so the log notes each change. */
    private fun logPlayer(state: String) {
        if (state == loggedPlayer) return
        loggedPlayer = state
        DebugLog.d("player $state")
    }

    private suspend fun refresh() {
        val c = client ?: return
        val start = commands.version
        fun stale() = client !== c || !commands.accepts(start)
        try {
            // In standby only the power state matters. Otherwise read it with the rest, as each request is a connection.
            val standby = !ui.power && c.get(Nodes.POWER)?.trim() == "0"
            val common = if (standby) emptyMap() else c.getAll(COMMON_NODES)
            val power = when {
                standby -> false
                else -> when (common[Nodes.POWER]?.trim()) {
                    "0" -> false
                    "1" -> true
                    else -> throw IOException("Missing power state")
                }
            }
            if (stale()) return
            if (!power) {
                failedReads = 0
                previewMode = null
                ui = ui.copy(connected = true, reconnecting = false, error = null, power = false)
                logPlayer("standby")
                return
            }
            if (ui.modes.isEmpty()) {
                // Not every radio answers this in standby
                val found = readCapabilities(c)
                if (stale()) return
                ui = ui.copy(
                    volumeMax = found.volumeMax, modes = found.modes, fmRange = found.fmRange,
                    presetDelete = found.presetDelete, presetMove = found.presetMove,
                )
                RadioService.setModes(c.host, found.modes)
            }

            val mode = common[Nodes.MODE]?.trim()?.toIntOrNull()
            // A preset rebuild toggles NAV_STATE and would reset the open station directory.
            val loaded = !changingPreset && !browse.loading && mode != null && presetTracker.needsLoad(mode) &&
                !(browserVisible && presetTracker.needsReset(mode))
            val presets = when {
                loaded -> loadPresets(c, mode, start)
                mode == ui.modeKey -> ui.presets
                else -> {
                    // A front-panel source change can arrive while we are deferring a rebuild.
                    // Never offer the old slots, even if the user switches back before leaving Browse.
                    presetTracker.invalidate()
                    emptyList()
                }
            }
            if (stale()) return
            val fm = ui.modes.firstOrNull { it.key == mode }?.id.equals("FM", ignoreCase = true)
            val v = common + c.getAll(
                buildList {
                    add(Nodes.PLAY_CAPS)
                    // Zufall, Wiederholen und Position nur, wo die Quelle sie haben kann
                    if (!fm) addAll(listOf(Nodes.PLAY_SHUFFLE, Nodes.PLAY_REPEAT, Nodes.PLAY_POSITION, Nodes.INFO_DURATION, Nodes.INFO_ALBUM))
                    if (fm) add(Nodes.FREQUENCY)
                    if (presets.isNotEmpty()) add(Nodes.CURRENT_PRESET)
                },
            )
            val readAt = SystemClock.elapsedRealtime()
            fun int(node: String) = v[node]?.trim()?.toIntOrNull()
            fun long(node: String) = v[node]?.trim()?.toLongOrNull()
            val status = int(Nodes.PLAY_STATUS)
            val navCaps = long(Nodes.NAV_CAPS)
            val station = v[Nodes.INFO_NAME]?.trim().orEmpty()
            val dab = if (status == 2 && ui.copy(modeKey = mode).isDab) readDabService(c, "$mode\u0000$station") else null

            val modeId = ui.modes.firstOrNull { it.key == mode }?.id
            val artist = v[Nodes.INFO_ARTIST]?.trim().orEmpty()
            val text = v[Nodes.INFO_TEXT]?.trim().orEmpty()
            val song = radioSong(modeId, station, artist, text, v[Nodes.INFO_ALBUM]?.trim().orEmpty())
            val coverUrl = v[Nodes.INFO_GRAPHIC]?.trim()?.takeIf { it.startsWith("http") }
            val broadcast = when {
                !isBroadcast(modeId) -> Broadcast()
                status != 2 -> ui.broadcast
                else -> ui.broadcast.heard(
                    // FM station names may scroll
                    "$mode\u0000${if (fm) int(Nodes.FREQUENCY) else station}",
                    listOf(text, artist).filter { it.isNotEmpty() && !it.equals(station, true) }.distinct().joinToString(" · "),
                    song,
                    readAt,
                )
            }

            if (stale()) {
                // The tracker may already have accepted a list the UI will never see.
                if (client === c && loaded) presetTracker.invalidate()
                return
            }
            failedReads = 0
            ui = ui.copy(
                connected = true,
                reconnecting = false,
                error = null,
                power = true,
                modeKey = mode,
                presets = presets,
                presetsLoading = mode != null && presetTracker.needsLoad(mode),
                presetsUnread = presetTracker.unread,
                volume = int(Nodes.VOLUME) ?: ui.volume,
                muted = v[Nodes.MUTE]?.trim() == "1",
                station = station,
                dabService = dab,
                broadcast = broadcast,
                text = text,
                artist = artist,
                // 1 = Puffern, 2 = Spielt, 4 = Puffern nach Unterbrechung
                playing = status == 1 || status == 2 || status == 4,
                buffering = status == 1 || status == 4,
                coverUrl = coverUrl,
                coverDetail = if (isBroadcast(modeId)) {
                    LiveImages.shared.detail(LiveImages.source(c.host, mode, station, coverUrl), song, "$artist\u0000$text", readAt)
                } else null,
                navigable = navCaps?.let { it and 1L != 0L },
                presetsEditable = navCaps?.let { it and 4L != 0L },
                caps = long(Nodes.PLAY_CAPS)?.let { PlayCaps(it) },
                shuffle = v[Nodes.PLAY_SHUFFLE]?.trim()?.let { it == "1" },
                repeat = int(Nodes.PLAY_REPEAT),
                positionMs = long(Nodes.PLAY_POSITION),
                durationMs = long(Nodes.INFO_DURATION),
                positionReadAt = readAt,
                album = v[Nodes.INFO_ALBUM]?.trim().orEmpty(),
                frequency = int(Nodes.FREQUENCY)?.takeIf { it > 0 },
                currentPreset = int(Nodes.CURRENT_PRESET),
            )
            if (mode == previewMode) previewMode = null // switched at the radio
            if (loaded && presetTracker.confirmed) rememberFavorites(c.host, mode, presets)
            if (status == 2) learnLogo()
            logPlayer("source=$modeId station=${if (station.isEmpty()) "none" else "loaded"} status=$status")
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            if (stale()) return
            if (e is FsApiException && !(e is RadioHttpException && e.transient)) {
                failedReads = 0
                ui = ui.copy(reconnecting = false, error = e.describe(getApplication()))
                return
            }
            failedReads++
            // Busy radios miss a request now and then
            if (!ui.connected || failedReads >= 2) {
                ui = ui.copy(reconnecting = ui.connected, error = str(R.string.error_connection_lost))
            }
        }
    }

    /** The IDs stay the same while a station plays, so they are not part of every poll. */
    private suspend fun readDabService(c: FsApiClient, station: String): DabService? {
        if (station.endsWith('\u0000') || !BroadcasterLogos.enabled(getApplication())) return null
        if (dabTracker.needsRead(station)) {
            val service = try {
                // A node that always exists, so that missing IDs do not look like missing batch support
                dabService(c.getAll(DAB_NODES + Nodes.PLAY_STATUS))
            } catch (ignored: IOException) {
                null
            }
            if (client !== c) return null
            dabTracker.onRead(service)
            DebugLog.d("dab service: ${service?.bearer ?: "not reported"}, confirmed=${dabTracker.current != null}")
        }
        return dabTracker.current
    }

    /** [block] returns false if the radio did not accept the command. */
    private fun command(block: suspend (FsApiClient) -> Boolean) {
        val c = client ?: return
        val token = commands.begin()
        viewModelScope.launch {
            val failure = try {
                // The next read takes back what is already shown
                if (!block(c) && commands.isLatest(token)) notice = str(R.string.error_rejected)
                null
            } catch (e: IOException) {
                e
            }
            if (failure != null && commands.isLatest(token)) ui = ui.copy(error = describe(failure, R.string.error_command_failed))
            // After an error, the next regular read replaces the message
            if (commands.end(token) && failure == null) requestRefresh()
        }
    }

    // A single poller owns status refreshes. Rapid commands only schedule one follow-up.
    private fun requestRefresh() {
        refreshRequests.trySend(Unit)
    }

    fun togglePower() {
        val on = !ui.power
        ui = ui.copy(power = on)
        command {
            if (!on) endPhoneMusic()
            it.set(Nodes.POWER, if (on) "1" else "0")
        }
    }

    /**
     * The radio as it would look on the source being previewed: its remembered favorites, nothing playing. Null if there
     * is no preview.
     */
    val previewUi: RadioUi?
        get() {
            val mode = previewMode?.takeIf { key -> key != ui.modeKey && ui.modes.any { it.key == key } } ?: return null
            val favorites = remembered[mode]?.takeIf { it.isNotEmpty() } ?: return null
            return ui.copy(
                modeKey = mode, presets = favorites, presetsLoading = false, presetsUnread = false, currentPreset = null,
                station = "", playing = false, buffering = false,
            )
        }

    /**
     * A source was tapped. Switching stops the music, so first show the favorites the app remembers for it. The radio
     * switches right away if there are none.
     */
    fun chooseSource(mode: Mode) {
        if (changingPreset) return
        when {
            mode.key == ui.modeKey && previewMode != null -> closePreview()
            mode.key != ui.modeKey && !remembered[mode.key].isNullOrEmpty() -> previewMode = mode.key
            else -> selectMode(mode)
        }
    }

    fun closePreview() {
        previewMode = null
    }

    /** Switch to the source being previewed and play [preset], if the radio still has it. */
    fun playRemembered(preset: Preset) {
        val target = previewUi ?: return
        val mode = target.modeKey ?: return
        if (changingPreset || ui.reconnecting) return
        presetCommand(done = null, failed = str(R.string.error_rejected), busy = R.string.preset_switching) { c ->
            endPhoneMusic()
            if (!c.set(Nodes.MODE, mode.toString())) return@presetCommand false
            LocalPlayer.sourceChanged(c.host)
            if (client !== c) return@presetCommand true
            // A read that began before the switch must not bring the old source back
            commands.invalidate()
            showSource(mode)
            val slot = awaitRemembered(c, mode, preset) ?: throw FsApiException(R.string.error_favorites_changed)
            // The radio may still be starting its last station
            setPatiently(c, Nodes.SELECT_PRESET, slot.key.toString())
        }
    }

    /**
     * Read the favorites of [mode], the new source, until [preset] shows up or the list is complete without it. The
     * radio may first return those of the old source, which [presetTracker] sorts out.
     */
    private suspend fun awaitRemembered(c: FsApiClient, mode: Int, preset: Preset): Preset? {
        while (client === c && ui.power && presetTracker.needsLoad(mode)) {
            try {
                val list = presetTracker.onLoaded(mode, readPresets(c, mode))
                list?.find(preset)?.let { return it }
            } catch (ignored: MenuBusyException) {
                presetTracker.onBusy(mode)
            }
            delay(1000)
        }
        return null
    }

    fun selectMode(mode: Mode) {
        if (changingPreset) return
        previewMode = null
        if (mode.key == ui.modeKey) {
            // Already there, unless phone music is in the way. The favorites stay the same.
            if (localHere() || LocalPlayer.holds(current?.host)) command {
                freeForStation(it)
                true
            }
            return
        }
        showSource(mode.key)
        command {
            endPhoneMusic()
            it.set(Nodes.MODE, mode.key.toString()).also { ok -> if (ok) LocalPlayer.sourceChanged(it.host) }
        }
    }

    /** Show the new source before the radio reports what it plays there. */
    private fun showSource(mode: Int) {
        previewMode = null
        ui = ui.copy(
            modeKey = mode, presets = emptyList(), presetsLoading = true, station = "", text = "", artist = "", coverUrl = null, coverDetail = null, dabService = null,
            broadcast = Broadcast(),
            navigable = null, currentPreset = null, playing = false, buffering = false, positionMs = null,
            durationMs = null, album = "", frequency = null,
        )
    }

    fun setVolume(value: Int) {
        val v = value.coerceIn(0, ui.volumeMax)
        ui = ui.copy(volume = v)
        command { it.set(Nodes.VOLUME, v.toString()) }
    }

    /** Lauter/leiser in Schritten, z. B. mit den Lautstärketasten des Handys. */
    fun volumeStep(delta: Int) {
        if (!ui.connected || !ui.power || ui.reconnecting) return
        setVolume(ui.volume + delta)
        if (ui.muted && delta > 0) toggleMute()
    }

    fun toggleMute() {
        val m = !ui.muted
        ui = ui.copy(muted = m)
        command { it.set(Nodes.MUTE, if (m) "1" else "0") }
    }

    fun playStop() {
        if (localActive()) return LocalPlayer.toggle()
        val stop = ui.playing
        ui = ui.copy(playing = !stop, buffering = false)
        command { c ->
            // Releasing the radio already starts its last station
            if (stop || !LocalPlayer.release(c)) c.playOrStop(!stop) // explains a rejection itself
            true
        }
    }

    fun next() {
        if (changingPreset) return
        if (localActive()) return LocalPlayer.next()
        command { it.set(Nodes.PLAY_CONTROL, "3") }
    }

    fun previous() {
        if (changingPreset) return
        if (localActive()) return LocalPlayer.previous()
        command { it.set(Nodes.PLAY_CONTROL, "4") }
    }

    /** Läuft gerade Musik vom Handy auf diesem Radio? Dann steuern die Knöpfe die Warteschlange. */
    private fun localActive() = LocalPlayer.ui.playsOn(current?.host, ui.modeKey)

    private suspend fun endPhoneMusic() {
        if (localHere()) LocalPlayer.end()
    }

    /** End phone music so that the radio can play a station. Returns true if its menu was closed for that. */
    private suspend fun freeForStation(c: FsApiClient): Boolean {
        endPhoneMusic()
        return LocalPlayer.release(c)
    }

    /** Right after [freeForStation] the radio still starts its last station and refuses another one until then. */
    private suspend fun setPatiently(c: FsApiClient, node: String, value: String): Boolean {
        repeat(8) {
            if (c.set(node, value)) return true
            delay(1000)
        }
        return false
    }

    /** A source that stays silent by itself, for [LocalPlayer.release]. */
    private fun detourSource(): Int? {
        val others = ui.modes.filter { it.key != ui.modeKey }
        return (listOf("MP", "AUXIN", "OPTICAL").firstNotNullOfOrNull { id -> others.firstOrNull { it.id.equals(id, true) } } ?: others.lastOrNull())?.key
    }

    /**
     * Choose [item] from the open list. If phone music has to end for that, the radio's menu starts at the top again.
     * Go back to the same folder then, and make sure that the entry is still the same one.
     */
    private suspend fun selectItem(c: FsApiClient, item: NavItem): Boolean {
        val trail = browse.folderTrail
        if (freeForStation(c)) {
            c.set(Nodes.NAV_STATE, "0")
            c.set(Nodes.NAV_STATE, "1")
            awaitNav(c)
            var found = trail != null
            for (folder in trail.orEmpty()) {
                found = found && c.set(Nodes.NAV_NAVIGATE, folder.key.toString())
                if (found) awaitNav(c)
            }
            found = found && c.listFrom(Nodes.NAV_LIST, item.key - 1).items.any { it.key == item.key && it.text("name") == item.name }
            DebugLog.d("list reopened after phone music, entry found=$found")
            if (!found) {
                if (client === c) browse = BrowseUi(error = str(R.string.error_list_after_phone_music))
                throw FsApiException(R.string.error_list_after_phone_music)
            }
            return setPatiently(c, Nodes.NAV_SELECT_ITEM, item.key.toString())
        }
        return c.set(Nodes.NAV_SELECT_ITEM, item.key.toString())
    }

    private fun localHere() = LocalPlayer.ui.active && LocalPlayer.ui.radioHost == current?.host

    fun toggleShuffle() {
        val on = ui.shuffle != true
        ui = ui.copy(shuffle = on)
        command { it.set(Nodes.PLAY_SHUFFLE, if (on) "1" else "0") }
    }

    /** Aus → alle → einen Titel (wenn die Quelle das kann) → aus. */
    fun cycleRepeat() {
        val next = when (ui.repeat) {
            0 -> 1
            1 -> if (ui.caps?.repeatOne == true) 2 else 0
            else -> 0
        }
        ui = ui.copy(repeat = next)
        command { it.set(Nodes.PLAY_REPEAT, next.toString()) }
    }

    fun seekTo(ms: Long) {
        val pos = ms.coerceIn(0, ui.durationMs ?: ms)
        ui = ui.copy(positionMs = pos, positionReadAt = SystemClock.elapsedRealtime())
        val local = localActive()
        command { c -> c.set(Nodes.PLAY_POSITION, pos.toString()).also { if (it && local) LocalPlayer.seeked(pos) } }
    }

    /** UKW-Frequenz in kHz einstellen (auf das Raster des Radios gerundet). */
    fun setFrequency(khz: Int) {
        if (changingPreset) return
        val range = ui.fmRange ?: return
        val stepped = range.lower + ((khz - range.lower + range.step / 2) / range.step) * range.step
        val f = stepped.coerceIn(range.lower, range.upper)
        ui = ui.copy(frequency = f)
        command { it.set(Nodes.FREQUENCY, f.toString()) }
    }

    fun stepFrequency(delta: Int) {
        val range = ui.fmRange ?: return
        val f = ui.frequency ?: return
        setFrequency(f + delta * range.step)
    }

    /** Mehr zum laufenden Titel lesen (Album, Beschreibungen). */
    fun loadDetails() {
        val c = client ?: return
        viewModelScope.launch {
            try {
                val v = c.getAll(
                    listOf(Nodes.INFO_ALBUM, Nodes.INFO_DESCRIPTION, Nodes.INFO_ARTIST_DESCRIPTION, Nodes.INFO_ALBUM_DESCRIPTION, Nodes.INFO_PROVIDER),
                )
                val dab = if (ui.isDab) dabService(c.getAll(DAB_NODES + Nodes.PLAY_STATUS))?.bearer.orEmpty() else null
                if (client !== c) return@launch
                ui = ui.copy(
                    details = TrackDetails(
                        album = v[Nodes.INFO_ALBUM]?.trim().orEmpty(),
                        description = v[Nodes.INFO_DESCRIPTION]?.trim().orEmpty(),
                        artistDescription = v[Nodes.INFO_ARTIST_DESCRIPTION]?.trim().orEmpty(),
                        albumDescription = v[Nodes.INFO_ALBUM_DESCRIPTION]?.trim().orEmpty(),
                        provider = v[Nodes.INFO_PROVIDER]?.trim().orEmpty(),
                        dabId = dab,
                    ),
                )
            } catch (e: IOException) {
                if (client === c) notice = describe(e, R.string.error_command_failed)
            }
        }
    }

    fun clearDetails() {
        ui = ui.copy(details = null)
    }

    /** Das Radio spielt einen Hinweiston – praktisch, um es im Haus wiederzufinden. */
    fun locate() {
        val c = client ?: return
        viewModelScope.launch {
            val result = try {
                if (c.set(Nodes.ALERT_TONE, "1")) str(R.string.notice_locate) else str(R.string.error_locate_unsupported)
            } catch (e: IOException) {
                describe(e, R.string.error_command_failed)
            }
            if (client === c) notice = result
        }
    }

    fun selectPreset(preset: Preset) {
        if (changingPreset || preset.empty || preset !in ui.validPresets()) return
        command {
            val released = freeForStation(it)
            it.set(Nodes.NAV_STATE, "1")
            if (released) awaitNav(it)
            if (released) setPatiently(it, Nodes.SELECT_PRESET, preset.key.toString())
            else it.set(Nodes.SELECT_PRESET, preset.key.toString())
        }
    }

    fun loadEqualizer() {
        val c = client ?: return
        if (eq.loading) return
        eq = eq.copy(loading = true)
        viewModelScope.launch {
            try {
                val base = if (eq.loaded) eq else loadEqCapabilities(c)
                val version = eqCommands.version
                val state = readEqState(c, base)
                if (client === c && eqCommands.accepts(version)) eq = state
            } catch (e: IOException) {
                if (client === c) ui = ui.copy(error = describe(e, R.string.error_eq_load))
            } finally {
                if (client === c) eq = eq.copy(loading = false)
            }
        }
    }

    private suspend fun loadEqCapabilities(c: FsApiClient): EqualizerUi {
        val presets = c.list(Nodes.EQ_PRESETS).map { item ->
            EqPreset(item.key, item.fields["label"]?.trim().orEmpty().ifEmpty { str(R.string.eq_preset_default, item.key + 1) })
        }
        var bands = c.list(Nodes.EQ_BANDS).map { item ->
            EqBand(
                index = item.key,
                label = item.fields["label"]?.trim().orEmpty().ifEmpty { str(R.string.eq_band_default, item.key + 1) },
                min = item.fields["min"]?.trim()?.toIntOrNull() ?: -14,
                max = item.fields["max"]?.trim()?.toIntOrNull() ?: 14,
            )
        }.filter { it.max > it.min }
        if (bands.isEmpty()) {
            // manche Geräte nennen ihre Bänder nicht – Bass und Höhen haben sie trotzdem
            bands = listOf(str(R.string.eq_bass), str(R.string.eq_treble)).mapIndexedNotNull { i, label ->
                if (c.get(Nodes.eqCustom(i)) != null) EqBand(i, label, -14, 14) else null
            }
        }
        val customKey = presets.firstOrNull { CUSTOM_EQ.containsMatchIn(it.label) }?.key
        return EqualizerUi(loaded = true, presets = presets, customKey = customKey, bands = bands)
    }

    private suspend fun readEqState(c: FsApiClient, base: EqualizerUi): EqualizerUi = base.copy(
        presetKey = if (base.presets.isEmpty()) null else c.get(Nodes.EQ_PRESET)?.trim()?.toIntOrNull(),
        bands = base.bands.map { band ->
            band.copy(value = c.get(Nodes.eqCustom(band.index))?.trim()?.toIntOrNull() ?: band.value)
        },
        loudness = c.get(Nodes.EQ_LOUDNESS)?.trim()?.let { it == "1" },
    )

    private fun eqCommand(block: suspend (FsApiClient) -> Unit) {
        val c = client ?: return
        val token = eqCommands.begin()
        viewModelScope.launch {
            try {
                block(c)
            } catch (e: IOException) {
                if (eqCommands.isLatest(token)) ui = ui.copy(error = describe(e, R.string.error_command_failed))
            }
            // Only read back after the last of several quick changes, or a slider jumps back
            if (!eqCommands.end(token)) return@launch
            val version = eqCommands.version
            try {
                val state = readEqState(c, eq)
                if (client === c && eqCommands.accepts(version)) eq = state.copy(loading = eq.loading)
            } catch (ignored: IOException) {
                // The equalizer is read again when it is opened
            }
        }
    }

    fun selectEqPreset(preset: EqPreset) {
        eq = eq.copy(presetKey = preset.key)
        eqCommand { it.set(Nodes.EQ_PRESET, preset.key.toString()) }
    }

    fun setEqBand(index: Int, value: Int) {
        val band = eq.bands.firstOrNull { it.index == index } ?: return
        val v = value.coerceIn(band.min, band.max)
        eq = eq.copy(bands = eq.bands.map { if (it.index == index) it.copy(value = v) else it })
        eqCommand { it.set(Nodes.eqCustom(index), v.toString()) }
    }

    fun toggleLoudness() {
        val on = eq.loudness != true
        eq = eq.copy(loudness = on)
        eqCommand { it.set(Nodes.EQ_LOUDNESS, if (on) "1" else "0") }
    }

    // ---- Favoriten bearbeiten ----

    /** Aktuellen Sender auf diesem Speicherplatz ablegen. */
    fun storePreset(slot: Preset) {
        // The address of a phone track only works while it plays
        if (!usable(slot) || localActive()) return
        presetCommand(str(R.string.notice_station_stored, slot.key + 1)) {
            val name = it.get(Nodes.INFO_NAME).orEmpty()
            it.set(Nodes.ADD_PRESET, slot.key.toString()) && presetStored(it, slot, name, rebuild = true)
        }
    }

    /** A dialog may still show a slot whose content has changed on the radio since. */
    private fun usable(slot: Preset): Boolean {
        if (changingPreset) return false
        if (slot in ui.validPresets()) return true
        notice = str(R.string.error_favorites_changed)
        return false
    }

    /**
     * Neuere Radios melden, ob das Speichern geklappt hat (0 = gespeichert, 1 = nicht).
     * Some report success for a station they did not save, so also look at the slot. Others keep returning the old
     * list until it is rebuilt. [rebuild] allows that at the end, but it would close an open station list.
     */
    private suspend fun presetStored(c: FsApiClient, slot: Preset, name: String, rebuild: Boolean = false): Boolean {
        delay(300)
        if (c.get(Nodes.ADD_PRESET_STATUS)?.trim() == "1") return false
        var seen = false
        repeat(4) { attempt ->
            if (attempt > 0) delay(700)
            val list = try {
                if (rebuild && attempt == 3) c.set(Nodes.NAV_STATE, "0")
                c.set(Nodes.NAV_STATE, "1")
                if (rebuild && attempt == 3) awaitNav(c, maxMs = 5000)
                c.list(Nodes.PRESETS, strict = true)
            } catch (ignored: IOException) {
                return@repeat
            }
            seen = true
            val now = list.firstOrNull { it.key == slot.key } ?: return@repeat
            if (savedTo(slot, Preset(now.key, now.text("name"), now.text("type"), now.text("url")), name)) return true
        }
        DebugLog.d("favorite key=${slot.key} not confirmed, list readable=$seen")
        // Without a readable list the status is all there is
        if (seen) throw PresetUnconfirmedException(slot.key + 1)
        return true
    }

    /**
     * Name und Stream-Adresse eines Favoriten direkt ändern (wie „Bearbeiten“ in UNDOK).
     * Geht nur bei Radios, die Favoriten über LIST_SET ändern lassen.
     */
    fun editPreset(slot: Preset, name: String, url: String) {
        val n = name.trim()
        val u = url.trim()
        if (n.isEmpty() || !usable(slot)) return
        ui = ui.copy(presets = ui.presets.map { if (it.key == slot.key) it.copy(name = n, url = u) else it })
        val type = slot.type.ifEmpty {
            when {
                isInternetRadio(ui.mode?.id) -> "AirableRadio"
                ui.mode?.id?.contains("PODCAST", ignoreCase = true) == true -> "Podcasts"
                else -> ""
            }
        }
        presetCommand(str(R.string.notice_preset_edited, slot.key + 1), failed = str(R.string.error_preset_edit), rebuild = true) {
            it.set(Nodes.NAV_STATE, "1")
            it.listSet(
                Nodes.PRESETS,
                listOf("key" to slot.key.toString(), "name" to n, "type" to type, "url" to u),
            )
        }
    }

    fun deletePreset(slot: Preset) {
        if (!usable(slot)) return
        DebugLog.d("delete favorite key=${slot.key} name=${slot.name} mode=${ui.modeKey}")
        presetCommand(
            str(R.string.notice_favorite_deleted, slot.key + 1),
            failed = str(R.string.error_favorite_kept, slot.key + 1),
            rebuild = true,
        ) { c ->
            c.set(Nodes.NAV_STATE, "1")
            if (!c.has(Nodes.PRESET_DELETE)) {
                if (client === c) ui = ui.copy(presetDelete = false)
                throw FsApiException(R.string.error_delete_unsupported, slot.key + 1)
            }
            c.set(Nodes.PRESET_DELETE, slot.key.toString()) && awaitPresetCleared(c, slot.key)
        }
    }

    /**
     * Nach dem Löschen nachsehen, ob der Platz wirklich frei ist. Manche Radios liefern womöglich
     * die alte Liste, bis sie neu aufgebaut wird – deshalb jedes Mal neu aufbauen lassen.
     * false, wenn das Radio den Favoriten behält.
     */
    private suspend fun awaitPresetCleared(c: FsApiClient, key: Int): Boolean {
        var restart = true
        repeat(3) {
            delay(500)
            val list = try {
                if (restart) {
                    c.set(Nodes.NAV_STATE, "0")
                    c.set(Nodes.NAV_STATE, "1")
                }
                restart = true
                awaitNav(c, maxMs = 5000)
                c.list(Nodes.PRESETS, strict = true)
            } catch (ignored: MenuBusyException) {
                restart = false // it is still building the list
                null
            } catch (ignored: IOException) {
                null
            }
            DebugLog.d("presets after delete of $key: " + list?.joinToString { "${it.key}=${it.text("name")}" })
            if (list != null) {
                val entry = list.firstOrNull { it.key == key }
                if (entry == null || entry.text("name").isEmpty()) return true
            }
        }
        return false
    }

    /** Favorit um eine Position nach oben (-1) oder unten (+1) verschieben. */
    fun movePreset(slot: Preset, delta: Int) {
        if (changingPreset) return
        val list = ui.presets
        val i = list.indexOfFirst { it.key == slot.key }
        val j = i + delta
        val valid = ui.validPresets()
        if (i < 0 || j !in list.indices || slot !in valid || list[j] !in valid) return
        val other = list[j]
        ui = ui.copy(presets = list.swapped(i, j))
        presetCommand(null, rebuild = true) {
            it.set(Nodes.NAV_STATE, "1")
            it.set(Nodes.PRESET_SWAP_1, slot.key.toString()) &&
                it.set(Nodes.PRESET_SWAP_2, other.key.toString()) &&
                it.set(Nodes.PRESET_SWAP, "1")
        }
    }

    /**
     * Eintrag aus der Senderliste auf diesem Speicherplatz ablegen. Das Radio kann nur den laufenden
     * Sender speichern, deshalb wird der Eintrag zuerst abgespielt.
     */
    fun storeItemAsPreset(item: NavItem, slot: Preset) {
        if (!usable(slot)) return
        val mode = ui.modeKey ?: return
        presetCommand(
            str(R.string.notice_item_stored, item.name, slot.key + 1),
            failed = str(R.string.notice_item_store_failed, item.name),
            busy = R.string.preset_tuning,
        ) {
            val before = it.get(Nodes.INFO_NAME)?.trim().orEmpty()
            selectItem(it, item) &&
                awaitStation(it, item.name, before) &&
                it.get(Nodes.MODE)?.trim()?.toIntOrNull() == mode &&
                it.set(Nodes.ADD_PRESET, slot.key.toString()) &&
                presetStored(it, slot, item.name)
        }
    }

    /** Wait until the radio really plays the chosen station; false if it does not start. */
    private suspend fun awaitStation(c: FsApiClient, name: String, before: String, maxMs: Long = 20_000): Boolean {
        val start = SystemClock.elapsedRealtime()
        val station = StationStart(name, before)
        while (true) {
            val v = c.getAll(listOf(Nodes.INFO_NAME, Nodes.PLAY_STATUS))
            val elapsed = SystemClock.elapsedRealtime() - start
            if (station.ready(elapsed, v[Nodes.INFO_NAME]?.trim().orEmpty(), v[Nodes.PLAY_STATUS]?.trim()?.toIntOrNull())) return true
            if (elapsed >= maxMs) return false
            delay(400)
        }
    }

    private fun presetCommand(
        done: String?,
        failed: String = str(R.string.error_change_rejected),
        rebuild: Boolean = false,
        @StringRes busy: Int = R.string.preset_busy,
        block: suspend (FsApiClient) -> Boolean,
    ) {
        val c = client ?: return
        if (changingPreset) return
        presetBusyText = busy
        markPresetBusy(true)
        commands.invalidate()
        presetJob = viewModelScope.launch {
            var outdated = rebuild
            try {
                val ok = block(c)
                delay(400) // das Radio braucht einen Moment, bis die Liste neu ist
                if (client === c) notice = if (ok) done else failed
            } catch (e: IOException) {
                // Have the radio rebuild its list, once no station list is open, to show what it really saved
                if (e is PresetUnconfirmedException) outdated = true
                if (client === c) notice = describe(e, R.string.error_command_failed)
            } finally {
                if (client === c) {
                    markPresetBusy(false)
                    presetTracker.invalidate(outdated)
                    commands.invalidate()
                    requestRefresh()
                }
            }
        }
    }

    // ---- Sender-/Titelliste ----

    /** The list came into view. Keep it after a rotation, otherwise start at the top. */
    fun showBrowser() {
        if (browserMode == null || browserMode != ui.modeKey) openBrowser()
    }

    fun setBrowserVisible(visible: Boolean) {
        browserVisible = visible
        if (!visible) {
            previews.clear()
            browserMode = null
        }
    }

    private fun browseTask(more: Boolean = false, block: suspend (FsApiClient) -> Unit) {
        if (changingPreset || ui.reconnecting) return
        val c = client ?: return
        browseJob?.cancel()
        // A cancelled task still ends its last request and must not touch the list of its successor
        val number = ++browseNumber
        browseJob = viewModelScope.launch {
            browsePreview = null
            browse = browse.copy(loading = true, loadingMore = more, error = null)
            try {
                block(c)
            } catch (e: IOException) {
                if (number == browseNumber) browse = browse.copy(error = describe(e, R.string.error_list_load))
            } finally {
                if (number == browseNumber) {
                    browsePreview = null
                    browse = browse.copy(loading = false, loadingMore = false)
                }
            }
        }
    }

    /** Wartet, bis das Radio die Liste fertig aufgebaut hat. */
    private suspend fun awaitNav(c: FsApiClient, maxMs: Long = 10_000, initialStatus: String? = null) {
        var first = initialStatus
        var last: String? = null
        val start = SystemClock.elapsedRealtime()
        val ready = waitForMenu(maxMs, SystemClock::elapsedRealtime) {
            (first?.also { first = null } ?: c.get(Nodes.NAV_STATUS)).also { last = it }
        }
        if (!ready) {
            DebugLog.d("nav.status=${last?.trim()} not ready after ${SystemClock.elapsedRealtime() - start}ms")
            throw if (menuFailed(last)) FsApiException(R.string.error_nav_failed) else MenuBusyException()
        }
    }

    /** Continue a list that was too long to load at once. */
    fun loadMore() = browseTask(more = true) { c ->
        val start = browse.next ?: return@browseTask
        val page = try {
            c.listFrom(Nodes.NAV_LIST, start, known = browse.items.mapTo(mutableSetOf()) { it.key })
        } catch (e: IOException) {
            // Keep the entries already shown
            if (client === c) notice = describe(e, R.string.error_list_load)
            return@browseTask
        }
        if (client !== c) return@browseTask
        if (page.items.isEmpty() && page.next != null) notice = str(R.string.error_list_load)
        browse = browse.withPage(page, append = true, total = browse.reportedTotal)
        DebugLog.d("nav more start=$start ${browse.pageSummary()}")
    }

    private fun previewFolder(trail: List<NavItem>?) {
        browsePreview = trail?.let(previews::get)
        if (browsePreview != null) DebugLog.d("nav preview depth=${trail?.size}")
    }

    /** Liste neu lesen, dazu die Beschreibung des Ordners (lange Texte kommen in Stücken). */
    private suspend fun showNavList(c: FsApiClient, path: List<String>, trail: List<NavItem>? = null) {
        val previous = browse
        val result = readDirectory(previous, path, report = DebugLog::d) {
            readNavList(c, previous)
        }
        if (client !== c) return
        // After a jump back the trail no longer describes how this page was reached
        browse = result?.copy(folderTrail = trail.takeIf { result.path == path }) ?: previous.copy(error = str(R.string.error_nav_unchanged))
        if (browserVisible && result != null) previews.remember(browse)
    }

    private suspend fun readNavList(c: FsApiClient, previous: BrowseUi): BrowseUi {
        val details = listOf(Nodes.NAV_DESCRIPTION, Nodes.NAV_RELEASE_DATE, Nodes.NAV_DEPTH, Nodes.NAV_NUM_ITEMS)
        // A warm visit can check readiness and refresh the counts in one round trip. Discard
        // metadata from a busy menu. Keep status-only polling on older receivers.
        val probe = if (browsePreview != null && c.multipleSupported) c.getAll(listOf(Nodes.NAV_STATUS) + details) else null
        val status = probe?.get(Nodes.NAV_STATUS)?.trim()
        if (!menuReady(status)) awaitNav(c, initialStatus = status)
        val list = c.listFrom(Nodes.NAV_LIST)
        val info = probe?.takeIf { menuReady(status) } ?: c.getAll(details)
        var description = info[Nodes.NAV_DESCRIPTION].orEmpty()
        var chunks = 0
        while (description.endsWith(MORE_MARKER) && chunks++ < 10) {
            description = description.removeSuffix(MORE_MARKER) + c.get(Nodes.NAV_DESCRIPTION).orEmpty()
        }
        return previous.withPage(list, append = false, total = info[Nodes.NAV_NUM_ITEMS]?.trim()?.toIntOrNull()).copy(
            radioDepth = info[Nodes.NAV_DEPTH]?.trim()?.toIntOrNull()?.takeIf { it >= 0 },
            description = description.removeSuffix(MORE_MARKER).trim(),
            releaseDate = info[Nodes.NAV_RELEASE_DATE]?.trim()?.toLongOrNull()?.takeIf { it > 0 },
        )
    }

    /** Liste der aktuellen Quelle von oben öffnen. */
    fun openBrowser() = browseTask { c ->
        previews.clear()
        browserMode = ui.modeKey
        browse = BrowseUi(loading = true)
        c.set(Nodes.NAV_STATE, "0") // setzt die Position auf die oberste Ebene zurück
        c.set(Nodes.NAV_STATE, "1")
        showNavList(c, emptyList(), if (isInternetRadio(ui.mode?.id)) emptyList() else null)
    }

    fun openItem(item: NavItem) {
        when {
            item.folder -> browseTask { c ->
                val trail = browse.folderTrail?.plus(item)
                previewFolder(trail)
                if (!c.set(Nodes.NAV_NAVIGATE, item.key.toString())) {
                    browse = browse.copy(error = str(R.string.error_cannot_open, item.name))
                    return@browseTask
                }
                showNavList(c, browse.path + item.name, trail)
            }

            item.form -> browseTask { c -> openForm(c, item) }

            item.message -> Unit

            item.playable -> if (!changingPreset) command { c ->
                val ok = selectItem(c, item)
                if (client === c) notice = str(if (ok) R.string.notice_playing else R.string.error_cannot_open, item.name)
                true // already explained
            }

            // Typ, den die App nicht kennt: erst wie einen Ordner öffnen, sonst abspielen
            else -> browseTask { c ->
                when {
                    c.set(Nodes.NAV_NAVIGATE, item.key.toString()) -> showNavList(c, browse.path + item.name)
                    c.set(Nodes.NAV_SELECT_ITEM, item.key.toString()) -> notice = str(R.string.notice_playing, item.name)
                    else -> notice = str(R.string.error_cannot_open, item.name)
                }
            }
        }
    }

    fun search(item: NavItem, term: String) = browseTask { c ->
        c.set(Nodes.NAV_SEARCH_TERM, term)
        if (!c.set(Nodes.NAV_NAVIGATE, item.key.toString())) {
            browse = browse.copy(error = str(R.string.error_search_unsupported))
            return@browseTask
        }
        showNavList(c, browse.path + str(R.string.search_path, term))
    }

    /** Eine Ebene zurück; false, wenn schon oben (dann schließt die Liste). */
    fun browseUp(): Boolean {
        if (browse.path.isEmpty() || ui.reconnecting || browse.error != null) return false
        if (browsePreview != null) return true
        browseTask { c ->
            val trail = browse.folderTrail?.dropLast(1)
            previewFolder(trail)
            if (!c.set(Nodes.NAV_NAVIGATE, "-1")) throw FsApiException(R.string.error_list_load)
            showNavList(c, browse.path.dropLast(1), trail)
        }
        return true
    }

    /**
     * DAB-Sendersuchlauf starten, dabei die gefundenen Sender zählen; danach wie UNDOK
     * Sender entfernen, die nicht mehr empfangen werden, und die Liste neu laden.
     */
    fun dabScan() = browseTask { c ->
        if (!c.set(Nodes.NAV_DAB_SCAN, "1")) {
            browse = browse.copy(error = str(R.string.error_scan_unsupported))
            return@browseTask
        }
        browse = BrowseUi(loading = true, scanning = true)
        var found: Int? = null
        try {
            delay(2000)
            val end = System.currentTimeMillis() + 180_000
            while (System.currentTimeMillis() < end) {
                val v = c.getAll(listOf(Nodes.NAV_DAB_SCAN, Nodes.NAV_STATUS, Nodes.NAV_DAB_SCAN_UPDATE))
                v[Nodes.NAV_DAB_SCAN_UPDATE]?.trim()?.toIntOrNull()?.let {
                    found = it
                    browse = browse.copy(scanFound = it)
                }
                val scanning = v[Nodes.NAV_DAB_SCAN]?.trim() == "1"
                val ready = v[Nodes.NAV_STATUS]?.trim() != "0"
                if (!scanning && ready) break
                delay(1500)
            }
            runCatching { c.set(Nodes.NAV_DAB_PRUNE, "1") }
        } finally {
            browse = browse.copy(scanning = false, scanFound = null)
        }
        c.set(Nodes.NAV_STATE, "0")
        c.set(Nodes.NAV_STATE, "1")
        showNavList(c, emptyList())
        found?.let { notice = plural(R.plurals.notice_dab_found, it) }
    }

    // ---- Formulare und Kontextmenü ----

    /** Formular öffnen: Felder und Auswahlmöglichkeiten lesen (Optionen kommen der Reihe nach je Feld). */
    private suspend fun openForm(c: FsApiClient, item: NavItem) {
        if (!c.set(Nodes.NAV_NAVIGATE, item.key.toString())) {
            browse = browse.copy(error = str(R.string.error_cannot_open, item.name))
            return
        }
        awaitNav(c)
        val raw = c.list(Nodes.NAV_FORM_ITEM)
        if (raw.isEmpty()) {
            // doch kein Formular, sondern eine gewöhnliche Liste
            showNavList(c, browse.path + item.name)
            return
        }
        val options = c.list(Nodes.NAV_FORM_OPTION).map { Choice(it.key, it.text("name")) }
        var next = 0
        val fields = raw.map { f ->
            val count = f.fields["optionscount"]?.trim()?.toIntOrNull() ?: 0
            val own = options.drop(next).take(count)
            next += count
            FormField(
                key = f.key,
                type = f.fields["formitemtype"]?.trim()?.toIntOrNull() ?: 0,
                id = f.text("id"),
                label = f.text("label"),
                description = f.text("description"),
                options = own,
            )
        }
        browse = BrowseUi(loading = true, path = browse.path + item.name, form = NavForm(item.name, fields))
    }

    /**
     * Formular abschicken: Werte als „id=wert&…“, wenn möglich verschlüsselt mit dem Schlüssel
     * des Radios (wie das WLAN-Passwort bei der Einrichtung), dann den Knopf [button] auslösen.
     * Passwords only go out unencrypted if [plainAllowed], after the user has agreed.
     */
    fun submitForm(button: FormField, values: Map<String, String>, plainAllowed: Boolean = false) = browseTask { c ->
        val form = browse.form ?: return@browseTask
        val data = form.fields.filter { it.text || it.choice }.joinToString("&") { f ->
            "${f.id}=${formEscape(values[f.id].orEmpty())}"
        }
        val result = sendForm(
            data,
            hasPassword = form.fields.any { it.password && !values[it.id].isNullOrEmpty() },
            plainAllowed = plainAllowed,
            publicKey = { c.get(Nodes.RSA_PUBLIC_KEY)?.trim().orEmpty() },
            sendEncrypted = { c.set(Nodes.NAV_ENC_FORM_DATA, it) },
            sendPlain = { c.set(Nodes.NAV_FORM_DATA, it) },
        )
        if (result == FormResult.NEEDS_CONSENT) {
            browse = browse.copy(plainFormButton = button)
            return@browseTask
        }
        if (result != FormResult.SENT || !c.set(Nodes.NAV_NAVIGATE, button.key.toString())) {
            browse = browse.copy(error = str(R.string.error_form_rejected))
            return@browseTask
        }
        browse = browse.copy(form = null, plainFormButton = null)
        showNavList(c, browse.path.dropLast(1))
    }

    /** The user does not want to send the form unencrypted. It stays open. */
    fun keepFormPrivate() {
        browse = browse.copy(plainFormButton = null)
    }

    fun closeForm() {
        if (browse.form == null) return
        browse = browse.copy(form = null, plainFormButton = null)
        browseUp()
    }

    private fun formEscape(v: String) = v.replace("+", "%2B").replace(";", "%3B").replace("/", "%2F")
        .replace("?", "%3F").replace(":", "%3A").replace("@", "%40").replace("=", "%3D").replace("&", "%26")

    /** Kontextmenü eines Eintrags öffnen (eigene Liste, die das Radio dafür aufbaut). */
    fun openContextMenu(item: NavItem) {
        val c = client ?: return
        val number = ++contextNumber
        browse = browse.copy(contextMenu = ContextMenuUi(title = item.name))
        viewModelScope.launch {
            try {
                if (c.set(Nodes.NAV_CONTEXT, item.key.toString())) showContextList(c, item.name, number)
                else showContextMenu(number, ContextMenuUi(item.name, loading = false, error = str(R.string.error_context_unsupported)))
            } catch (e: IOException) {
                showContextMenu(number, ContextMenuUi(item.name, loading = false, error = describe(e, R.string.error_list_load)))
            }
        }
    }

    fun chooseContextItem(item: NavItem) {
        val c = client ?: return
        val menu = browse.contextMenu ?: return
        val number = ++contextNumber
        browse = browse.copy(contextMenu = menu.copy(loading = true))
        viewModelScope.launch {
            try {
                if (!c.set(Nodes.NAV_CONTEXT_NAVIGATE, item.key.toString())) {
                    showContextMenu(number, menu.copy(loading = false, error = str(R.string.error_change_rejected)))
                    return@launch
                }
                if (item.folder) {
                    showContextList(c, item.name, number)
                } else if (client === c) {
                    // Aktion ausgeführt: Menü zu, Liste und Favoriten können sich geändert haben
                    showContextMenu(number, null)
                    notice = str(R.string.notice_context_done, item.name)
                    presetTracker.invalidate()
                    browseTask { showNavList(it, browse.path) }
                }
            } catch (e: IOException) {
                showContextMenu(number, menu.copy(loading = false, error = describe(e, R.string.error_list_load)))
            }
        }
    }

    fun closeContextMenu() {
        contextNumber++
        browse = browse.copy(contextMenu = null)
    }

    /** Ignored if the menu was closed or replaced in the meantime. */
    private fun showContextMenu(number: Int, menu: ContextMenuUi?) {
        if (number == contextNumber) browse = browse.copy(contextMenu = menu)
    }

    private suspend fun showContextList(c: FsApiClient, title: String, number: Int) {
        val end = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < end) {
            val status = c.get(Nodes.NAV_CONTEXT_STATUS)?.trim() ?: break
            if (status != "0") break // 0 = wartet
            delay(300)
        }
        val items = c.list(Nodes.NAV_CONTEXT_LIST).mapNotNull { it.toNavItem() }
        showContextMenu(number, ContextMenuUi(title, loading = false, items = items))
    }

    // ---- Einstellungen ----

    fun loadSettings() {
        val c = client ?: return
        if (settings.loading) return
        settings = settings.copy(loading = true)
        viewModelScope.launch {
            try {
                val version = settingCommands.version
                val s = readSettings(c)
                if (client === c && settingCommands.accepts(version)) settings = s
            } catch (e: IOException) {
                if (client === c) notice = describe(e, R.string.error_settings_load)
            } finally {
                if (client === c) settings = settings.copy(loading = false)
            }
        }
    }

    /** Nur die Restzeit des Sleep-Timers neu lesen. */
    fun refreshSleep() {
        val c = client ?: return
        val version = settingCommands.version
        viewModelScope.launch {
            try {
                val sec = c.get(Nodes.SLEEP)?.trim()?.toIntOrNull()
                if (client === c && sec != null && settingCommands.accepts(version)) settings = settings.copy(sleepSeconds = sec)
            } catch (ignored: IOException) {
                // beim nächsten Mal erneut
            }
        }
    }

    private suspend fun readSettings(c: FsApiClient): SettingsUi {
        val wlan = c.get(Nodes.WLAN_ENABLED)?.trim() != "0"
        val languages = c.list(Nodes.VALID_LANGS).mapNotNull { item ->
            val label = item.fields["langlabel"] ?: item.fields.values.firstOrNull()
            label?.trim()?.takeIf { it.isNotEmpty() }?.let { Choice(item.key, Values.languageName(it)) }
        }
        val sourceItems = c.list(Nodes.CLOCK_SOURCES)
        val sourceIds = sourceItems.associate { item ->
            item.key to (item.fields["source"] ?: item.fields.values.firstOrNull()).orEmpty().trim()
        }
        val zones = c.list(Nodes.UTC_SETTINGS).mapNotNull { item ->
            val offset = item.fields["time"]?.trim()?.toIntOrNull() ?: return@mapNotNull null
            TimeZoneChoice(item.key, offset, item.text("region"))
        }
        val v = c.getAll(
            listOf(
                Nodes.MODEL_NAME, Nodes.VERSION, Nodes.IP_ADDRESS, if (wlan) Nodes.WLAN_MAC else Nodes.WIRED_MAC,
                Nodes.WLAN_SSID, Nodes.WLAN_RSSI, Nodes.LANG, Nodes.SLEEP, Nodes.CLOCK_MODE, Nodes.CLOCK_SOURCE,
                Nodes.CLOCK_TIME_ZONE, Nodes.CLOCK_UTC_OFFSET, Nodes.CLOCK_DST, Nodes.CLOCK_LOCAL_DATE,
                Nodes.IP_DHCP, Nodes.IP_SUBNET, Nodes.IP_GATEWAY, Nodes.IP_DNS1, Nodes.IP_DNS2,
                Nodes.EXT_DELAY, Nodes.EXT_DELAY_MAX, Nodes.STREAM_QUALITY,
            ),
        )
        fun text(node: String) = v[node]?.trim()?.ifEmpty { null }
        fun int(node: String) = v[node]?.trim()?.toIntOrNull()
        return SettingsUi(
            loaded = true,
            model = text(Nodes.MODEL_NAME),
            version = text(Nodes.VERSION),
            ip = Values.ipAddress(v[Nodes.IP_ADDRESS]),
            mac = text(if (wlan) Nodes.WLAN_MAC else Nodes.WIRED_MAC),
            network = if (wlan) text(Nodes.WLAN_SSID)?.let { str(R.string.network_wifi, it) } else str(R.string.network_lan),
            signal = if (wlan) int(Nodes.WLAN_RSSI)?.coerceIn(0, 100) else null,
            languages = languages,
            languageKey = int(Nodes.LANG),
            sleepSeconds = int(Nodes.SLEEP),
            clock24 = text(Nodes.CLOCK_MODE)?.let { it == "1" },
            clockSources = sourceIds.filterValues { it.isNotEmpty() }
                .map { (key, id) -> Choice(key, Values.clockSourceRes(id)?.let { str(it) } ?: id) },
            clockSourceKey = int(Nodes.CLOCK_SOURCE),
            clockSourceIds = sourceIds,
            timeZones = zones,
            timeZone = v[Nodes.CLOCK_TIME_ZONE]?.trim(),
            utcOffset = int(Nodes.CLOCK_UTC_OFFSET),
            dst = text(Nodes.CLOCK_DST)?.let { it == "1" },
            manualClock = v.containsKey(Nodes.CLOCK_LOCAL_DATE),
            wired = !wlan,
            dhcp = text(Nodes.IP_DHCP)?.let { it == "1" },
            subnet = Values.ipAddress(v[Nodes.IP_SUBNET]),
            gateway = Values.ipAddress(v[Nodes.IP_GATEWAY]),
            dns1 = Values.ipAddress(v[Nodes.IP_DNS1]),
            dns2 = Values.ipAddress(v[Nodes.IP_DNS2]),
            extDelay = int(Nodes.EXT_DELAY),
            extDelayMax = int(Nodes.EXT_DELAY_MAX)?.takeIf { it > 0 },
            streamQuality = int(Nodes.STREAM_QUALITY),
        )
    }

    private fun settingCommand(done: String?, block: suspend (FsApiClient) -> Boolean) {
        val c = client ?: return
        val token = settingCommands.begin()
        viewModelScope.launch {
            val result = try {
                if (block(c)) done else str(R.string.error_setting_rejected)
            } catch (e: IOException) {
                describe(e, R.string.error_command_failed)
            }
            if (client === c && result != null) notice = result
            if (!settingCommands.end(token)) return@launch
            val version = settingCommands.version
            try {
                val s = readSettings(c)
                if (client === c && settingCommands.accepts(version)) settings = s.copy(loading = settings.loading)
            } catch (e: IOException) {
                if (client === c && settingCommands.accepts(version)) notice = describe(e, R.string.error_settings_load)
            }
        }
    }

    fun rename(name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        val c = client ?: return
        val dev = current ?: return
        viewModelScope.launch {
            try {
                if (!c.set(Nodes.FRIENDLY_NAME, n)) {
                    if (client === c) notice = str(R.string.error_name_rejected)
                    return@launch
                }
                prefs.edit()
                    .putString("name_${dev.host}", n)
                    .apply { if (client === c) putString("last_name", n) }
                    .apply()
                devices = devices.map { if (it.host == dev.host) it.copy(name = n) else it }
                if (client !== c) return@launch
                ui = ui.copy(name = n)
                current = dev.copy(name = n)
                notice = str(R.string.notice_renamed, n)
            } catch (e: IOException) {
                if (client === c) notice = describe(e, R.string.error_rename_failed)
            }
        }
    }

    fun setLanguage(choice: Choice) {
        settings = settings.copy(languageKey = choice.key)
        settingCommand(str(R.string.notice_language, choice.label)) { it.set(Nodes.LANG, choice.key.toString()) }
    }

    fun setSleep(minutes: Int) {
        settings = settings.copy(sleepSeconds = minutes * 60)
        settingCommand(if (minutes == 0) str(R.string.notice_sleep_off) else plural(R.plurals.notice_sleep_on, minutes)) {
            it.set(Nodes.SLEEP, (minutes * 60).toString())
        }
    }

    fun setClock24(on: Boolean) {
        settings = settings.copy(clock24 = on)
        settingCommand(null) { it.set(Nodes.CLOCK_MODE, if (on) "1" else "0") }
    }

    fun setClockSource(choice: Choice) {
        settings = settings.copy(clockSourceKey = choice.key)
        settingCommand(null) { it.set(Nodes.CLOCK_SOURCE, choice.key.toString()) }
    }

    /** Zeitzone aus der Liste des Radios: Abstand zu UTC und Name der Region setzen. */
    fun setTimeZone(zone: TimeZoneChoice) {
        settings = settings.copy(timeZone = zone.region, utcOffset = zone.offset)
        settingCommand(null) {
            val ok = it.set(Nodes.CLOCK_UTC_OFFSET, zone.offset.toString())
            if (zone.region.isNotEmpty()) it.set(Nodes.CLOCK_TIME_ZONE, zone.region)
            ok
        }
    }

    fun setDst(on: Boolean) {
        settings = settings.copy(dst = on)
        settingCommand(null) { it.set(Nodes.CLOCK_DST, if (on) "1" else "0") }
    }

    /** Datum und Uhrzeit des Handys aufs Radio übertragen (nur bei Zeitquelle „von Hand“ sinnvoll). */
    fun setClockFromPhone() {
        val now = java.util.Calendar.getInstance()
        val date = Values.clockDate(now.get(java.util.Calendar.YEAR), now.get(java.util.Calendar.MONTH) + 1, now.get(java.util.Calendar.DAY_OF_MONTH))
        val time = Values.clockTime(now.get(java.util.Calendar.HOUR_OF_DAY), now.get(java.util.Calendar.MINUTE), now.get(java.util.Calendar.SECOND))
        settingCommand(str(R.string.notice_clock_set)) {
            it.set(Nodes.CLOCK_LOCAL_DATE, date) && it.set(Nodes.CLOCK_LOCAL_TIME, time)
        }
    }

    fun setExtDelay(ms: Int) {
        val v = ms.coerceIn(0, settings.extDelayMax ?: ms.coerceAtLeast(0))
        settings = settings.copy(extDelay = v)
        settingCommand(null) { it.set(Nodes.EXT_DELAY, v.toString()) }
    }

    fun setStreamQuality(level: Int) {
        settings = settings.copy(streamQuality = level)
        settingCommand(null) { it.set(Nodes.STREAM_QUALITY, level.toString()) }
    }

    // ---- Bluetooth ----

    fun loadBluetooth() {
        val c = client ?: return
        bluetooth = bluetooth.copy(loading = true)
        viewModelScope.launch {
            try {
                val discoverable = c.get(Nodes.BT_DISCOVERABLE)?.trim()?.let { it == "1" }
                val devices = c.list(Nodes.BT_DEVICES).map { item ->
                    BluetoothDevice(item.key, item.text("devicename"), item.fields["devicestate"]?.trim()?.toIntOrNull() ?: 0)
                }.filter { it.name.isNotBlank() }
                if (client === c) bluetooth = BluetoothUi(discoverable = discoverable, devices = devices)
            } catch (e: IOException) {
                if (client !== c) return@launch
                notice = describe(e, R.string.error_list_load)
                bluetooth = bluetooth.copy(loading = false)
            }
        }
    }

    /** Das Radio für ein neues Gerät sichtbar machen (wie „Neues Gerät koppeln“ in UNDOK). */
    fun pairBluetooth() {
        val c = client ?: return
        bluetooth = bluetooth.copy(discoverable = true)
        viewModelScope.launch {
            val result = try {
                if (c.set(Nodes.BT_DISCOVERABLE, "1")) str(R.string.notice_bt_discoverable) else str(R.string.error_bt_pair)
            } catch (e: IOException) {
                describe(e, R.string.error_command_failed)
            }
            if (client !== c) return@launch
            notice = result
            loadBluetooth()
        }
    }

    /** Setzt das Radio auf Werkseinstellungen zurück; danach ist es nicht mehr im WLAN. */
    fun factoryReset() {
        val c = client ?: return
        viewModelScope.launch {
            try {
                val ok = c.set(Nodes.FACTORY_RESET, "1")
                if (ok) rememberedFavorites.forget(c.host)
                if (client !== c) return@launch
                if (ok) {
                    disconnect()
                } else {
                    notice = str(R.string.error_reset_unsupported)
                }
            } catch (e: IOException) {
                // nach dem Zurücksetzen antwortet das Radio oft nicht mehr – das ist gewollt
                rememberedFavorites.forget(c.host)
                if (client === c) disconnect()
            }
        }
    }
}
