package de.radiopult.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandGateTest {
    private val gate = CommandGate()

    @Test fun readsThatOverlapACommandAreRejected() {
        val before = gate.version
        assertTrue(gate.accepts(before))
        val token = gate.begin()
        assertFalse(gate.accepts(before))
        // Started between two requests of the same command
        val during = gate.version
        assertFalse(gate.accepts(during))
        assertTrue(gate.end(token))
        assertFalse(gate.accepts(during))
        assertTrue(gate.accepts(gate.version))
    }

    @Test fun onlyTheLastOfSeveralQuickChangesIsReadBack() {
        val first = gate.begin()
        val second = gate.begin()
        assertFalse(gate.isLatest(first))
        assertTrue(gate.isLatest(second))
        assertFalse(gate.end(first))
        assertFalse(gate.accepts(gate.version))
        assertTrue(gate.end(second))
    }

    @Test fun commandsOfThePreviousRadioNoLongerCount() {
        val old = gate.begin()
        val read = gate.version
        gate.reset()
        assertFalse(gate.accepts(read))
        assertFalse(gate.isLatest(old))
        val current = gate.begin()
        assertFalse(gate.end(old))
        assertFalse(gate.accepts(gate.version))
        assertTrue(gate.end(current))
        assertTrue(gate.accepts(gate.version))
    }
}
