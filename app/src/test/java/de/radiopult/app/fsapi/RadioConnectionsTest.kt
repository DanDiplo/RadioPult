package de.radiopult.app.fsapi

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioConnectionsTest {
    @Test fun anOlderRadioIsReadOneByOneAtOnce() {
        val batch = BatchSupport()
        assertTrue(batch.failed())
        assertFalse(batch.supported)
    }

    @Test fun oneOddReplyDoesNotEndCombinedReads() {
        val batch = BatchSupport()
        batch.succeeded()
        repeat(5) {
            assertFalse(batch.failed())
            assertFalse(batch.failed())
            batch.succeeded()
        }
        assertTrue(batch.supported)
        assertFalse(batch.failed())
        assertFalse(batch.failed())
        assertTrue(batch.failed())
        assertFalse(batch.supported)
    }
}
