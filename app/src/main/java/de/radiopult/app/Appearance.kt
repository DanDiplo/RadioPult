package de.radiopult.app

import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class Palette { SYSTEM, OCEAN, CLASSIC }
enum class Brightness { SYSTEM, LIGHT, DARK }

class Appearance(context: Context) {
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

    fun select(value: Palette) {
        palette = value
        prefs.edit().putString("palette", value.name).apply()
    }

    fun select(value: Brightness) {
        brightness = value
        prefs.edit().putString("brightness", value.name).apply()
    }
}
