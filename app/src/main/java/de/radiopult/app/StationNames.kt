package de.radiopult.app

import java.text.Normalizer

private val bitrate = Regex("""(?i)\s*(?:[\[(]\s*\d+\s*k(?:bps|bit/s)?\s*[\])]|\b\d+\s*k(?:bps|bit/s))$""")
private val separators = Regex("""[\s\p{Z}\p{Pd}_]+""")
private val wordBoundary = Regex("""(?<=\p{L})(?=\d)|(?<=\d)(?=\p{L})|(?<=\p{Ll})(?=\p{Lu})|(?<=\p{Lu})(?=\p{Lu}\p{Ll})""")
private val shortRadio = Regex("""(?i) R (?=\d)""")
private val numberSuffix = Regex("""(?<=\d) (?=\p{L})""")
private val numberedService = Regex("""^(.+?) (\d+) (\p{L}+)$""")
private val joinWords = Regex("""(?<!\d) | (?!\d)""")

/** Produce a readable directory search from a DAB label without changing the saved name. */
internal fun stationQuery(name: String): String = Normalizer.normalize(name.trim(), Normalizer.Form.NFC)
    .replace(bitrate, "")
    .replace(separators, " ")
    .replace(wordBoundary, " ")
    .replace(shortRadio, " Radio ")
    .trim()

// Preserve service numbers, decimal frequencies, +, regional qualifiers and all service words.
private fun compact(label: String) = label.lowercase().replace(joinWords, "")
internal fun stationMatchKey(name: String) = compact(stationQuery(name))

/** Try spelling variants only on a miss. A substring search for "1 Xtra" won't find "1Xtra". */
internal fun stationQueries(name: String): List<String> {
    if (!validStationQuery(name)) return emptyList()
    val label = stationQuery(name)
    val numbered = numberedService.matchEntire(label)
    return buildList {
        add(label)
        add(label.replace(numberSuffix, ""))
        if (numbered != null) {
            val (brand, number, suffix) = numbered.destructured
            if (!brand.contains("radio", ignoreCase = true)) add("$brand Radio $number $suffix")
            else if (brand.endsWith(" Radio", ignoreCase = true)) add(brand.substringBeforeLast(' ') + " $number $suffix")
        }
        add(name.trim().replace(bitrate, ""))
        add(label.replace(joinWords, ""))
    }.filter(::validStationQuery).distinctBy { it.lowercase() }.take(3)
}

private val joinedWords = Regex("""(?<=\p{Ll})(?=\p{Lu}\p{Ll})|(?<=\p{Ll}{4})(?=\d)|(?<=\d)(?=\p{Lu}\p{Ll})""")

/** Separate words that were joined to fit into a DAB label. Spellings such as "talkSPORT", "hr1" and "1LIVE" stay. */
internal fun readableLabel(name: String) = name.trim().replace(joinedWords, " ").replace(Regex("""\s+"""), " ")

/** The label without its last word, which may be abbreviated in a way the directory cannot find. */
internal fun networkQuery(name: String): String? {
    if (name.trim().length < CONTRACTED_LENGTH) return null
    return stationQuery(name).substringBeforeLast(' ', "").takeIf(::validStationQuery)
}

/** DAB labels end at 16 characters. Broadcasters drop vowels only when a name comes close to that. */
private const val CONTRACTED_LENGTH = 12
private const val VOWELS = "aeiouäöü"

/** "anthms" for "anthems": only inner vowels are missing. The first and last letters stay. */
private fun contracts(short: String, full: String): Boolean {
    if (short.length < 3 || short.length >= full.length || short.first() != full.first() || short.last() != full.last()) return false
    var at = 0
    for (letter in full) {
        if (at < short.length && short[at] == letter) at++ else if (letter !in VOWELS) return false
    }
    return at == short.length
}

internal enum class StationMatch { NONE, ABBREVIATION, RADIO_VARIANT, EXACT }

internal class StationName(name: String) {
    private val label = stationQuery(name).lowercase()
    private val key = compact(label)
    private val words = label.split(' ')
    private val nearLimit = name.trim().length >= CONTRACTED_LENGTH
    private data class Service(val network: String, val number: String, val suffix: String)

    private val service = numberedService.matchEntire(label)?.destructured?.let { (brand, number, suffix) ->
        Service(compact(brand.removeSuffix(" radio")), number, suffix)
    }

    private fun contracts(other: StationName) = nearLimit && words.size == other.words.size &&
        words.zip(other.words).all { (a, b) -> a == b || contracts(a, b) }

    /** An abbreviated suffix can expand to one word only, with the same network and number. */
    fun match(other: StationName): StationMatch {
        if (key.isEmpty()) return StationMatch.NONE
        if (key == other.key) return StationMatch.EXACT
        if (contracts(other)) return StationMatch.ABBREVIATION
        val a = service ?: return StationMatch.NONE
        val b = other.service ?: return StationMatch.NONE
        if (a.number != b.number || a.network != b.network) return StationMatch.NONE
        if (a.suffix == b.suffix) return StationMatch.RADIO_VARIANT
        if (a.suffix.length <= 2 && b.suffix.startsWith(a.suffix)) return StationMatch.ABBREVIATION
        return StationMatch.NONE
    }
}
