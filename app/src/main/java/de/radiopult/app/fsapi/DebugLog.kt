package de.radiopult.app.fsapi

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Protokoll der letzten Anfragen an das Radio, zum Teilen aus den Einstellungen
 * (für Fehlerberichte ohne adb). Steht zusätzlich in `adb logcat -s RadioPult`.
 * Nie mit PIN, Passwörtern oder Formulardaten füttern.
 *
 * The latest lines are kept in memory. A condensed copy of the last day is saved on the phone,
 * excluded from backups, so that it survives a force stop.
 */
object DebugLog {
    private const val MAX_LINES = 600
    private const val MAX_RECENT_CHARS = 100_000
    private const val MAX_SAVED_CHARS = 120_000
    private const val KEEP_MS = 24 * 60 * 60 * 1000L

    private val lines = ArrayDeque<String>()
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT)
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "DebugLog").apply { isDaemon = true } }
    private val history = LogHistory { line -> file?.let { f -> writer.execute { f.append(line) } } }
    private var file: LogFile? = null

    /** Start saving. Lines from earlier runs are kept for a day. */
    fun start(context: Context) {
        synchronized(lines) {
            if (file != null) return
            val f = LogFile(context.noBackupFilesDir)
            val cutoff = cutoff()
            file = f
            writer.execute { f.prune(cutoff) }
        }
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        d("app started, RadioPult $version")
    }

    fun d(message: String) = add(message) { history.event(it, message) }

    /** A request that [host] answered. Only [routine] ones are summarised in the saved copy. */
    fun answered(host: String, message: String, ms: Long, routine: Boolean) =
        add(message) { history.answered(host, SystemClock.elapsedRealtime(), it, message, ms, routine) }

    /** A request that got no usable answer from [host]. */
    fun failed(host: String, message: String) =
        add(message) { history.failed(host, SystemClock.elapsedRealtime(), it, message) }

    private fun add(message: String, save: (String) -> Unit) {
        Log.d(LOG_TAG, message)
        synchronized(lines) {
            val now = stamp.format(Date())
            lines.addLast("${now.substring(11)} $message")
            while (lines.size > MAX_LINES) lines.removeFirst()
            save(now)
        }
    }

    /** The saved copy of the last day, then the latest lines in full. Limited to what Android can share as text. */
    fun text(): String {
        val f: LogFile?
        val cutoff: String
        val recent: String
        synchronized(lines) {
            f = file
            cutoff = cutoff()
            recent = lines.joinToString("\n")
        }
        // On the writer, so that lines still waiting are included
        val saved = f?.let {
            runCatching { writer.submit<List<String>> { it.read(cutoff) }.get(2, TimeUnit.SECONDS) }.getOrNull()
        }.orEmpty().joinToString("\n")
        return "--- Last 24 hours, condensed ---\n${lastLines(saved, MAX_SAVED_CHARS)}\n\n" +
            "--- Latest requests ---\n${lastLines(recent, MAX_RECENT_CHARS)}"
    }

    fun clear() = synchronized(lines) {
        lines.clear()
        history.clear()
        file?.let { f -> writer.execute { f.clear() } }
        Unit
    }

    private fun cutoff() = stamp.format(Date(System.currentTimeMillis() - KEEP_MS))
}

/** The end of [text], starting with a whole line. */
internal fun lastLines(text: String, max: Int): String =
    if (text.length <= max) text else text.takeLast(max).substringAfter('\n')
