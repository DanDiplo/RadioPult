package de.radiopult.app.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.radiopult.app.AlbumArtwork
import de.radiopult.app.Appearance
import de.radiopult.app.Artwork
import de.radiopult.app.ArtworkStore
import de.radiopult.app.AutomaticLogos
import de.radiopult.app.BroadcasterLogos
import de.radiopult.app.DabService
import de.radiopult.app.RadioUi
import de.radiopult.app.Song
import de.radiopult.app.currentSong
import de.radiopult.app.initials
import de.radiopult.app.localmusic.LocalPlayer
import de.radiopult.app.playingLogo
import de.radiopult.app.radioImage
import kotlinx.coroutines.delay

@Composable
internal fun PlaybackArt(s: RadioUi, size: Dp, settings: Appearance, onImage: (Bitmap?) -> Unit = {}) {
    val local = LocalPlayer.ui.takeIf { it.active && it.radioHost == s.host && s.mode?.isDmr == true }
    val song = when {
        !settings.albumArt -> null
        local != null -> local.currentSong()
        else -> s.currentSong()
    }
    val current = local?.track?.let { Artwork.Local(it.id) }
        ?: radioImage(s.host, s.coverUrl, s.station, if (s.coverDetail == null) s.artist else "", s.coverDetail ?: s.text, settings.externalArt)
    val logo = remember(s.host, s.modeKey, s.modes, s.power, s.currentPreset, s.presets, s.station) { s.playingLogo() }
    ArtworkTile(
        local?.track?.title ?: stationLabel(s, s.station), size, current, if (local == null) logo else null, song, s.dabService,
        // Keep showing a station's image while it is loaded again
        shownAs = (current as? Artwork.Live)?.takeIf { s.coverDetail != null }?.copy(text = "") ?: current,
        onImage = onImage,
    )
}

@Composable
internal fun ArtworkTile(
    name: String,
    size: Dp,
    image: Artwork?,
    fallback: Artwork.Logo? = null,
    song: Song? = null,
    /** Only known for the playing station. */
    service: DabService? = null,
    /** The old picture stays visible until the new one is there, as long as this does not change. */
    shownAs: Artwork? = image,
    onImage: (Bitmap?) -> Unit = {},
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val initials = remember(name) { initials(name) }
    var bitmap by remember(shownAs, fallback) { mutableStateOf<Bitmap?>(null) }
    val opacity = remember(shownAs, fallback) { Animatable(0f) }
    val station = (image as? Artwork.Logo) ?: fallback
    val learned = if (station?.dab == true) BroadcasterLogos.learned else 0
    LaunchedEffect(image, fallback, service, learned) {
        while (true) {
            val art = image?.let { ArtworkStore.load(context, it) }
            bitmap = art ?: fallback?.let { ArtworkStore.load(context, it) }
                ?: station?.let { online(context, it, service) }
            if (bitmap != null) opacity.animateTo(1f, tween(160))
            if (art != null || image !is Artwork.Live) break
            delay(61_000)
        }
    }
    val local = image as? Artwork.Local
    var album by remember(song, local) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(song, local) {
        if (song != null) album = AlbumArtwork.find(context, song, local)
    }
    val b = album ?: bitmap
    LaunchedEffect(b) { onImage(b) }
    Box(
        Modifier.size(size).clip(RoundedCornerShape(22))
            .background(if (b != null) colors.surfaceContainerLow else colors.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        when {
            b != null -> Image(
                b.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(),
                alpha = if (album != null) 1f else opacity.value, contentScale = ContentScale.Fit,
            )
            initials.isNotEmpty() -> Text(
                initials, maxLines = 1, color = colors.onSecondaryContainer,
                style = if (size >= 72.dp) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.labelLarge,
            )
            else -> Icon(Icons.Filled.Radio, contentDescription = null, tint = colors.onSecondaryContainer)
        }
    }
}

/** The broadcaster's own logo is found by ID and always right. The directory only knows names. */
private suspend fun online(context: Context, station: Artwork.Logo, service: DabService?): Bitmap? {
    val name = station.query ?: return null
    if (!station.dab) return AutomaticLogos.find(context, name)
    return BroadcasterLogos.find(context, name, service)
        ?: AutomaticLogos.find(context, name, AutomaticLogos.country(context))
}
