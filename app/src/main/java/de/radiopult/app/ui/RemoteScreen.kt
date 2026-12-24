package de.radiopult.app.ui

import androidx.activity.compose.BackHandler
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOn
import androidx.compose.material.icons.filled.RepeatOneOn
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.ShuffleOn
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.radiopult.app.Artwork
import de.radiopult.app.FmRange
import de.radiopult.app.Mode
import de.radiopult.app.Preset
import de.radiopult.app.R
import de.radiopult.app.RadioUi
import de.radiopult.app.RadioViewModel
import de.radiopult.app.TrackDetails
import de.radiopult.app.currentSong
import de.radiopult.app.fsapi.Values
import de.radiopult.app.isBroadcast
import de.radiopult.app.line
import de.radiopult.app.localmusic.LocalPlayer
import de.radiopult.app.logoFor
import de.radiopult.app.prominentColor
import de.radiopult.app.tinted
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Unterseiten der Fernbedienung. */
private enum class Page { REMOTE, SETTINGS, LANGUAGE, SLEEP, CLOCK, FAVORITES, BROWSE, MULTIROOM, BLUETOOTH, LOCAL_MUSIC }

@Composable
fun RemoteScreen(vm: RadioViewModel) {
    var page by rememberSaveable { mutableStateOf(Page.REMOTE) }
    var showEq by remember { mutableStateOf(false) }
    // Bluetooth erreicht man von der Fernbedienung und aus den Einstellungen
    var bluetoothFrom by rememberSaveable { mutableStateOf(Page.REMOTE) }
    val openEq = {
        showEq = true
        vm.loadEqualizer()
    }
    // nach dem Trennen oder im Standby zurück zur Fernbedienung
    val s = vm.ui
    val available = s.connected && s.power
    LoadStationNames(vm.previewUi ?: s, vm.appearance)
    // Einstellungen (auch Multiroom) und Musik vom Handy gehen auch im Standby
    LaunchedEffect(available) {
        if (!available && page !in listOf(Page.SETTINGS, Page.MULTIROOM, Page.LOCAL_MUSIC)) page = Page.REMOTE
    }

    when (page) {
        Page.REMOTE -> RemoteMain(
            vm,
            onEqualizer = openEq,
            onSettings = { page = Page.SETTINGS },
            onFavorites = { page = Page.FAVORITES },
            onBrowse = { page = Page.BROWSE },
            onBluetooth = {
                bluetoothFrom = Page.REMOTE
                page = Page.BLUETOOTH
            },
            onLocalMusic = { page = Page.LOCAL_MUSIC },
        )
        Page.SETTINGS -> SettingsScreen(
            vm,
            onBack = { page = Page.REMOTE },
            onLanguage = { page = Page.LANGUAGE },
            onSleep = { page = Page.SLEEP },
            onEqualizer = openEq,
            onClock = { page = Page.CLOCK },
            onMultiroom = { page = Page.MULTIROOM },
            onBluetooth = {
                bluetoothFrom = Page.SETTINGS
                page = Page.BLUETOOTH
            },
        )
        Page.LANGUAGE -> LanguageScreen(vm, onBack = { page = Page.SETTINGS })
        Page.SLEEP -> SleepScreen(vm, onBack = { page = Page.SETTINGS })
        Page.CLOCK -> ClockScreen(vm, onBack = { page = Page.SETTINGS })
        Page.FAVORITES -> FavoritesScreen(vm, onBack = { page = Page.REMOTE })
        Page.BROWSE -> BrowseScreen(vm, onBack = { page = Page.REMOTE })
        Page.MULTIROOM -> MultiroomScreen(vm, onBack = { page = Page.SETTINGS })
        Page.BLUETOOTH -> BluetoothScreen(vm, onBack = { page = bluetoothFrom })
        Page.LOCAL_MUSIC -> LocalMusicScreen(vm, onBack = { page = Page.REMOTE })
    }

    if (showEq) {
        EqualizerSheet(
            eq = vm.eq,
            onDismiss = { showEq = false },
            onRetry = vm::loadEqualizer,
            onPreset = vm::selectEqPreset,
            onBand = vm::setEqBand,
            onLoudness = vm::toggleLoudness,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RemoteMain(
    vm: RadioViewModel,
    onEqualizer: () -> Unit,
    onSettings: () -> Unit,
    onFavorites: () -> Unit,
    onBrowse: () -> Unit,
    onBluetooth: () -> Unit,
    onLocalMusic: () -> Unit,
) {
    val s = vm.ui
    val preview = vm.previewUi
    BackHandler(enabled = preview != null, onBack = vm::closePreview)
    val snackbar = remember { SnackbarHostState() }
    val notice = vm.notice
    LaunchedEffect(notice) {
        if (notice != null) {
            vm.consumeNotice()
            snackbar.showSnackbar(notice)
        }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        s.name.ifEmpty { vm.current?.name.orEmpty() },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = vm::disconnect) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back_to_devices))
                    }
                },
                actions = {
                    if (s.connected && s.power) {
                        IconButton(onClick = onEqualizer) {
                            Icon(Icons.Filled.Tune, contentDescription = stringResource(R.string.equalizer))
                        }
                    }
                    if (s.connected) {
                        IconButton(onClick = onSettings) {
                            Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.settings))
                        }
                    }
                    if (s.connected && s.power) {
                        FilledTonalIconButton(onClick = vm::togglePower, enabled = !s.reconnecting) {
                            Icon(Icons.Filled.PowerSettingsNew, contentDescription = stringResource(R.string.power_off))
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                },
            )
        },
    ) { pad ->
        when {
            !s.connected -> {
                val error = s.error
                if (error == null) {
                    Box(
                        Modifier.fillMaxSize().padding(pad),
                        contentAlignment = Alignment.Center,
                    ) { CircularProgressIndicator() }
                } else {
                    Column(
                        Modifier.fillMaxSize().padding(pad).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    ) {
                        ErrorBanner(error)
                        TextButton(onClick = vm::retryConnection) { Text(stringResource(R.string.retry)) }
                    }
                }
            }

            !s.power -> StandbyPane(Modifier.padding(pad), s.error, onPowerOn = vm::togglePower)

            else -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(pad)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                s.error?.let { ErrorBanner(it) }
                PlayerCard(vm)
                if (vm.changingPreset) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(vm.presetBusyText))
                }
                if (s.modes.isNotEmpty() && !vm.changingPreset && !s.reconnecting) {
                    SourcesRow(
                        s,
                        previewKey = preview?.modeKey,
                        localActive = LocalPlayer.ui.active && LocalPlayer.ui.radioHost == vm.current?.host,
                        onSelect = vm::chooseSource,
                        onBrowse = onBrowse,
                        onBluetooth = onBluetooth,
                        onLocalMusic = onLocalMusic,
                    )
                }
                val enabled = !vm.changingPreset && !s.reconnecting
                if (preview != null) {
                    PreviewBar(s, preview, enabled, onSwitch = { preview.mode?.let(vm::selectMode) })
                    PresetsGrid(preview, enabled, onSelect = vm::playRemembered, onEdit = null)
                } else {
                    PresetsGrid(s, enabled, onSelect = vm::selectPreset, onEdit = onFavorites)
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun ErrorBanner(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

/** Standby füllt die Seite: ein großer Einschaltknopf in der Mitte statt einer kleinen Karte oben. */
@Composable
private fun StandbyPane(modifier: Modifier, error: String?, onPowerOn: () -> Unit) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        error?.let { ErrorBanner(it); Spacer(Modifier.height(24.dp)) }
        FilledIconButton(
            onClick = onPowerOn,
            modifier = Modifier.size(112.dp),
            shape = RoundedCornerShape(36.dp),
        ) {
            Icon(Icons.Filled.PowerSettingsNew, contentDescription = stringResource(R.string.power_on), modifier = Modifier.size(48.dp))
        }
        Spacer(Modifier.height(24.dp))
        Text(stringResource(R.string.standby), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.standby_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Alles, was zum laufenden Sender gehört, in einer Fläche: Anzeige, Transport und Lautstärke. */
@Composable
private fun PlayerCard(vm: RadioViewModel) {
    val s = vm.ui
    val colors = MaterialTheme.colorScheme
    val local = LocalPlayer.ui.takeIf { it.playsOn(s.host, s.modeKey) }?.track
    val modeLabel = if (local != null) stringResource(R.string.local_music) else s.mode?.label.orEmpty()
    val title = local?.title ?: stationLabel(s, s.station)
    val status = when {
        s.reconnecting -> stringResource(R.string.reconnecting)
        s.buffering -> stringResource(R.string.buffering)
        s.playing -> stringResource(R.string.now_playing)
        else -> stringResource(R.string.stopped)
    }
    val radio = local == null && isBroadcast(s.mode?.id)
    val detail = when {
        local != null -> listOf(local.artist, local.album)
        radio -> listOf(s.currentSong()?.line.orEmpty())
        else -> listOf(s.text, s.artist)
    }
    val subtitle = detail.filter { it.isNotBlank() && !it.equals(title, true) }.distinct().joinToString(" · ")
    var art by remember { mutableStateOf<Bitmap?>(null) }
    var tint by remember { mutableStateOf<Color?>(null) }
    LaunchedEffect(art) {
        val image = art
        tint = if (image == null) null else withContext(Dispatchers.Default) { prominentColor(image) }
    }
    val background by animateColorAsState(
        tint?.let { tinted(colors.surfaceContainerLow, it, listOf(colors.onSurface, colors.onSurfaceVariant, colors.primary)) }
            ?: colors.surfaceContainerLow,
        tween(500), label = "player",
    )
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = background,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val compact = maxWidth < 310.dp || LocalDensity.current.fontScale > 1.3f
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PlaybackArt(s, if (compact) 76.dp else 104.dp, vm.appearance, onImage = { art = it })
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                listOf(modeLabel, status).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.labelMedium, color = colors.primary,
                            )
                            if (!compact) PlayerTitle(s, title, subtitle)
                        }
                        if (!s.isFm && s.station.isNotEmpty()) {
                            IconButton(onClick = vm::loadDetails) {
                                Icon(Icons.Outlined.Info, contentDescription = stringResource(R.string.track_details))
                            }
                        }
                    }
                    if (compact) PlayerTitle(s, title, subtitle)
                    if (radio && s.broadcast.message.isNotEmpty()) {
                        // Full width for up to 128 characters. Two lines at least, so that the buttons rarely move
                        Text(
                            s.broadcast.message, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                            minLines = 2, maxLines = 4, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if ((s.durationMs ?: 0) > 0 && s.positionMs != null) {
                Spacer(Modifier.height(8.dp))
                SeekRow(s, onSeek = vm::seekTo)
            }
            if (s.isFm && s.fmRange != null && s.frequency != null) {
                Spacer(Modifier.height(8.dp))
                TuningRow(s.frequency, s.fmRange, enabled = !vm.changingPreset && !s.reconnecting, onTune = vm::setFrequency, onStep = vm::stepFrequency)
            }
            Spacer(Modifier.height(20.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // UKW: vor/zurück sucht den nächsten Sender
                val canSkip = local != null || s.canSkip
                if (canSkip) {
                    FilledTonalIconButton(onClick = vm::previous, enabled = !vm.changingPreset && !s.reconnecting, modifier = Modifier.size(56.dp)) {
                        Icon(
                            if (s.isFm) Icons.Filled.FastRewind else Icons.Filled.SkipPrevious,
                            contentDescription = stringResource(if (s.isFm) R.string.fm_seek_down else R.string.previous),
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
                FilledIconButton(
                    onClick = vm::playStop,
                    enabled = !s.reconnecting,
                    modifier = Modifier.width(112.dp).height(72.dp),
                    shape = RoundedCornerShape(24.dp),
                ) {
                    Icon(
                        if (s.playing) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = if (s.playing) stringResource(R.string.stop) else stringResource(R.string.play),
                        modifier = Modifier.size(36.dp),
                    )
                }
                if (canSkip) {
                    FilledTonalIconButton(onClick = vm::next, enabled = !vm.changingPreset && !s.reconnecting, modifier = Modifier.size(56.dp)) {
                        Icon(
                            if (s.isFm) Icons.Filled.FastForward else Icons.Filled.SkipNext,
                            contentDescription = stringResource(if (s.isFm) R.string.fm_seek_up else R.string.skip_next),
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
            }
            if (s.canShuffle || s.canRepeat) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally)) {
                    if (s.canShuffle) {
                        val on = s.shuffle == true
                        IconToggleButton(checked = on, onCheckedChange = { vm.toggleShuffle() }, enabled = !s.reconnecting) {
                            Icon(
                                if (on) Icons.Filled.ShuffleOn else Icons.Filled.Shuffle,
                                contentDescription = stringResource(if (on) R.string.shuffle_on else R.string.shuffle_off),
                                tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (s.canRepeat) {
                        val r = s.repeat ?: 0
                        IconToggleButton(checked = r != 0, onCheckedChange = { vm.cycleRepeat() }, enabled = !s.reconnecting) {
                            Icon(
                                when (r) {
                                    1 -> Icons.Filled.RepeatOn
                                    2 -> Icons.Filled.RepeatOneOn
                                    else -> Icons.Filled.Repeat
                                },
                                contentDescription = stringResource(
                                    when (r) {
                                        1 -> R.string.repeat_all
                                        2 -> R.string.repeat_one
                                        else -> R.string.repeat_off
                                    },
                                ),
                                tint = if (r != 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(12.dp))
            }
            VolumeRow(s, vm::setVolume, vm::toggleMute, vm::volumeStep)
        }
    }
    s.details?.let { DetailsDialog(s, it, onDismiss = vm::clearDetails) }
}

@Composable
private fun PlayerTitle(s: RadioUi, title: String, subtitle: String) {
    val frequency = s.frequency?.takeIf { s.isFm }?.let { Values.frequency(it) }
    Text(
        frequency ?: title.ifEmpty { "—" },
        style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
    val info = listOfNotNull(title.takeIf { frequency != null }, subtitle).filter { it.isNotBlank() }.joinToString(" · ")
    if (info.isNotEmpty()) {
        Text(info, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/** Fortschritt im Titel; zählt zwischen zwei Abfragen selbst weiter, Spulen nur wo die Quelle es kann. */
@Composable
private fun SeekRow(s: RadioUi, onSeek: (Long) -> Unit) {
    val duration = s.durationMs ?: return
    var now by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(s.positionReadAt, s.playing, s.buffering, s.reconnecting) {
        while (s.playing && !s.buffering && !s.reconnecting) {
            now = SystemClock.elapsedRealtime()
            delay(1000)
        }
    }
    val elapsed = if (s.playing && !s.buffering) (now - s.positionReadAt).coerceAtLeast(0) else 0
    val position = ((s.positionMs ?: 0) + elapsed).coerceIn(0, duration)
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = dragging?.toLong() ?: position
    Column {
        Slider(
            value = shown.toFloat(),
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { onSeek(it.toLong()) }
                dragging = null
            },
            valueRange = 0f..duration.toFloat(),
            enabled = s.canSeek,
        )
        Row {
            Text(Values.duration(shown), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            Text(Values.duration(duration), style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** UKW-Frequenz: in Rasterschritten oder per Schieber einstellen. */
@Composable
private fun TuningRow(frequency: Int, range: FmRange, enabled: Boolean, onTune: (Int) -> Unit, onStep: (Int) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onStep(-1) }, enabled = enabled) {
            Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.fm_step_down))
        }
        Slider(
            value = (dragging ?: frequency.toFloat()).coerceIn(range.lower.toFloat(), range.upper.toFloat()),
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { onTune(it.roundToInt()) }
                dragging = null
            },
            valueRange = range.lower.toFloat()..range.upper.toFloat(),
            enabled = enabled,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { onStep(1) }, enabled = enabled) {
            Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.fm_step_up))
        }
    }
    dragging?.let {
        Text(
            Values.frequency(it.roundToInt()),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
        )
    }
}

/** Mehr zum laufenden Titel: Album, Beschreibung, Künstler, Anbieter. */
@Composable
private fun DetailsDialog(s: RadioUi, d: TrackDetails, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stationLabel(s, s.station), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val radio = isBroadcast(s.mode?.id)
                val song = if (radio) s.currentSong()?.line.orEmpty() else ""
                val recent = if (radio) s.broadcast.recent - song else emptyList()
                if (d.empty && d.dabId == null && song.isEmpty() && recent.isEmpty()) HintText(stringResource(R.string.track_details_none))
                listOf(
                    R.string.now_playing to song,
                    R.string.recent_messages to recent.joinToString("\n\n"),
                    R.string.track_artist to if (radio) "" else s.artist,
                    R.string.track_album to d.album,
                    R.string.track_description to d.description,
                    R.string.track_artist_info to d.artistDescription,
                    R.string.track_album_info to d.albumDescription,
                    R.string.track_provider to d.provider,
                    R.string.dab_station_id to d.dabId?.ifEmpty { stringResource(R.string.dab_station_id_none) }.orEmpty(),
                ).filter { it.second.isNotBlank() }.forEach { (label, value) ->
                    Column {
                        Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text(value, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun VolumeRow(s: RadioUi, onVolume: (Int) -> Unit, onMute: () -> Unit, onStep: (Int) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = dragging ?: s.volume.toFloat()
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onMute, enabled = !s.reconnecting) {
            Icon(
                if (s.muted || s.volume == 0) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                contentDescription = if (s.muted) stringResource(R.string.unmute) else stringResource(R.string.mute),
            )
        }
        IconButton(onClick = { onStep(-1) }, enabled = !s.reconnecting && s.volume > 0) {
            Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.volume_down))
        }
        Slider(
            value = shown.coerceIn(0f, s.volumeMax.toFloat()),
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { onVolume(it.roundToInt()) }
                dragging = null
            },
            valueRange = 0f..s.volumeMax.toFloat(),
            enabled = !s.reconnecting,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { onStep(1) }, enabled = !s.reconnecting && (s.volume < s.volumeMax || s.muted)) {
            Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.volume_up))
        }
        Text(
            shown.roundToInt().toString(),
            color = if (s.muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.width(32.dp),
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
private fun SectionHeader(title: String, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        action()
    }
}

/** Quelle und ihre Liste gehören zusammen: der Listen-Knopf sitzt an der Überschrift statt als breiter Balken. */
@Composable
private fun SourcesRow(
    s: RadioUi,
    previewKey: Int?,
    localActive: Boolean,
    onSelect: (Mode) -> Unit,
    onBrowse: () -> Unit,
    onBluetooth: () -> Unit,
    onLocalMusic: () -> Unit,
) {
    Column {
        SectionHeader(stringResource(R.string.source)) {
            if (s.isBluetooth) {
                TextButton(onClick = onBluetooth) {
                    Icon(Icons.Filled.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.bluetooth_devices_short))
                }
            }
            // During a preview this would open the list of the other source
            s.mode?.takeIf { s.listAvailable && previewKey == null }?.let { mode ->
                TextButton(onClick = onBrowse) {
                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(mode.listTitle())
                }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(s.modes, key = { it.key }) { mode ->
                val selected = mode.key == s.modeKey
                val previewed = mode.key == previewKey
                val state = if (previewed) stringResource(R.string.source_preview) else null
                FilterChip(
                    selected = selected,
                    onClick = { onSelect(mode) },
                    label = { Text(mode.label) },
                    leadingIcon = if (selected) {
                        { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    } else if (previewed) {
                        { Icon(Icons.Outlined.Visibility, contentDescription = null, modifier = Modifier.size(18.dp)) }
                    } else null,
                    modifier = Modifier.semantics { if (state != null) stateDescription = state },
                )
            }
            // Musik vom Handy ist keine Quelle des Radios, gehört aber hierher (wie in UNDOK)
            item(key = "phone") {
                FilterChip(
                    selected = localActive,
                    onClick = onLocalMusic,
                    label = { Text(stringResource(R.string.local_music)) },
                    leadingIcon = { Icon(Icons.Filled.PhoneAndroid, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
            }
        }
    }
}

/** Explains that the radio is still on its old source, and offers to switch without choosing a favorite. */
@Composable
private fun PreviewBar(s: RadioUi, preview: RadioUi, enabled: Boolean, onSwitch: () -> Unit) {
    val target = preview.mode?.label.orEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.source_preview_hint, s.mode?.label.orEmpty(), target),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FilledTonalButton(onClick = onSwitch, enabled = enabled) { Text(stringResource(R.string.source_switch, target)) }
    }
}

/** Favoriten als Tastenfeld wie am Radio: zwei Spalten, mehr Sender ohne Scrollen sichtbar. */
@Composable
private fun PresetsGrid(s: RadioUi, enabled: Boolean, onSelect: (Preset) -> Unit, onEdit: (() -> Unit)?) {
    val stored = remember(s.presets) { s.validPresets().filterNot { it.empty } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val title = if (onEdit != null) stringResource(R.string.favorites) else stringResource(R.string.favorites_for_mode, s.mode?.label.orEmpty())
        SectionHeader(title) {
            if (s.presets.isNotEmpty() && onEdit != null) {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.edit_favorites))
                }
            }
        }
        if (stored.isEmpty()) {
            Text(
                stringResource(
                    when {
                        s.presetsLoading -> R.string.favorites_loading
                        s.presetsUnread -> R.string.favorites_unread
                        else -> R.string.no_favorites_stored
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val minWidth = 160.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val columns = ((maxWidth + 8.dp) / (minWidth + 8.dp)).toInt().coerceIn(1, 4)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                stored.chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { preset ->
                            val logo = remember(s.host, s.modeKey, s.presets, preset) { s.logoFor(preset) }
                            PresetTile(
                                preset, stationLabel(s, preset.name), logo, s.isPlaying(preset), s.playing && !s.buffering, enabled,
                                onClick = { onSelect(preset) }, modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PresetTile(
    preset: Preset, name: String, logo: Artwork.Logo?, active: Boolean, playing: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(18.dp),
        color = if (active) cs.primaryContainer else cs.surfaceContainerLow,
        contentColor = if (active) cs.onPrimaryContainer else cs.onSurface,
        border = BorderStroke(1.dp, if (active) cs.primary else cs.outlineVariant),
        modifier = modifier.heightIn(min = 72.dp).semantics { selected = active },
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            ArtworkTile(name, 40.dp, logo)
            Spacer(Modifier.width(10.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${preset.key + 1}", style = MaterialTheme.typography.labelMedium,
                        color = if (active) cs.onPrimaryContainer else cs.primary,
                    )
                    if (active && playing) {
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Filled.GraphicEq, stringResource(R.string.now_playing), Modifier.size(16.dp))
                    }
                }
                Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
