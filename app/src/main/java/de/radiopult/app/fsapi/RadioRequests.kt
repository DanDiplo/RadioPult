package de.radiopult.app.fsapi

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The media service and the screen have separate clients, but share the receiver's HTTP server.
 * Count waiters too, so cancellation cannot create a second lock while a request is in flight.
 */
internal object RadioRequests {
    private class Queue {
        val mutex = Mutex()
        var users = 0
    }

    private val queues = mutableMapOf<String, Queue>()

    suspend fun <T> run(host: String, request: suspend () -> T): T {
        val key = host.lowercase()
        val queue = synchronized(queues) { queues.getOrPut(key) { Queue() }.also { it.users++ } }
        try {
            return queue.mutex.withLock { request() }
        } finally {
            synchronized(queues) {
                if (--queue.users == 0) queues.remove(key)
            }
        }
    }
}

/** Keep the first retry quick. Give an unresponsive radio increasingly long quiet periods. */
internal fun pollPauseMs(failures: Int, normal: Long): Long = when (failures) {
    0, 1, 2 -> normal
    3 -> 5_000L
    4 -> 10_000L
    else -> 20_000L
}
