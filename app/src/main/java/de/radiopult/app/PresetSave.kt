package de.radiopult.app

import de.radiopult.app.fsapi.FsApiException

/**
 * Decides when a station chosen from the list can be saved. The radio saves what is playing, but
 * shows the new name while it is still buffering. A save at that point is accepted and then lost.
 */
internal class StationStart(private val name: String, private val before: String) {
    private var restarted = false
    private var playing = 0

    /** One reading, [elapsed] ms after the station was chosen. [status] is null if the radio does not report it. */
    fun ready(elapsed: Long, shown: String, status: Int?): Boolean {
        if (status == BUFFERING) restarted = true
        // The shown name may differ from the list entry, and may not change if the station was already on
        val switched = shown.equals(name, ignoreCase = true) || (shown.isNotEmpty() && shown != before) || restarted
        // The status can still be that of the previous station at first
        playing = if (switched && elapsed >= SETTLE_MS && (status == null || status == PLAYING)) playing + 1 else 0
        return playing >= 2
    }

    private companion object {
        const val BUFFERING = 1
        const val PLAYING = 2
        const val SETTLE_MS = 1500L
    }
}

/** The radio accepted a save, but its list does not show it. It may still have worked. */
internal class PresetUnconfirmedException(slot: Int) : FsApiException(R.string.error_favorite_unconfirmed, slot)

/** Whether [now], read after saving, shows that the station [name] replaced the content of the slot [before]. */
internal fun savedTo(before: Preset, now: Preset, name: String): Boolean =
    !now.empty && (now.name != before.name || now.url != before.url || now.name.equals(name.trim(), ignoreCase = true))
