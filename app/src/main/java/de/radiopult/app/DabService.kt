package de.radiopult.app

import de.radiopult.app.fsapi.Nodes
import org.xmlpull.v1.XmlPullParser

/** The broadcast identity of a DAB station. Unlike its 16-character label, it is never abbreviated. */
data class DabService(val ecc: Int, val ensemble: Int, val service: Int, val component: Int) {
    /** Country code used by RadioDNS: first digit of the service ID, then the extended country code. */
    private val country = "%x%02x".format(service shr 12, ecc)
    private val ids = listOf(ensemble, service).map { "%04x".format(it) }

    internal val domain get() = "%x.%s.%s.%s.dab.radiodns.org".format(component, ids[1], ids[0], country)
    internal val bearer get() = "dab:%s.%s.%s.%x".format(country, ids[0], ids[1], component)
}

internal val DAB_NODES = listOf(Nodes.DAB_ECC, Nodes.DAB_ENSEMBLE, Nodes.DAB_SERVICE, Nodes.DAB_COMPONENT)

/** Missing or implausible values mean unknown. Zero is a valid component. */
internal fun dabService(values: Map<String, String>): DabService? {
    fun read(node: String, range: IntRange) = values[node]?.trim()?.toLongOrNull()?.takeIf { it in range }?.toInt()
    return DabService(
        ecc = read(Nodes.DAB_ECC, 1..0xFF) ?: return null,
        ensemble = read(Nodes.DAB_ENSEMBLE, 1..0xFFFF) ?: return null,
        service = read(Nodes.DAB_SERVICE, 0x1000..0xFFFF) ?: return null,
        component = read(Nodes.DAB_COMPONENT, 0..0xF) ?: return null,
    )
}

/**
 * Right after a station change the radio may already report the new name but still the old IDs.
 * Accept IDs only when two reads agree and they differ from those of the previous station.
 * If they never change, only the name did, and the IDs are right after all.
 */
internal class DabTracker(private val maxAttempts: Int = 5) {
    private var station: String? = null
    private var candidate: DabService? = null
    private var previous: DabService? = null
    private var attempts = 0
    private var confirmed = false

    val current get() = candidate.takeIf { confirmed }

    /** [station] identifies source and name. False once the IDs are known or the radio does not report them. */
    fun needsRead(station: String): Boolean {
        if (station != this.station) {
            previous = candidate ?: previous
            this.station = station
            candidate = null
            attempts = 0
            confirmed = false
        }
        return !confirmed && attempts < maxAttempts
    }

    fun onRead(service: DabService?) {
        attempts++
        val renamed = attempts >= maxAttempts && candidate == null
        val fresh = service?.takeIf { it != previous || renamed }
        confirmed = fresh != null && (fresh == candidate || fresh == previous)
        candidate = fresh
    }

    fun reset() {
        station = null
        candidate = null
        previous = null
        attempts = 0
        confirmed = false
    }
}

private class SpiLogo(val url: String, val size: Int)

/** A DAB station in a broadcaster's service list. [label] is its name of at most 16 characters, as sent over DAB. */
internal data class BroadcasterStation(val label: String, val name: String, val bearers: Set<String>, val logo: String)

/** DAB stations with a usable square logo in a RadioDNS service list. */
internal fun broadcasterStations(p: XmlPullParser): List<BroadcasterStation> = buildList {
    val logos = mutableListOf<SpiLogo>()
    val bearers = mutableSetOf<String>()
    var label = ""
    var name = ""
    var text = ""
    while (true) when (p.next()) {
        XmlPullParser.END_DOCUMENT -> return@buildList
        XmlPullParser.TEXT -> text += p.text.orEmpty()
        XmlPullParser.START_TAG -> {
            text = ""
            when (p.name.substringAfterLast(':')) {
                "service" -> {
                    logos.clear()
                    bearers.clear()
                    label = ""
                    name = ""
                }
                "bearer" -> p.getAttributeValue(null, "id")?.trim()?.lowercase()?.takeIf { it.startsWith("dab:") }?.let(bearers::add)
                "multimedia" -> {
                    val url = p.getAttributeValue(null, "url")?.trim()?.let(::secureUrl)
                    val width = p.getAttributeValue(null, "width")?.toIntOrNull() ?: 0
                    val height = p.getAttributeValue(null, "height")?.toIntOrNull() ?: 0
                    if (url != null && logoHost(url) != null && width == height && width in 64..2000 &&
                        !url.substringBefore('?').endsWith(".svg", true)) logos += SpiLogo(url, width)
                }
            }
        }
        XmlPullParser.END_TAG -> when (p.name.substringAfterLast(':')) {
            "mediumName" -> if (label.isEmpty()) label = text.trim()
            "longName" -> if (name.isEmpty()) name = text.trim()
            "service" -> {
                // Large enough for the player without fetching a poster
                val best = logos.filter { it.size >= 256 }.minByOrNull { it.size } ?: logos.maxByOrNull { it.size }
                if (best != null && bearers.isNotEmpty()) add(BroadcasterStation(label, name, bearers.toSet(), best.url))
            }
        }
    }
}

/** The stations of several broadcasters, one list each, prepared for looking up DAB labels. */
internal class BroadcasterIndex(lists: List<List<BroadcasterStation>> = emptyList()) {
    private class Entry(val station: BroadcasterStation) {
        val names = listOf(station.label, station.name).map(::StationName)
    }

    private val entries = lists.flatten().map(::Entry)
    private val labels = lists.map { list -> list.groupBy { stationMatchKey(it.label) } }
    private val names = lists.map { list -> list.groupBy { stationMatchKey(it.name) } }

    /**
     * Find a station by its DAB label. One broadcaster may use the same label for several regions, with the same
     * brand. The same label at different broadcasters is ambiguous.
     */
    fun byName(name: String): BroadcasterStation? {
        if (stationMatchKey(name).isEmpty()) return null
        // On air "LBC" and "Magic" are often listed as "LBC UK" and "Magic Radio"
        for (variant in listOf(name, "$name UK", "$name Radio")) {
            val key = stationMatchKey(variant)
            for (index in listOf(labels, names)) {
                val hits = index.mapNotNull { it[key]?.first() }
                if (hits.isNotEmpty()) return hits.singleOrNull()
            }
        }
        return similar(name)
    }

    /** Full name for a shortened DAB label. A label shared by several regions does not reveal which one is meant. */
    fun displayName(name: String): String {
        val key = stationMatchKey(name)
        if (key.isEmpty()) return name
        val exact = (labels + names).flatMap { it[key].orEmpty() }.map { it.name }.distinct()
        val full = if (exact.isNotEmpty()) exact.singleOrNull() else similar(name)?.name
        // "Capital Birmingham" only adds a region to "Capital", which need not be the one on air
        val extended = full != null && stationMatchKey(full).let { it != key && it.startsWith(key) }
        return full?.takeIf { it.isNotBlank() && !extended } ?: readableLabel(name)
    }

    private fun similar(name: String): BroadcasterStation? {
        val target = StationName(name)
        val hits = entries.filter { entry -> entry.names.any { target.match(it) != StationMatch.NONE } }.map { it.station }
        return hits.takeIf { all -> all.distinctBy { stationMatchKey(it.name) }.size == 1 }?.first()
    }
}
