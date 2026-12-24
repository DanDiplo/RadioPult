package de.radiopult.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RememberedFavoritesTest {

    private val web = listOf(Preset(0, "FluxFM", "AirableRadio", "http://a/1?x=\"ü\""), Preset(3, "radioeins"))
    private val dab = listOf(Preset(0, "SWR3"), Preset(1, "DLF"))

    @Test
    fun favoritesSurviveSavingPerSource() {
        assertEquals(mapOf(0 to web, 4 to dab), decodeFavorites(encodeFavorites(mapOf(0 to web, 4 to dab + Preset(2, "")))))
    }

    @Test
    fun missingOrDamagedDataMeansNoFavorites() {
        assertTrue(decodeFavorites(null).isEmpty())
        assertTrue(decodeFavorites("").isEmpty())
        assertTrue(decodeFavorites("{\"0\":[").isEmpty())
        assertEquals(mapOf(1 to emptyList<Preset>()), decodeFavorites("{\"x\":[],\"0\":5,\"1\":[7,{\"name\":\"no key\"},{\"key\":1}]}"))
    }

    @Test
    fun findsTheSameOrAMovedSlot() {
        assertEquals(dab[1], dab.find(dab[1]))
        assertEquals(Preset(5, "DLF"), listOf(Preset(1, "SWR3"), Preset(5, "DLF")).find(dab[1]))
    }

    @Test
    fun neverPicksAnotherStation() {
        assertNull(listOf(Preset(1, "Other")).find(dab[1]))
        assertNull(listOf(Preset(1, "")).find(dab[1]))
        assertNull(listOf(Preset(0, "FluxFM", "AirableRadio", "http://b/2")).find(web[0]))
        // Moved, but it is unclear which of the two was meant
        assertNull(listOf(Preset(2, "DLF"), Preset(3, "DLF")).find(dab[1]))
        assertEquals(Preset(1, "DLF"), listOf(Preset(1, "DLF"), Preset(3, "DLF")).find(dab[1]))
    }
}
