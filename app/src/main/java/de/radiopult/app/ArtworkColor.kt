package de.radiopult.app

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlin.math.max
import kotlin.math.min

private const val HUES = 12

/** The most prominent hue of [pixels] (ARGB) at full brightness, or null for images that are mostly black, white or gray. */
internal fun prominentColor(pixels: IntArray): Color? {
    val weight = FloatArray(HUES)
    val sums = Array(HUES) { FloatArray(3) }
    for (pixel in pixels) {
        if (pixel ushr 24 < 128) continue
        val r = (pixel shr 16 and 0xFF) / 255f
        val g = (pixel shr 8 and 0xFF) / 255f
        val b = (pixel and 0xFF) / 255f
        val high = max(r, max(g, b))
        val range = high - min(r, min(g, b))
        if (range < 0.15f) continue
        val sector = when (high) {
            r -> ((g - b) / range + 6) % 6
            g -> (b - r) / range + 2
            else -> (r - g) / range + 4
        }
        val hue = (sector * HUES / 6 + 0.5f).toInt() % HUES
        weight[hue] += range
        sums[hue][0] += r * range
        sums[hue][1] += g * range
        sums[hue][2] += b * range
    }
    val best = weight.indices.maxBy { weight[it] }
    if (weight[best] < pixels.size * 0.01f) return null
    // Dark covers would otherwise leave no visible tint in dark mode
    val (r, g, b) = sums[best]
    val high = max(r, max(g, b))
    return Color(r / high, g / high, b / high)
}

internal fun prominentColor(image: Bitmap): Color? {
    val small = Bitmap.createScaledBitmap(image, 24, 24, true)
    val pixels = IntArray(24 * 24)
    small.getPixels(pixels, 0, 24, 0, 0, 24, 24)
    return prominentColor(pixels)
}

internal fun contrast(a: Color, b: Color): Float {
    val x = a.luminance() + 0.05f
    val y = b.luminance() + 0.05f
    return max(x, y) / min(x, y)
}

/** Mix [tint] into [surface] as far as every color in [content] stays readable on it. */
internal fun tinted(surface: Color, tint: Color, content: List<Color>): Color {
    for (step in 5 downTo 1) {
        val mixed = lerp(surface, tint, step * 0.03f)
        if (content.all { contrast(it, mixed) >= 4.5f }) return mixed
    }
    return surface
}
