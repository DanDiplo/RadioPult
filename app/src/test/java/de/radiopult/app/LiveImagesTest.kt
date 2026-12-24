package de.radiopult.app

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveImagesTest {
    private val one = Song("Artist", "One", "")
    private val two = Song("Artist", "Two", "")

    @Test fun rotatingTextReloadsTheImageAtMostOnceAMinute() {
        val images = LiveImages()
        val seen = (0L..125_000L step 2_500).map { images.detail("a", null, "Text ${it / 2_500 % 4}", it) }
        // At 62.5 and 125 seconds, the first new texts after each minute
        assertEquals(2, seen.zipWithNext().count { (a, b) -> a != b })
    }

    @Test fun aNewSongOrStationCountsAtOnce() {
        val images = LiveImages()
        assertEquals("1", images.detail("a", one, "1", 0))
        assertEquals("1", images.detail("a", null, "slogan", 2_500))
        assertEquals("1", images.detail("a", one, "again", 5_000))
        assertEquals("2", images.detail("a", two, "2", 7_500))
        assertEquals("3", images.detail("b", null, "3", 10_000))
        // The song of the previous station is forgotten
        assertEquals("4", images.detail("b", two, "4", 12_500))
    }
}
