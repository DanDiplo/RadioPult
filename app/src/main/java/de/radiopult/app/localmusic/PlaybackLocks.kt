package de.radiopult.app.localmusic

import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager

/** Keeps the phone awake and its Wi-Fi responsive while the radio fetches music from it. Not needed when paused. */
internal class PlaybackLocks(context: Context) {
    private val wake = context.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "radiopult:music").apply { setReferenceCounted(false) }

    @Suppress("DEPRECATION") // The replacement only works while the screen is on
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "radiopult:music").apply { setReferenceCounted(false) }

    /** Repeat this while playing. The wake lock ends by itself if that ever stops. */
    fun hold() {
        wake.acquire(TIMEOUT)
        if (!wifi.isHeld) wifi.acquire()
    }

    fun release() {
        if (wake.isHeld) wake.release()
        if (wifi.isHeld) wifi.release()
    }

    private companion object {
        const val TIMEOUT = 2 * 60_000L
    }
}
