package de.radiopult.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnedLogosTest {
    private val folk = "https://assets.wifiradiofrontier.com/assets/150x150/03/45/723434.png"
    private val jazz = "https://assets.wifiradiofrontier.com/assets/150x150/90/60/196601.png"

    private fun LogoWatch.hear(station: String, url: String?, times: Int) = (1..times).map { settled(station, url) }

    @Test fun onlyTheStationDirectoryIsTrusted() {
        assertTrue(isDirectoryLogo(folk))
        assertTrue(isDirectoryLogo(jazz))
        for (url in listOf(
            folk.replace("https", "http"),
            folk.replace("wifiradiofrontier.com", "wifiradiofrontier.com.example.org"),
            folk.replace("assets.wifi", "user@assets.wifi"),
            folk.replace(".com/", ".com:8443/"),
            "$folk?token=1",
            "https://assets.wifiradiofrontier.com/covers/723434.png",
            "https://assets.wifiradiofrontier.com/assets/150x150/../723434.png",
            "https://example.org/assets/150x150/03/45/723434.png",
            "http://192.168.1.20/image.png",
            "not a url",
            "",
        )) assertFalse(url, isDirectoryLogo(url))
    }

    @Test fun waitsUntilStationAndImageAreStable() {
        assertEquals(listOf(false, false, true, true), LogoWatch().hear("Folk", folk, 4))
    }

    @Test fun neverTakesTheImageOfThePreviousStation() {
        val watch = LogoWatch()
        watch.hear("Folk", folk, 3)
        // However long the radio keeps the old image
        assertFalse(watch.hear("Jazz", folk, 20).any { it })
        assertEquals(listOf(false, false, true), watch.hear("Jazz", jazz, 3))
    }

    @Test fun acceptsAnImageThatArrivesBeforeTheNewName() {
        val watch = LogoWatch()
        watch.hear("Folk", folk, 3)
        assertFalse(watch.settled("Folk", jazz))
        assertEquals(listOf(false, false, true), watch.hear("Jazz", jazz, 3))
    }

    @Test fun aMissingImageStartsAgain() {
        val watch = LogoWatch()
        watch.hear("Folk", folk, 2)
        assertFalse(watch.settled("Folk", null))
        assertEquals(listOf(false, false, true), watch.hear("Folk", folk, 3))
    }

    private val preset = Preset(1, "Jazz FM", "AirableRadio", "http://example.org/jazz.mp3")
    private val ui = RadioUi(
        host = "kitchen", connected = true, power = true, playing = true, modeKey = 0,
        modes = listOf(Mode(0, "Internet radio", "AIRABLE_RADIO")), station = "Jazz FM",
        presets = listOf(preset, Preset(2, "KEXP 90.3 FM", "AirableRadio", "http://example.org/kexp")), currentPreset = 1,
    )

    @Test fun learnsOnlyForTheFavoriteThatIsHeard() {
        assertEquals(ui.logoFor(preset), ui.learnableLogo())
        // The radio may still report the slot although another station was chosen from the list
        assertNull(ui.copy(station = "SomaFM - Folk Forward").learnableLogo())
        assertNull(ui.copy(station = "").learnableLogo())
        assertNotNull(ui.copy(currentPreset = null).learnableLogo())
    }

    @Test fun learnsOnlyWhileInternetRadioPlays() {
        assertNull(ui.copy(playing = false).learnableLogo())
        assertNull(ui.copy(buffering = true).learnableLogo())
        assertNull(ui.copy(power = false).learnableLogo())
        assertNull(ui.copy(reconnecting = true).learnableLogo())
        assertNull(ui.copy(modes = listOf(Mode(0, "DAB", "DAB"))).learnableLogo())
    }
}
