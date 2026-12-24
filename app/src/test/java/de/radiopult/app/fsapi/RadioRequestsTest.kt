package de.radiopult.app.fsapi

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class RadioRequestsTest {
    @Test fun requestsShareOneQueuePerRadioAndCancelledWaitersLeaveItIntact() = runBlocking {
        withTimeout(3000) {
            val release = CompletableDeferred<Unit>()
            val events = mutableListOf<String>()
            val screen = launch(start = CoroutineStart.UNDISPATCHED) {
                RadioRequests.run("Radio") {
                    events += "screen"
                    release.await()
                    events += "done"
                }
            }
            val cancelled = launch(start = CoroutineStart.UNDISPATCHED) {
                RadioRequests.run("radio") { events += "cancelled" }
            }
            cancelled.cancelAndJoin()
            val service = launch(start = CoroutineStart.UNDISPATCHED) {
                RadioRequests.run("radio") { events += "service" }
            }
            RadioRequests.run("other") { events += "other" }
            assertEquals(listOf("screen", "other"), events)
            release.complete(Unit)
            screen.join()
            service.join()
            assertEquals(listOf("screen", "other", "done", "service"), events)
        }
    }

    @Test fun aFailedRequestReleasesTheRadio() = runBlocking {
        val failure = runCatching { RadioRequests.run("a") { throw IOException() } }
        assertTrue(failure.exceptionOrNull() is IOException)
        assertTrue(withTimeout(3000) { RadioRequests.run("a") { true } })
    }

    @Test fun busyResponsesDoNotDisableBatching() {
        for (code in listOf(400, 404, 405, 501)) assertTrue(batchUnsupported(code))
        for (code in listOf(403, 408, 429, 500, 502, 503, 504)) assertFalse(batchUnsupported(code))
        for (code in listOf(408, 429, 500, 502, 503, 504)) assertTrue(RadioHttpException(code).transient)
        assertFalse(RadioHttpException(400).transient)
    }

    @Test fun repeatedFailuresSlowBothPollersAndSuccessRestoresTheirInterval() {
        for (normal in listOf(2500L, 3000L)) {
            assertEquals(
                listOf(normal, 5000L, 10000L, 20000L, 20000L, normal),
                listOf(2, 3, 4, 5, 99, 0).map { pollPauseMs(it, normal) },
            )
        }
    }
}
