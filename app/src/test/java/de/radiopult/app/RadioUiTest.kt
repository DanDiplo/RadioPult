package de.radiopult.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioUiTest {
    private val first = Preset(1, "Radio One", "web", "https://example.org/one")
    private val second = Preset(4, "Radio Two", "other", "https://example.org/two")
    private val ui = RadioUi(host = "kitchen", modeKey = 1, presets = listOf(first, second))

    @Test fun swapKeepsSlotNumbersAndMovesTheWholeStation() {
        val moved = ui.presets.swapped(0, 1)
        assertEquals(listOf(second.copy(key = 1), first.copy(key = 4)), moved)
        assertEquals(ui.presets, moved.swapped(1, 0))
    }

    @Test fun invalidOrRepeatedSlotKeysCannotBeSelected() {
        val bad = listOf(first, second, Preset(-1, "Unknown"), Preset(first.key, "Duplicate"), Preset(7, ""))
        assertEquals(listOf(second, Preset(7, "")), ui.copy(presets = bad).validPresets())
    }

    @Test fun repeatedNamesDoNotMarkTheWrongFavorite() {
        val a = Preset(1, "Local FM")
        val b = Preset(2, "local fm")
        assertTrue(ui.copy(station = "LOCAL FM", presets = listOf(a)).isPlaying(a))
        val both = ui.copy(station = "LOCAL FM", presets = listOf(a, b))
        assertFalse(both.isPlaying(a) || both.isPlaying(b))
        assertTrue(both.copy(currentPreset = 2).isPlaying(b))
    }
}
