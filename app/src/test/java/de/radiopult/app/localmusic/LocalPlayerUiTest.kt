package de.radiopult.app.localmusic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalPlayerUiTest {
    @Test fun controlsBelongToTheQueueOnlyOnItsRadioAndSource() {
        val ui = LocalPlayerUi(active = true, radioHost = "kitchen", modeKey = 7)
        assertTrue(ui.playsOn("kitchen", 7))
        assertFalse(ui.playsOn("bedroom", 7))
        assertFalse(ui.playsOn("kitchen", 1))
        assertFalse(ui.copy(active = false).playsOn("kitchen", 7))
        // Two unknown sources are not the same source
        assertFalse(ui.copy(modeKey = null).playsOn("kitchen", null))
        assertFalse(LocalPlayerUi(active = true).playsOn(null, 7))
    }
}
