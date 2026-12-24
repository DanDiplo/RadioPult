package de.radiopult.app.fsapi

import java.io.File
import java.io.IOException

/**
 * Condenses the log for the saved copy. An open app sends about two requests a second, so routine
 * ones are only summarised once a minute. When a radio stops answering, the requests before that
 * are saved in full, while a long outage is only counted so that it cannot push them out.
 */
internal class LogHistory(private val write: (String) -> Unit) {
    private class Radio {
        val times = mutableListOf<Long>()
        val recent = ArrayDeque<String>()
        var since = 0L
        var failures = 0
        var failedSince = 0L
        var noted = 0L
    }

    private val radios = mutableMapOf<String, Radio>()

    fun event(stamp: String, message: String) = write("$stamp $message")

    fun answered(host: String, now: Long, stamp: String, message: String, ms: Long, routine: Boolean) {
        val r = radios.getOrPut(host) { Radio() }
        if (r.failures > 0) {
            write("$stamp $host answers again after ${(now - r.failedSince) / 1000}s and ${r.failures} failed requests")
            r.failures = 0
        }
        if (r.times.isEmpty()) r.since = now
        r.times += ms
        if (routine) {
            r.recent.addLast("$stamp $message")
            if (r.recent.size > RECENT) r.recent.removeFirst()
        } else write("$stamp $message")
        if (now - r.since >= SUMMARY_MS) summarise(r, host, stamp)
    }

    fun failed(host: String, now: Long, stamp: String, message: String) {
        val r = radios.getOrPut(host) { Radio() }
        if (r.failures++ == 0) {
            r.failedSince = now
            summarise(r, host, stamp)
            r.recent.forEach(write)
            r.recent.clear()
        }
        if (r.failures <= FAILURES) {
            write("$stamp $message")
            r.noted = now
        } else if (now - r.noted >= OUTAGE_MS) {
            write("$stamp $host still fails after ${(now - r.failedSince) / 1000}s and ${r.failures} requests")
            r.noted = now
        }
    }

    fun clear() = radios.clear()

    private fun summarise(r: Radio, host: String, stamp: String) {
        if (r.times.isEmpty()) return
        val sorted = r.times.sorted()
        write("$stamp $host: ${sorted.size} requests, typical ${sorted[sorted.size / 2]}ms, slowest ${sorted.last()}ms")
        r.times.clear()
    }

    private companion object {
        const val RECENT = 15
        const val FAILURES = 5
        const val SUMMARY_MS = 60_000L
        const val OUTAGE_MS = 600_000L
    }
}

/**
 * Two files that replace each other, so the size stays limited. Every line starts with a sortable
 * date. A full or broken disk must never disturb the app, so errors only cost log lines.
 */
internal class LogFile(private val dir: File, private val maxBytes: Long = 50_000) {
    private val current = File(dir, "diagnostic.log")
    private val old = File(dir, "diagnostic-old.log")

    fun append(line: String) = quietly {
        if (current.length() >= maxBytes) {
            old.delete()
            current.renameTo(old)
        }
        current.appendText(line.replace('\n', ' ') + "\n")
    }

    fun read(cutoff: String): List<String> =
        listOf(old, current).flatMap { f -> quietly { if (f.exists()) f.readLines() else null }.orEmpty() }.filter { it >= cutoff }

    /** Remove lines from before [cutoff]. */
    fun prune(cutoff: String) = quietly {
        for (f in listOf(old, current)) {
            if (!f.exists()) continue
            val lines = f.readLines()
            val kept = lines.filter { it >= cutoff }
            if (kept.size == lines.size) continue
            val next = File(dir, "diagnostic.tmp")
            next.writeText(kept.joinToString("") { "$it\n" })
            f.delete()
            next.renameTo(f)
        }
    }

    fun clear() {
        old.delete()
        current.delete()
    }

    private fun <T> quietly(block: () -> T): T? = try {
        block()
    } catch (ignored: IOException) {
        null
    }
}
