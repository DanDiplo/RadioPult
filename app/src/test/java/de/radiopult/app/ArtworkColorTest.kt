package de.radiopult.app

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkColorTest {
    private val red = 0xFFD02020.toInt()
    private val blue = 0xFF2040D0.toInt()
    private val white = 0xFFFFFFFF.toInt()

    @Test fun picksTheProminentHueAndIgnoresNeutralImages() {
        val color = prominentColor(IntArray(100) { if (it < 60) white else if (it < 90) red else blue })!!
        assertTrue(color.red > 0.7f && color.blue < 0.3f)
        assertNull(prominentColor(IntArray(100) { if (it % 2 == 0) white else 0xFF000000.toInt() }))
        assertNull(prominentColor(IntArray(100) { 0x00D02020 }))
        assertNull(prominentColor(IntArray(100) { if (it == 0) red else white }))
    }

    @Test fun textStaysReadableOnEveryTint() {
        val light = Color(0xFFF2F4F9) to listOf(Color(0xFF191C20), Color(0xFF43474E), Color(0xFF00658A))
        val dark = Color(0xFF191C20) to listOf(Color(0xFFE1E2E8), Color(0xFFC3C6CF), Color(0xFF84CFF9))
        for ((surface, content) in listOf(light, dark)) for (tint in listOf(Color.Red, Color.Yellow, Color.Black, Color.White, Color.Blue)) {
            val mixed = tinted(surface, tint, content)
            content.forEach { assertTrue("$tint", contrast(it, mixed) >= 4.5f) }
        }
        assertNotEquals(light.first, tinted(light.first, Color.Blue, light.second))
        assertEquals(Color.Gray, tinted(Color.Gray, Color.Black, listOf(Color.Gray)))
    }
}
