package de.radiopult.app

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationTest {
    private val folders = listOf(NavItem(0, "Jazz", 0), NavItem(1, "Rock", 0))
    private val parent = BrowseUi(path = listOf("Genres"), radioDepth = 1, items = folders)
    private val childPath = parent.path + "Jazz"
    private val child = parent.copy(radioDepth = 2, items = listOf(NavItem(0, "Jazz", 1)))

    @Test fun repeatedParentStopsAfterOneRecheckWithoutGrowingThePath() = runBlocking {
        var reads = 0
        var pauses = 0
        val log = mutableListOf<String>()
        val result = readDirectory(parent, childPath, pause = { pauses++ }, report = { log += it }) {
            reads++
            parent
        }
        assertNull(result)
        assertEquals(2, reads)
        assertEquals(1, pauses)
        assertEquals(listOf("Genres"), parent.path)
        assertTrue(log.all { "repeated=true" in it && "Jazz" !in it })
    }

    @Test fun transientParentIsReplacedByConfirmedChild() = runBlocking {
        val responses = ArrayDeque(listOf(parent, child))
        val result = readDirectory(parent, childPath, pause = {}) { responses.removeFirst() }
        assertEquals(child.copy(path = childPath), result)
        assertTrue(responses.isEmpty())
    }

    @Test fun sameNameWithDifferentEntriesIsValidEvenWithoutDepth() = runBlocking {
        val before = parent.copy(radioDepth = null)
        val changed = before.copy(items = folders + NavItem(2, "Jazz FM", 1))
        val result = readDirectory(before, childPath, pause = { error("unexpected retry") }) { changed }
        assertEquals(childPath, result?.path)
        assertEquals(changed.items, result?.items)
    }

    @Test fun detectsAnOldFirstBlockAfterLoadMoreEvenOnRadiosWithoutDepth() = runBlocking {
        val before = parent.copy(radioDepth = null, items = folders + NavItem(2, "Classical", 0))
        assertNull(readDirectory(before, childPath, pause = {}) { before.copy(items = folders, next = 1) })
    }

    @Test fun aReportedMoveInTheOppositeDirectionCannotChangeThePath() = runBlocking {
        assertNull(readDirectory(parent, emptyList(), pause = {}) { child })
    }

    @Test fun backAlsoChecksForStaleListsButRefreshCanReturnTheSameList() = runBlocking {
        assertNull(readDirectory(parent, emptyList(), pause = {}) { parent })
        assertEquals(parent, readDirectory(parent, parent.path, pause = { error("unexpected retry") }) { parent })
        val nested = child.copy(path = childPath)
        assertEquals(parent, readDirectory(nested, parent.path) { parent })
    }

    // Recorded from a Majority Quadriga: Discover, Genre, Rock, Alt-Indie Rock, Genre, Rock
    private fun filters(genre: String) = listOf("Origin: Worldwide", "Genre: $genre",
        "Language: All Languages", "Show stations (2589)").mapIndexed { i, name -> NavItem(i, name, 0) }
    private val genrePath = listOf("Discover", "Genre: All Genres", "Rock", "Alt-Indie Rock")
    private val picker = BrowseUi(path = genrePath + listOf("Genre: Alt-Indie Rock", "Rock"), radioDepth = 6, items = folders)
    private val filterPage = BrowseUi(radioDepth = 4, items = filters("Alt-Indie Rock"))

    @Test fun choosingAFilterReturnsToTheFilterPage() = runBlocking {
        var reads = 0
        val result = readDirectory(picker, picker.path + "Alt-Indie Rock", pause = {}) { reads++; filterPage }
        assertEquals(2, reads)
        assertEquals(filterPage.copy(path = genrePath), result)
    }

    @Test fun returningToTheFirstFilterPageKeepsItsName() = runBlocking {
        val genres = picker.copy(path = genrePath.take(2), radioDepth = 2)
        val discover = filterPage.copy(radioDepth = 1, items = filters("All Genres").dropLast(1))
        val result = readDirectory(genres, genres.path + "All Genres", pause = {}) { discover }
        assertEquals(listOf("Discover"), result?.path)
    }

    @Test fun aNewFilterOpensADeeperPage() = runBlocking {
        val grunge = filterPage.copy(radioDepth = 7, items = filters("Grunge"))
        val result = readDirectory(picker, picker.path + "Grunge", pause = { error("unexpected retry") }) { grunge }
        assertEquals(picker.path + "Grunge", result?.path)
    }

    @Test fun aJumpBackIsOnlyAcceptedWhenTwoReadsAgree() = runBlocking {
        val lists = ArrayDeque(listOf(filterPage, filterPage.copy(items = filters("Grunge"))))
        assertNull(readDirectory(picker, picker.path + "Grunge", pause = {}) { lists.removeFirst() })
        val depths = ArrayDeque(listOf(filterPage, filterPage.copy(radioDepth = 3)))
        assertNull(readDirectory(picker, picker.path + "Grunge", pause = {}) { depths.removeFirst() })
        val late = ArrayDeque(listOf(filterPage, filterPage.copy(radioDepth = 7)))
        assertEquals(picker.path + "Grunge", readDirectory(picker, picker.path + "Grunge", pause = {}) { late.removeFirst() }?.path)
    }

    @Test fun aReceiverThatStartsAgainAtTheTopHasAnEmptyPath() = runBlocking {
        assertEquals(emptyList<String>(), readDirectory(parent, childPath, pause = {}) { child.copy(radioDepth = 0) }?.path)
    }

    @Test fun onlyAWholePageOfFiltersIsAFilterPage() {
        assertTrue(isFilterPage(filters("Rock")))
        assertTrue(isFilterPage(listOf(NavItem(0, "Genre : Rock", 0), NavItem(1, "Sender anzeigen (2.589)", 0))))
        assertFalse(isFilterPage(emptyList()))
        assertEquals("Show stations (2589)", stationsEntry(filters("Rock"))?.name)
        // The first page of the search has no matches to show yet
        assertTrue(isFilterPage(filters("Rock").dropLast(1)))
        assertNull(stationsEntry(filters("Rock").dropLast(1)))
        assertFalse(isFilterPage(filters("Rock").take(1)))
        assertFalse(isFilterPage(filters("Rock").takeLast(1)))
        assertFalse(isFilterPage(listOf(NavItem(0, "Everything in: Rock", 0), NavItem(1, "Grunge", 0), NavItem(2, "Punk (12)", 0))))
        assertFalse(isFilterPage(filters("Rock").map { it.copy(type = 1) }))
    }

    @Test fun busyMenuTimesOutWithoutTreatingLastListAsReady() = runBlocking {
        var time = 0L
        val delays = mutableListOf<Long>()
        val ready = waitForMenu(3000, { time }, { delays += it; time += it }) { "0" }
        assertFalse(ready)
        assertEquals(listOf(300L, 600L, 1000L, 1000L, 100L), delays)
        assertEquals(3000L, time)
    }

    @Test fun menuCanBecomeReadyAndStatusIsOptional() = runBlocking {
        var time = 0L
        assertTrue(waitForMenu(3000, { time }, { time += it }) { if (time == 0L) "0" else "1" })
        assertEquals(300L, time)
        assertTrue(waitForMenu(3000, { time }, { error("missing node") }) { null })
    }

    @Test fun readyAtTheTopLevelIsReady() = runBlocking {
        for (status in listOf("1", "4", " 4\n")) {
            assertTrue(waitForMenu(3000, { 0L }, { error("unexpected wait") }) { status })
        }
    }

    @Test fun aFailedMenuStopsAtOnceEvenAfterWaiting() = runBlocking {
        for (failure in listOf("2", "3")) {
            var reads = 0
            assertFalse(waitForMenu(3000, { 0L }, { error("unexpected wait") }) { reads++; failure })
            assertEquals(1, reads)
            var time = 0L
            assertFalse(waitForMenu(3000, { time }, { time += it }) { if (time == 0L) "0" else failure })
            assertEquals(300L, time)
        }
    }

    @Test fun anUnknownStatusIsNeitherReadyNorFailed() = runBlocking {
        var time = 0L
        assertFalse(waitForMenu(3000, { time }, { time += it }) { "9" })
        assertEquals(3000L, time)
        assertFalse(menuFailed("9"))
        assertFalse(menuReady(null))
    }
}
