package de.radiopult.app.fsapi

import java.net.HttpURLConnection

/**
 * Some radios close the connection after every reply without announcing it. Android then still keeps its own end for
 * reuse, which leaves the radio with a half-closed connection until the next request, or for minutes in the background.
 * The reply does not show this, so ask every radio to close: then Android closes its end as well.
 */
internal fun HttpURLConnection.closeAfterReply() = setRequestProperty("Connection", "close")

/**
 * Whether the radio understands GET_MULTIPLE. Without it, one poll takes about 15 requests instead of two, so a radio
 * that has answered before is only asked one by one after several failures in a row.
 */
internal class BatchSupport(private val maxFailures: Int = 3) {
    @Volatile var supported = true
        private set
    private var worked = false
    private var failures = 0

    @Synchronized fun succeeded() {
        worked = true
        failures = 0
    }

    /** False if this may only be a passing problem, so that the read should fail instead. */
    @Synchronized fun failed(): Boolean {
        if (!worked || ++failures >= maxFailures) supported = false
        return !supported
    }
}
