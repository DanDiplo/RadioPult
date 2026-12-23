package de.radiopult.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetSaveTest {
    /** Time of the first reading that allows saving, with a reading every 400 ms. */
    private fun firstReady(start: StationStart, shown: (Long) -> String, status: (Long) -> Int?): Long? =
        (0L..20_000L step 400).firstOrNull { start.ready(it, shown(it), status(it)) }

    @Test fun waitsUntilTheStationPlaysRatherThanForItsName() {
        // Recorded from a Majority Quadriga: the name appears at once, playback takes over two seconds
        val at = firstReady(StationStart("Jazz FM", "SWR3"), { "Jazz FM" }) { if (it < 2700) 1 else 2 }
        assertEquals(3200L, at)
    }

    @Test fun choosingThePlayingStationAgainDoesNotTrustTheOldStatus() {
        val at = firstReady(StationStart("Jazz FM", "Jazz FM"), { "Jazz FM" }) { if (it < 400 || it > 4000) 2 else 1 }
        assertEquals(4800L, at)
        // Also if the shown name never matches the list entry
        assertEquals(4800L, firstReady(StationStart("Jazz", "Jazz FM"), { "Jazz FM" }) { if (it < 400 || it > 4000) 2 else 1 })
    }

    @Test fun aStationThatDoesNotStartIsNotSaved() {
        assertNull(firstReady(StationStart("Jazz FM", "SWR3"), { "Jazz FM" }) { 1 })
        assertNull(firstReady(StationStart("Jazz FM", "SWR3"), { "Jazz FM" }) { 6 })
        assertNull(firstReady(StationStart("Jazz FM", "SWR3"), { "SWR3" }) { 2 })
        assertNull(firstReady(StationStart("Jazz FM", ""), { "" }) { 2 })
    }

    @Test fun aRadioWithoutAStatusStillWorks() {
        assertEquals(2000L, firstReady(StationStart("Jazz FM", "SWR3"), { "Jazz FM" }) { null })
    }

    @Test fun onlyAChangedOrMatchingSlotCountsAsSaved() {
        val empty = Preset(3, "")
        val swr = Preset(3, "SWR3", "AirableRadio", "a")
        assertFalse(savedTo(empty, empty, "Jazz FM"))
        assertTrue(savedTo(empty, Preset(3, "Jazz FM"), "Jazz FM"))
        assertTrue(savedTo(empty, Preset(3, "Jazz"), "Jazz FM"))
        assertFalse(savedTo(swr, swr, "Jazz FM"))
        assertTrue(savedTo(swr, swr, "SWR3"))
        assertTrue(savedTo(swr, swr.copy(url = "b"), "Jazz FM"))
    }
}
