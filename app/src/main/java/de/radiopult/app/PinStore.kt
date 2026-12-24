package de.radiopult.app

import android.content.Context

/** The PINs of known radios, in a file of their own that is left out of backups (`res/xml/backup_rules.xml`). */
internal class PinStore(context: Context) {
    private val pins = context.getSharedPreferences("pins", Context.MODE_PRIVATE)

    init {
        // Up to 1.7.1 they were saved with the other settings, which Android backs up
        val settings = context.getSharedPreferences("radiopult", Context.MODE_PRIVATE)
        val old = settings.all.filterKeys { it.startsWith(OLD_PREFIX) }
        if (old.isNotEmpty()) {
            val moved = pins.edit().apply {
                old.forEach { (key, pin) ->
                    val host = key.removePrefix(OLD_PREFIX)
                    if (pin is String && !pins.contains(host)) putString(host, pin)
                }
            }.commit()
            if (moved) settings.edit().apply { old.keys.forEach { remove(it) } }.apply()
        }
    }

    operator fun get(host: String): String? = pins.getString(host, null)

    operator fun set(host: String, pin: String) = pins.edit().putString(host, pin).apply()

    private companion object {
        const val OLD_PREFIX = "pin_"
    }
}
