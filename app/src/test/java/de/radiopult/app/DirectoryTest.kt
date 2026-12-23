package de.radiopult.app

import de.radiopult.app.fsapi.FsItem
import de.radiopult.app.fsapi.FsList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectoryTest {
    private fun page(keys: IntRange, next: Int? = null) =
        FsList(keys.map { FsItem(it, mapOf("name" to "Station $it")) }, next)

    @Test fun earlyEndOffersAManualContinuationFromTheLastKey() {
        val first = BrowseUi().withPage(page(10..59), append = false, total = 82)
        assertEquals(59, first.next)
        assertEquals(82, first.reportedTotal)
        assertFalse(first.stuck)
        val rest = first.withPage(page(60..91), append = true, total = first.reportedTotal)
        assertEquals((10..91).toList(), rest.items.map { it.key })
        assertNull(rest.next)
        assertFalse(rest.stuck)
    }

    @Test fun anEmptyOrRepeatedContinuationCannotLoop() {
        val first = BrowseUi().withPage(page(0..49), append = false, total = 750)
        for (page in listOf(FsList(emptyList()), FsList(emptyList(), stuck = true))) {
            val end = first.withPage(page, append = true, total = first.reportedTotal)
            assertEquals(first.items, end.items)
            assertNull(end.next)
            assertTrue(end.stuck)
        }
    }

    @Test fun noExtraReadsForUnknownCountsAndNoTruncationForStaleCounts() {
        for (count in listOf(null, -1, 0, 10)) {
            val result = BrowseUi().withPage(page(0..49), append = false, total = count)
            assertNull(result.reportedTotal)
            assertNull(result.next)
            assertFalse(result.stuck)
            assertEquals(49, result.withPage(page(0..49, next = 49), append = false, total = count).next)
        }
    }

    @Test fun unnamedRowsDoNotCauseAnotherPageRequest() {
        val list = FsList(page(0..48).items + FsItem(49, emptyMap()))
        val result = BrowseUi().withPage(list, append = false, total = 50)
        assertEquals(49, result.items.size)
        assertEquals(50, result.receivedCount)
        assertNull(result.next)
    }

    @Test fun previewsExpireAreReadOnlyAndUseTheEntireFolderTrail() {
        var now = 0L
        val previews = DirectoryPreviews { now }
        val folder = NavItem(10, "Jazz", 0)
        val key = listOf(NavItem(1, "Genres", 0), folder)
        val list = BrowseUi(folderTrail = key).withPage(page(0..49), append = false, total = 50)
        previews.remember(list)
        assertTrue(previews.get(key)!!.loading)
        assertEquals(list.items, previews.get(key)!!.items)
        assertNull(previews.get(listOf(folder)))
        assertNull(previews.get(key.dropLast(1) + folder.copy(key = 12)))
        now = 120_000L
        assertNull(previews.get(key))
        previews.remember(list)
        previews.clear()
        assertNull(previews.get(key))
    }

    @Test fun previewsAreBoundedAndExcludeFailedLists() {
        val previews = DirectoryPreviews { 0L }
        fun key(i: Int) = listOf(NavItem(i, "Folder", 0))
        val list = BrowseUi().withPage(page(0..4), append = false, total = null)
        repeat(9) { previews.remember(list.copy(folderTrail = key(it))) }
        assertNull(previews.get(key(0)))
        assertEquals(list.items, previews.get(key(8))!!.items)
        previews.remember(list.copy(folderTrail = key(9), error = "failed"))
        assertNull(previews.get(key(9)))
    }
}
