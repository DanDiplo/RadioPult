package de.radiopult.app.fsapi

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ReadPagesTest {
    private fun page(keys: Iterable<Int>, end: Boolean = false, status: String = "FS_OK") =
        FsResponse(status, null, keys.map { FsItem(it, emptyMap()) }, end)

    /** A radio with [size] entries and 50 per page. */
    private fun radio(size: Int): suspend (Int) -> FsResponse = { start ->
        val keys = (start + 1 until size).take(50)
        if (keys.isEmpty()) page(keys, status = "FS_LIST_END") else page(keys, end = keys.last() == size - 1)
    }

    @Test fun longDirectoriesContinueWhereTheyStopped() = runBlocking {
        val first = readPages(fetch = radio(1001))
        assertEquals((0..999).toList(), first.items.map { it.key })
        assertEquals(999, first.next)
        val rest = readPages(start = first.next!!, fetch = radio(1001))
        assertEquals(listOf(1000), rest.items.map { it.key })
        assertNull(rest.next)
        assertFalse(rest.stuck)
    }

    @Test fun stationBrowserPausesAfterFourPagesAndLoadMoreResumes() = runBlocking {
        var requests = 0
        val fetch = radio(201)
        val limit = pageLimit(Nodes.NAV_LIST)
        val first = readPages(maxPages = limit) { requests++; fetch(it) }
        assertEquals(4, requests)
        assertEquals((0..199).toList(), first.items.map { it.key })
        val next = readPages(start = first.next!!, maxPages = limit, fetch = fetch)
        assertEquals(listOf(200), next.items.map { it.key })
        assertNull(next.next)
        assertEquals(20, pageLimit(Nodes.PRESETS))
    }

    @Test fun shortAndEmptyListsAreComplete() = runBlocking {
        assertEquals(FsList(emptyList()), readPages(fetch = radio(0)))
        for (size in listOf(1, 50, 51, 120)) {
            val list = readPages(fetch = radio(size))
            assertEquals(size, list.items.size)
            assertTrue(list.next == null && !list.stuck)
        }
    }

    @Test fun finalStatusRetainsAnyItemsInThatResponse() = runBlocking {
        val list = readPages(known = emptySet()) { cursor ->
            if (cursor < 0) page(0..49) else page(50..57, status = "FS_LIST_END")
        }
        assertEquals((0..57).toList(), list.items.map { it.key })
        assertNull(list.next)
    }

    @Test fun loadMoreRejectsOldOrOverlappingPagesEvenWithEndMarker() = runBlocking {
        for (range in listOf(0..49, 50..99, 99..148)) {
            val next = readPages(start = 99, known = (0..99).toSet()) { page(range, end = true) }
            assertEquals(FsList(emptyList(), stuck = true), next)
        }
    }

    @Test fun listsSortedByNameHaveKeysInAnyOrder() = runBlocking {
        // The Quadriga ends the first pages of its DAB list with the keys 209 and 202
        val keys = (0..229).map { (it * 137 + 209) % 230 }
        val fetch: suspend (Int) -> FsResponse = { start ->
            val from = if (start < 0) 0 else keys.indexOf(start) + 1
            page(keys.drop(from).take(50), end = from + 50 >= keys.size)
        }
        val first = readPages(maxPages = 4, known = emptySet(), fetch = fetch)
        assertEquals(keys.take(200), first.items.map { it.key })
        assertFalse(first.stuck)
        val rest = readPages(start = first.next!!, known = keys.take(200).toSet(), fetch = fetch)
        assertEquals(keys.drop(200), rest.items.map { it.key })
        assertTrue(rest.next == null && !rest.stuck)
    }

    @Test fun repeatedPageEndsWithoutDuplicates() = runBlocking {
        var requests = 0
        val list = readPages { requests++; page(0..49) }
        assertEquals(50, list.items.size)
        assertEquals(2, requests)
        assertTrue(list.stuck)
        // Two pages that alternate
        val loop = readPages { start -> if (start == 9) page(10..19) else page(0..9) }
        assertEquals(20, loop.items.size)
        assertTrue(loop.stuck)
    }

    @Test fun pagesWithoutKeysCannotContinue() = runBlocking {
        val list = readPages { page(listOf(-1, -1)) }
        assertEquals(2, list.items.size)
        assertTrue(list.stuck)
        // The last usable key is enough to go on
        val mixed = readPages { start -> if (start == -1) page(listOf(0, 1, -1)) else page(listOf(2), end = true) }
        assertEquals(listOf(0, 1, -1, 2), mixed.items.map { it.key })
        assertFalse(mixed.stuck)
    }

    @Test fun failedPageCanBeTriedAgain() = runBlocking {
        val broken: suspend (Int) -> FsResponse = { if (it < 49) page(0..49) else page(emptyList(), status = "FS_FAIL") }
        assertEquals(49, readPages(fetch = broken).next)
        assertEquals(FsList(emptyList(), next = 49), readPages(start = 49, fetch = broken))
        assertEquals(FsList(emptyList()), readPages { page(emptyList(), status = "FS_FAIL") })
        assertTrue(runCatching { readPages(strict = true, fetch = broken) }.exceptionOrNull() is IOException)
    }
}
