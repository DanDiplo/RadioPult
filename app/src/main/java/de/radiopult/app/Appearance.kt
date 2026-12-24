package de.radiopult.app

import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

enum class Palette { SYSTEM, OCEAN, CLASSIC }
enum class Brightness { SYSTEM, LIGHT, DARK }

class Appearance(context: Context) {
    private val app = context.applicationContext
    private val scope = MainScope()
    private val prefs = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    val dynamicAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    var palette by mutableStateOf(
        Palette.entries.firstOrNull { it.name == prefs.getString("palette", null) && (it != Palette.SYSTEM || dynamicAvailable) }
            ?: if (dynamicAvailable) Palette.SYSTEM else Palette.OCEAN,
    )
        private set
    var brightness by mutableStateOf(
        Brightness.entries.firstOrNull { it.name == prefs.getString("brightness", null) } ?: Brightness.SYSTEM,
    )
        private set

    var externalArt by mutableStateOf(ArtworkStore.allowExternal(context))
        private set

    var automaticLogos by mutableStateOf(AutomaticLogos.enabled(context))
        private set

    var broadcasterLogos by mutableStateOf(BroadcasterLogos.enabled(context))
        private set

    var albumArt by mutableStateOf(AlbumArtwork.enabled(context))
        private set

    fun allowAlbumArt(enabled: Boolean) {
        prefs.edit().putBoolean(AlbumArtwork.PREFERENCE, enabled).apply()
        if (!enabled) AlbumArtwork.clear()
        albumArt = enabled
        RadioService.albumPreferenceChanged()
    }

    fun allowAutomaticLogos(enabled: Boolean) {
        automaticLogos = enabled
        prefs.edit().putBoolean(AutomaticLogos.PREFERENCE, enabled).apply()
    }

    fun allowBroadcasterLogos(enabled: Boolean) {
        broadcasterLogos = enabled
        prefs.edit().putBoolean(BroadcasterLogos.PREFERENCE, enabled).apply()
    }

    fun allowExternal(enabled: Boolean) {
        externalArt = enabled
        prefs.edit().putBoolean("external_art", enabled).apply()
        if (!enabled) scope.launch { LearnedLogos.clear(app) }
    }

    fun select(value: Palette) {
        palette = value
        prefs.edit().putString("palette", value.name).apply()
    }

    fun select(value: Brightness) {
        brightness = value
        prefs.edit().putString("brightness", value.name).apply()
    }
}
