package de.radiopult.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

private val groupId = Regex("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}")
private val alternates = listOf(
    "live", "concert", "demo", "acoustic", "remix", "instrumental", "karaoke", "cover", "tribute", "session", "unplugged", "video",
)
private val alternateVersion = Regex("""(?i)\b(${alternates.joinToString("|")}|mix|re-recording)\b""")

/** Whole words only: "Alive" does not ask for a live version. */
private fun String.versionWords() = alternateVersion.findAll(this).map { it.value.lowercase() }.toSet()

private fun phrase(text: String) = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

internal fun Song.searchUrl(): String {
    val name = artist.artistName()
    val full = "artist:" + phrase(name)
    val main = name.mainArtist()
    val artists = if (main == name || '/' in name) full else "($full OR artist:${phrase(main)})"
    // Leave out only what musicBrainzGroups rejects anyway. Releases must not be filtered here: that would drop the
    // original recording of every hit that is also on a compilation. Well-known songs have it far down the list.
    val unwanted = (alternates - title.versionWords()).joinToString(" OR ")
    val query = "$artists AND recording:${phrase(title.withoutRelease())} AND status:official AND video:false" +
        if (unwanted.isEmpty()) "" else " AND NOT comment:($unwanted)"
    return "https://musicbrainz.org/ws/2/recording/?fmt=json&limit=100&query=" + URLEncoder.encode(query, "UTF-8")
}

private fun JSONArray.objects() = (0 until length()).mapNotNull { optJSONObject(it) }

private fun JSONObject.creditName() = optString("name").ifBlank { optJSONObject("artist")?.optString("name").orEmpty() }

private fun JSONObject.isVarious(): Boolean {
    val artist = optJSONObject("artist")
    return artist?.optString("id") == "89ad4ac3-39f7-470e-963a-56509c546377" ||
        creditName().equals("Various Artists", true) || artist?.optString("name").equals("Various Artists", true)
}

private fun JSONObject.recordingArtist(song: Song): String? {
    val credits = optJSONArray("artist-credit")?.objects().orEmpty()
    if (credits.isEmpty()) return null
    val full = credits.joinToString("") { it.creditName() + it.optString("joinphrase") }
    // Accept reordered collaborations only when all artists agree.
    if (credits.size > 1 && credits.flatMap { it.creditName().creditKeys() }.sorted() == song.artist.creditKeys()) {
        return song.artist.artistName()
    }
    // Stations often omit a featured artist. Never match on a guest alone.
    val first = credits.first().creditName()
    return if (song.artist.artistName().looseKey() == first.looseKey()) first else full
}

private val originalMix = Regex("""(?i)\boriginal mix\b""")

/** Search results already include releases. Only use group IDs, never URLs from metadata. */
internal fun Song.musicBrainzGroups(data: ByteArray): List<String> {
    val rows = JSONObject(String(data, Charsets.UTF_8)).getJSONArray("recordings")
    val candidates = mutableListOf<AlbumResult>()
    val wanted = title.versionWords()
    for (row in rows.objects()) {
        if (row.optBoolean("video")) continue
        val comment = row.optString("disambiguation").replace(originalMix, "")
        if ((comment.versionWords() - wanted).isNotEmpty()) continue
        val credit = row.recordingArtist(this) ?: continue
        val track = row.optString("title")
        val artists = row.getJSONArray("artist-credit").objects()
        val names = artists.map { it.creditName().looseKey() }
        val ids = artists.mapNotNull { it.optJSONObject("artist")?.optString("id")?.takeIf(String::isNotEmpty) }
        for (release in row.optJSONArray("releases")?.objects().orEmpty()) {
            if (release.optString("status") != "Official") continue
            val group = release.optJSONObject("release-group") ?: continue
            val id = group.optString("id").takeIf(groupId::matches) ?: continue
            val type = group.optString("primary-type")
            if (type != "Album" && type != "Single" && type != "EP") continue
            val secondary = group.optJSONArray("secondary-types")
            if (secondary != null && (0 until secondary.length()).any {
                    val label = secondary.optString(it)
                    label != "Soundtrack" && !(label == "Live" && "live" in wanted)
                }) continue
            val name = group.optString("title").ifBlank { release.optString("title") }
            if (name.isBlank()) continue
            if (type == "Single" && name.withoutRelease().looseKey() != track.withoutRelease().looseKey() && album.isBlank()) continue
            val credits = release.optJSONArray("artist-credit")?.objects().orEmpty()
            if (credits.any { it.isVarious() }) continue
            val related = credits.isEmpty() || credits.any {
                it.optJSONObject("artist")?.optString("id") in ids || it.creditName().looseKey() in names
            }
            candidates += AlbumResult(Song(credit, track, name), id, type == "Album", row.optInt("score"), related, release.optString("date"))
        }
    }
    return coverGroups(candidates)
}
