package de.radiopult.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetTrackerTest {

    private val dab = listOf(Preset(0, "SWR3"), Preset(1, "DLF"), Preset(2, ""))
    private val web = listOf(Preset(0, "FluxFM"), Preset(1, "radioeins"), Preset(2, "byte.fm"))

    @Test
    fun listCountsOnlyWhenItArrivesTwiceTheSame() {
        val t = PresetTracker()
        assertTrue(t.needsLoad(1))
        assertEquals(dab, t.onLoaded(1, dab))
        assertTrue(t.needsLoad(1))
        assertEquals(dab, t.onLoaded(1, dab))
        assertFalse(t.needsLoad(1))
    }

    @Test
    fun incompleteListIsReplacedByTheFullOne() {
        val t = PresetTracker()
        assertEquals(web.take(1), t.onLoaded(1, web.take(1)))
        assertEquals(web, t.onLoaded(1, web))
        assertTrue(t.needsLoad(1))
        t.onLoaded(1, web)
        assertFalse(t.needsLoad(1))
    }

    @Test
    fun failedLoadKeepsTryingAndKeepsTheLastList() {
        val t = PresetTracker()
        assertNull(t.onLoaded(1, null))
        assertTrue(t.needsLoad(1))
        assertTrue(t.needsReset(1))
        assertEquals(web, t.onLoaded(1, web))
        assertFalse(t.needsReset(1))
        assertEquals(web, t.onLoaded(1, null))
        assertTrue(t.needsLoad(1))
    }

    @Test
    fun listOfPreviousSourceIsIgnoredAfterSwitching() {
        val t = PresetTracker()
        t.onLoaded(4, dab)
        t.onLoaded(4, dab)
        assertTrue(t.needsLoad(1))
        assertTrue(t.needsReset(1))
        // das Radio liefert nach dem Umschalten noch die DAB-Favoriten
        assertNull(t.onLoaded(1, dab))
        assertNull(t.onLoaded(1, dab))
        assertEquals(web, t.onLoaded(1, web))
        t.onLoaded(1, web)
        assertFalse(t.needsLoad(1))
    }

    @Test
    fun sharedFavoritesAreShownInTheEnd() {
        val t = PresetTracker(maxAttempts = 3)
        t.onLoaded(4, dab)
        t.onLoaded(4, dab)
        assertNull(t.onLoaded(1, dab))
        assertNull(t.onLoaded(1, dab))
        assertEquals(dab, t.onLoaded(1, dab))
        assertFalse(t.needsLoad(1))
    }

    @Test
    fun onlyAListReadTwiceIsConfirmed() {
        val t = PresetTracker(maxAttempts = 3)
        t.onLoaded(4, dab)
        assertFalse(t.confirmed)
        t.onLoaded(4, dab)
        assertTrue(t.confirmed)
        // The list of the old source is shown in the end, but may not belong to this one
        repeat(3) { t.onLoaded(1, dab) }
        assertFalse(t.needsLoad(1))
        assertFalse(t.confirmed)
    }

    @Test
    fun aChangeHasToBeConfirmedAgain() {
        val t = PresetTracker()
        repeat(2) { t.onLoaded(4, dab) }
        t.invalidate()
        assertFalse(t.confirmed)
        repeat(2) { t.onLoaded(4, dab) }
        assertTrue(t.confirmed)
    }

    @Test
    fun sourceWithoutFavoritesStopsAsking() {
        val t = PresetTracker(maxAttempts = 3)
        repeat(3) { t.onLoaded(7, null) }
        assertFalse(t.needsLoad(7))
    }

    @Test
    fun invalidateReloadsWithoutReset() {
        val t = PresetTracker()
        t.onLoaded(1, web)
        t.onLoaded(1, web)
        t.invalidate()
        assertTrue(t.needsLoad(1))
        assertFalse(t.needsReset(1))
        val changed = web.map { if (it.key == 2) it.copy(name = "") else it }
        assertEquals(changed, t.onLoaded(1, changed))
        t.onLoaded(1, changed)
        assertFalse(t.needsLoad(1))
    }

    @Test
    fun rebuildAfterChangeAsksForAFreshListOnce() {
        val t = PresetTracker()
        t.onLoaded(1, web)
        t.onLoaded(1, web)
        assertFalse(t.needsReset(1))
        t.invalidate(rebuild = true)
        assertTrue(t.needsLoad(1))
        assertTrue(t.needsReset(1))
        // eine fehlgeschlagene Abfrage hebt den Wunsch nicht auf
        t.onLoaded(1, null)
        assertTrue(t.needsReset(1))
        val deleted = web.map { if (it.key == 1) it.copy(name = "") else it }
        assertEquals(deleted, t.onLoaded(1, deleted))
        // bis die Liste zweimal gleich ankommt, jedes Mal neu aufbauen lassen
        assertTrue(t.needsReset(1))
        assertEquals(deleted, t.onLoaded(1, deleted))
        assertFalse(t.needsLoad(1))
        assertFalse(t.needsReset(1))
    }

    @Test
    fun plainInvalidateKeepsTheListWhereItIs() {
        val t = PresetTracker()
        t.onLoaded(1, web)
        t.invalidate()
        assertTrue(t.needsLoad(1))
        assertFalse(t.needsReset(1))
    }

    @Test
    fun aBusyRadioIsNotRestartedAndDoesNotCountAsFailed() {
        val t = PresetTracker(maxAttempts = 2, maxBusy = 10)
        assertTrue(t.needsReset(1))
        repeat(5) {
            t.onBusy(1)
            assertTrue(t.isWaiting(1))
            assertFalse(t.needsReset(1))
            assertTrue(t.needsLoad(1))
        }
        assertEquals(web, t.onLoaded(1, web))
        assertFalse(t.isWaiting(1))
        assertTrue(t.needsLoad(1))
        t.onLoaded(1, web)
        assertFalse(t.needsLoad(1))
        assertFalse(t.unread)
    }

    @Test
    fun aRadioThatStaysBusyIsUnreadRatherThanWithoutFavorites() {
        val t = PresetTracker(maxBusy = 3)
        repeat(3) { t.onBusy(1) }
        assertFalse(t.needsLoad(1))
        assertTrue(t.unread)
        t.invalidate()
        assertTrue(t.needsLoad(1))
        assertFalse(t.unread)
        // Favorites that are already known stay valid
        t.onLoaded(1, web)
        repeat(3) { t.onBusy(1) }
        assertFalse(t.unread)
    }

    @Test
    fun anotherSourceAnEditOrARealFailureRestartsTheMenu() {
        val t = PresetTracker()
        t.onLoaded(4, dab)
        t.onBusy(1)
        assertFalse(t.isWaiting(4))
        assertTrue(t.needsReset(4))
        // the list of the previous source is still recognised after waiting
        assertNull(t.onLoaded(1, dab))
        t.onBusy(1)
        t.invalidate()
        assertTrue(t.isWaiting(1))
        t.invalidate(rebuild = true)
        assertTrue(t.needsReset(1))
        t.onBusy(1)
        t.onLoaded(1, null)
        assertTrue(t.needsReset(1))
        t.onBusy(1)
        t.reset()
        assertTrue(t.needsReset(1))
    }
}
