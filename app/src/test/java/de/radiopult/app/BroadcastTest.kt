package de.radiopult.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BroadcastTest {
    private val song = Song("Radiohead", "Karma Police")
    private val playing = Broadcast().heard("one", "ignored", song, 1000)

    @Test fun songStaysWhileTheStationShowsASlogan() {
        val slogan = playing.heard("one", "The best mix", null, 3500)
        assertEquals(song, slogan.song)
        assertEquals("The best mix", slogan.message)
        val back = slogan.heard("one", "", song, 6000)
        assertEquals("The best mix", back.message)
        assertEquals(listOf("Radiohead – Karma Police", "The best mix"), back.recent)
    }

    @Test fun songExpiresUnlessItIsRepeated() {
        assertEquals(song, playing.heard("one", "News", null, 181_000).song)
        assertNull(playing.heard("one", "News", null, 181_001).song)
        val repeated = playing.heard("one", "", song, 170_000)
        assertEquals(song, repeated.heard("one", "News", null, 300_000).song)
        val next = Song("Queen", "Heroes")
        assertEquals(next, playing.heard("one", "", next, 2000).song)
    }

    @Test fun anotherStationStartsEmpty() {
        val other = playing.heard("two", "", null, 2000)
        assertNull(other.song)
        assertTrue(other.recent.isEmpty())
        assertEquals("", other.message)
    }

    @Test fun recentTextsAreDistinctAndLimited() {
        var heard = Broadcast()
        repeat(3) { heard = heard.heard("one", "Same", null, 0) }
        assertEquals(listOf("Same"), heard.recent)
        repeat(20) { heard = heard.heard("one", "Text $it", null, 0) }
        assertEquals(8, heard.recent.size)
        assertEquals("Text 19", heard.recent.first())
    }

    @Test fun playerKeepsTheSongOnlyWhilePlaying() {
        val radio = RadioUi(
            connected = true, power = true, playing = true, modeKey = 1, modes = listOf(Mode(1, "DAB+", "DAB")),
            station = "BBC Radio 6 Music", text = "Text us now", broadcast = playing,
        )
        assertEquals(song, radio.currentSong())
        assertNull(radio.copy(playing = false).currentSong())
        assertTrue(isBroadcast("dab"))
        assertFalse(isBroadcast("CD"))
        for (id in listOf("IR", "ir", "AIRABLE_RADIO")) {
            assertTrue(isInternetRadio(id) && isBroadcast(id))
            assertEquals(R.string.browse_station_list, Mode(0, "Radio", id).listTitleRes)
        }
        for (id in listOf("AIRABLE_PODCASTS", "DAB", "FM", "", null)) assertFalse(isInternetRadio(id))
    }
}
