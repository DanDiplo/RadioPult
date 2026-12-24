package de.radiopult.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtworkTest {
    @Test fun missingArtworkHasShortInitials() {
        assertEquals("NW", initials("Night Wave"))
        assertEquals("Ö3", initials("Ö3"))
        assertEquals("B6", initials("BBC Radio 6"))
        assertEquals("", initials(" — "))
    }
}
