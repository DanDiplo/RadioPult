package de.radiopult.app

import de.radiopult.app.fsapi.FsItem
import de.radiopult.app.fsapi.FsList
import kotlinx.coroutines.delay

internal fun FsItem.toNavItem(): NavItem? {
    val name = text("name")
    return if (name.isEmpty()) null
    else NavItem(key, name, fields["type"]?.trim()?.toIntOrNull() ?: 1, fields["contextmenu"]?.trim() == "1")
}

/** A folder label may count a whole category. Only numItems describes this level of the menu. */
internal fun BrowseUi.withPage(page: FsList, append: Boolean, total: Int?): BrowseUi {
    val rows = page.items.mapNotNull { it.toNavItem() }
    val received = (if (append) receivedCount else 0) + page.items.size
    val expected = total?.takeIf { it > 0 && it >= received }
    val short = expected != null && received < expected
    // Some receivers mark the first block as the end despite reporting more. Only allow
    // a manual continuation, and stop if the next read is empty, repeats or has no key.
    val last = page.items.lastOrNull { it.key >= 0 }?.key
    val cursor = when {
        page.stuck -> null
        page.next != null -> page.next
        short -> last
        else -> null
    }
    return copy(
        items = if (append) items + rows else rows,
        receivedCount = received,
        reportedTotal = expected,
        next = cursor,
        stuck = page.stuck || (short && cursor == null),
    )
}

private val FILTER = Regex("""[^:\uFF1A]+[:\uFF1A]\s*\S""")
private val STATION_COUNT = Regex("""\(\d[\d.,\s]*\)\s*$""")

/**
 * The station search of some receivers is a page of filters ("Genre: Rock"), usually above an entry
 * that opens the matches ("Show stations (2589)"). All of them are reported as folders, so only the
 * shape of the whole page tells them apart. The wording depends on the language of the radio.
 */
internal fun isFilterPage(items: List<NavItem>): Boolean =
    items.size > 1 && items.all { it.folder } &&
        (if (stationsEntry(items) != null) items.dropLast(1) else items).all { FILTER.containsMatchIn(it.name) }

/** The entry of a filter page that opens the matching stations. */
internal fun stationsEntry(items: List<NavItem>): NavItem? =
    items.lastOrNull()?.takeIf { STATION_COUNT.containsMatchIn(it.name) }

/** Short-lived previews only. The receiver owns the current menu and may reassign its keys. */
internal class DirectoryPreviews(private val now: () -> Long) {
    private data class Entry(val time: Long, val list: BrowseUi)
    private val entries = linkedMapOf<List<NavItem>, Entry>()

    fun remember(list: BrowseUi) {
        val key = list.folderTrail ?: return
        if (list.items.isEmpty() || list.stuck || list.error != null || list.form != null) return
        entries.remove(key)
        entries[key] = Entry(now(), list.copy(loading = true, contextMenu = null))
        if (entries.size > 8) entries.remove(entries.keys.first())
    }

    fun get(key: List<NavItem>): BrowseUi? = entries[key]?.takeIf { now() - it.time < 120_000L }?.list

    fun clear() = entries.clear()
}

internal fun BrowseUi.pageSummary() =
    "items=${items.size} received=$receivedCount total=$reportedTotal next=$next stuck=$stuck"

/** nav.status: 0 waiting, 1 ready, 2 failed, 3 fatal error, 4 ready at the top level. */
internal fun menuReady(status: String?) = status?.trim() in setOf("1", "4")

internal fun menuFailed(status: String?) = status?.trim() in setOf("2", "3")

/**
 * Some receivers omit nav.status. A receiver that explicitly stays busy must not be read as ready,
 * and one that reports a failure is not asked again.
 */
internal suspend fun waitForMenu(
    maxMs: Long,
    now: () -> Long,
    pause: suspend (Long) -> Unit = { delay(it) },
    status: suspend () -> String?,
): Boolean {
    val end = now() + maxMs
    var interval = 300L
    while (now() < end) {
        val current = status()
        if (current == null || menuReady(current)) return true
        if (menuFailed(current)) return false
        val remaining = end - now()
        if (remaining <= 0) break
        pause(minOf(interval, remaining))
        interval = (interval * 2).coerceAtMost(1000L)
    }
    return false
}

/**
 * FS_OK acknowledges the navigate command. The first list can still be the old directory.
 * Only repeat the read. Repeating the command could select an unrelated item in the new folder.
 */
internal suspend fun readDirectory(
    previous: BrowseUi,
    path: List<String>,
    pause: suspend () -> Unit = { delay(500) },
    report: (String) -> Unit = {},
    read: suspend () -> BrowseUi,
): BrowseUi? {
    val direction = path.size.compareTo(previous.path.size)
    var returned: BrowseUi? = null
    repeat(2) { attempt ->
        if (attempt > 0) pause()
        val result = read()
        val from = previous.radioDepth
        val to = result.radioDepth
        // The parent may have extra pages from Load more. Compare the whole returned block,
        // including keys, names and item types. A category name alone is not enough.
        val repeated = result.items.isNotEmpty() && if (result.next == null) {
            result.items == previous.items
        } else {
            previous.items.take(result.items.size) == result.items
        }
        val reversed = from != null && to != null && to.compareTo(from) == -direction && direction != 0
        report("nav path=${previous.path.size}->${path.size} depth=$from->$to ${result.pageSummary()} repeated=$repeated read=${attempt + 1}")
        // Root loads and context-menu refreshes are allowed to show the same entries.
        if (direction == 0 || (!repeated && !reversed)) return result.copy(path = path)
        // Choosing the filters of an earlier page leads back to that page, so its path still applies.
        // Accept it once a second read agrees.
        if (direction > 0 && reversed && !repeated) {
            val before = returned
            if (before != null && before.radioDepth == to && before.items == result.items) {
                return result.copy(path = previous.path.dropLast(from - to))
            }
            returned = result
        }
    }
    return null
}
