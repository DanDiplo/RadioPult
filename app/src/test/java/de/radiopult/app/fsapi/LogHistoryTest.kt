package de.radiopult.app.fsapi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LogHistoryTest {
    @get:Rule val folder = TemporaryFolder()

    private val out = mutableListOf<String>()
    private val log = LogHistory { out += it }
    private fun poll(now: Long, ms: Long = 30, host: String = "radio") = log.answered(host, now, "t$now", "GET", ms, routine = true)

    @Test fun routineRequestsAreSummarisedOnceAMinute() {
        for (i in 0L..60L) poll(i * 1000, ms = if (i == 7L) 900 else 30)
        assertEquals(listOf("t60000 radio: 61 requests, typical 30ms, slowest 900ms"), out)
    }

    @Test fun commandsAreSavedAtOnce() {
        log.answered("radio", 0, "t0", "SET nav.state", 40, routine = false)
        log.event("t1", "nav path")
        assertEquals(listOf("t0 SET nav.state", "t1 nav path"), out)
    }

    @Test fun aFailureSavesWhatHappenedBeforeIt() {
        for (i in 0L..19L) poll(i)
        log.failed("radio", 20, "t20", "timeout")
        assertEquals("t20 radio: 20 requests, typical 30ms, slowest 30ms", out.first())
        assertEquals((5..19).map { "t$it GET" }, out.subList(1, 16))
        assertEquals("t20 timeout", out.last())
    }

    @Test fun aLongOutageIsCountedUntilTheRadioAnswers() {
        for (i in 0L until 720L) log.failed("radio", i * 10_000, "t$i", "timeout") // two hours
        assertEquals(5, out.count { it.endsWith("timeout") })
        assertTrue(out.size < 20)
        assertTrue(out.last(), "still fails" in out.last())
        poll(7_200_000)
        assertEquals("t7200000 radio answers again after 7200s and 720 failed requests", out.last())
    }

    @Test fun radiosAreFollowedSeparately() {
        log.failed("a", 0, "t0", "timeout")
        poll(1, host = "b")
        assertFalse(out.any { "answers again" in it })
    }

    @Test fun theSavedLogSurvivesARestartAndStaysSmall() {
        val first = LogFile(folder.root, maxBytes = 1000)
        repeat(500) { first.append("2026-12-23 10:00:00.%03d entry".format(it)) }
        assertTrue(folder.root.listFiles()!!.sumOf { it.length() } < 2200)
        val lines = LogFile(folder.root, maxBytes = 1000).read("2026")
        assertTrue(lines.last().endsWith("499 entry"))
        assertEquals(lines.sorted(), lines)
    }

    @Test fun oldLinesAreRemovedAndClearRemovesEverything() {
        val file = LogFile(folder.root)
        file.append("2026-12-21 10:00:00.000 old")
        file.append("2026-12-23 10:00:00.000 new\nline")
        val new = listOf("2026-12-23 10:00:00.000 new line")
        assertEquals(new, file.read("2026-12-22 12:00:00.000"))
        file.prune("2026-12-22 12:00:00.000")
        assertEquals(new, file.read(""))
        file.clear()
        assertEquals(0, folder.root.listFiles()!!.size)
        assertEquals(emptyList<String>(), file.read(""))
    }

    @Test fun sharedTextStartsWithAWholeLine() {
        assertEquals("abc\ndef", lastLines("abc\ndef", 7))
        assertEquals("def", lastLines("abc\ndef", 5))
    }
}
