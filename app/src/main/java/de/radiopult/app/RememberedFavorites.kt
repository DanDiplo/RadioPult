package de.radiopult.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The last known favorites of each source, so that they can be shown while the radio plays another one. The radio only
 * lists the favorites of its current source. Stream addresses may be personal, so this file is left out of backups
 * (`res/xml/backup_rules.xml`).
 */
internal class RememberedFavorites(context: Context) {
    private val prefs = context.getSharedPreferences("favorites", Context.MODE_PRIVATE)

    operator fun get(host: String): Map<Int, List<Preset>> = decodeFavorites(prefs.getString(host, null))

    operator fun set(host: String, favorites: Map<Int, List<Preset>>) =
        prefs.edit().putString(host, encodeFavorites(favorites)).apply()

    fun forget(host: String) = prefs.edit().remove(host).apply()
}

/** [favorites] by key of the source. Free slots are left out. */
internal fun encodeFavorites(favorites: Map<Int, List<Preset>>): String = JSONObject().apply {
    favorites.forEach { (mode, presets) ->
        put(
            mode.toString(),
            JSONArray().apply {
                presets.filterNot { it.empty }.forEach {
                    put(JSONObject().put("key", it.key).put("name", it.name).put("type", it.type).put("url", it.url))
                }
            },
        )
    }
}.toString()

internal fun decodeFavorites(text: String?): Map<Int, List<Preset>> {
    if (text == null) return emptyMap()
    return try {
        val json = JSONObject(text)
        buildMap {
            for (name in json.keys()) {
                val mode = name.toIntOrNull() ?: continue
                val list = json.optJSONArray(name) ?: continue
                put(
                    mode,
                    (0 until list.length()).mapNotNull(list::optJSONObject)
                        .map { Preset(it.optInt("key", -1), it.optString("name"), it.optString("type"), it.optString("url")) }
                        .filter { it.key >= 0 && !it.empty },
                )
            }
        }
    } catch (ignored: JSONException) {
        emptyMap()
    }
}

/**
 * The slot that holds [remembered] in the list just read from the radio. It may have been moved since. Null if it is
 * gone or no longer unique, as playing another station would be worse than playing none.
 */
internal fun List<Preset>.find(remembered: Preset): Preset? {
    val same = filter { it.key >= 0 && !it.empty && it.name == remembered.name && it.url == remembered.url }
    return same.singleOrNull { it.key == remembered.key } ?: same.singleOrNull()
}
