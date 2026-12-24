package de.radiopult.app

import de.radiopult.app.fsapi.Nodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.kxml2.io.KXmlParser
import java.io.ByteArrayOutputStream
import java.io.StringReader

class DabServiceTest {
    private fun ids(ecc: Any?, ensemble: Any?, service: Any?, component: Any?) =
        listOf(Nodes.DAB_ECC to ecc, Nodes.DAB_ENSEMBLE to ensemble, Nodes.DAB_SERVICE to service, Nodes.DAB_COMPONENT to component)
            .mapNotNull { (node, value) -> value?.let { node to it.toString() } }.toMap()

    private val anthems = DabService(0xE1, 0xCE15, 0xC22D, 0)
    private val other = anthems.copy(service = 0xC221)

    @Test fun decimalNodesBecomeRadioDnsIdentifiers() {
        assertEquals(anthems, dabService(ids(225, 52757, 49709, 0)))
        assertEquals("dab:ce1.ce15.c22d.0", anthems.bearer)
        assertEquals("0.c22d.ce15.ce1.dab.radiodns.org", anthems.domain)
        assertEquals("0.d313.10a5.de0.dab.radiodns.org", DabService(0xE0, 0x10A5, 0xD313, 0).domain)
    }

    @Test fun incompleteOrImplausibleIdsAreUnknown() {
        for (values in listOf(ids(null, 52757, 49709, 0), ids(225, null, 49709, 0), ids(225, 52757, null, 0),
            ids(225, 52757, 49709, null), ids(0, 52757, 49709, 0), ids(225, 0, 49709, 0), ids(225, 52757, 0, 0),
            ids(225, 52757, 3772883501, 0), ids(225, 52757, 49709, 16), ids("", "", "", ""), ids(-1, "x", 1.5, 0))) {
            assertNull(values.toString(), dabService(values))
        }
    }

    @Test fun idsNeedTwoAgreeingReads() {
        val tracker = DabTracker()
        assertTrue(tracker.needsRead("one"))
        tracker.onRead(anthems)
        assertNull(tracker.current)
        assertTrue(tracker.needsRead("one"))
        tracker.onRead(anthems)
        assertEquals(anthems, tracker.current)
        assertFalse(tracker.needsRead("one"))
    }

    @Test fun idsOfThePreviousStationAreNotTakenOver() {
        val tracker = DabTracker()
        fun read(station: String, service: DabService?) { if (tracker.needsRead(station)) tracker.onRead(service) }
        repeat(2) { read("one", other) }
        repeat(2) { read("two", other) }
        assertNull(tracker.current)
        repeat(2) { read("two", anthems) }
        assertEquals(anthems, tracker.current)
    }

    @Test fun unchangedIdsAreAcceptedInTheEndWhenOnlyTheNameChanged() {
        val tracker = DabTracker(maxAttempts = 5)
        repeat(2) { tracker.needsRead("Radio"); tracker.onRead(anthems) }
        repeat(4) { assertTrue(tracker.needsRead("Radio 1")); tracker.onRead(anthems) }
        assertNull(tracker.current)
        tracker.onRead(anthems)
        assertEquals(anthems, tracker.current)
    }

    @Test fun radiosWithoutIdsAreNotAskedForever() {
        val tracker = DabTracker(maxAttempts = 3)
        repeat(3) { assertTrue(tracker.needsRead("one")); tracker.onRead(null) }
        assertFalse(tracker.needsRead("one"))
        assertNull(tracker.current)
        assertTrue(tracker.needsRead("two"))
    }

    private fun service(bearer: String, vararg logos: String) = "<service><mediumName>Name</mediumName>" +
        logos.joinToString("") { "<mediaDescription><multimedia $it/></mediaDescription>" } + "<bearer id=\"$bearer\"/></service>"

    private fun logo(vararg services: String, bearer: String = anthems.bearer) = broadcasterStations(
        KXmlParser().apply {
            setInput(StringReader("<serviceInformation><services>${services.joinToString("")}</services></serviceInformation>"))
        },
    ).firstOrNull { bearer in it.bearers }?.logo

    @Test fun picksASquareLogoOfTheExactService() {
        val first = service(other.bearer, """url="https://example.org/one.png" width="600" height="600"""")
        val second = service(anthems.bearer.uppercase(),
            """type="logo_colour_square" url="https://example.org/32.png" width="32" height="32"""",
            """url="https://example.org/wide.png" width="320" height="240"""",
            """url="https://example.org/1400.png" width="1400" height="1400"""",
            """url="http://example.org/600.png?v=1" width="600" height="600"""",
            """url="https://example.org/128.png" width="128" height="128"""")
        assertEquals("https://example.org/600.png?v=1", logo(first, second))
        assertEquals("https://example.org/one.png", logo(first, second, bearer = other.bearer))
        assertNull(logo(first))
        assertNull(logo(first, service(anthems.bearer)))
    }

    @Test fun rejectsUnsafeOrUnusableLogos() {
        for (url in listOf("https://localhost/a.png", "https://user@example.org/a.png", "file:///a.png", "https://example.org/a.svg")) {
            assertNull(url, logo(service(anthems.bearer, """url="$url" width="600" height="600"""")))
        }
    }

    private fun station(label: String, name: String = label, logo: String = "https://example.org/$label.png") =
        BroadcasterStation(label, name, setOf("dab:ce1.c181.c0d8.0"), logo)

    @Test fun readsLabelAndFullName() {
        val xml = "<si><service><shortName>R1A</shortName><mediumName>BBC R1 Anthems</mediumName><longName>BBC Radio 1 &amp; Anthems</longName>" +
            "<bearer id=\"dab:CE1.ce15.c22d.0\"/><multimedia url=\"https://example.org/a.png\" width=\"128\" height=\"128\"/></service>" +
            "<service><mediumName>Online</mediumName><bearer id=\"https://example.org/live\"/>" +
            "<multimedia url=\"https://example.org/b.png\" width=\"128\" height=\"128\"/></service></si>"
        val expected = BroadcasterStation("BBC R1 Anthems", "BBC Radio 1 & Anthems", setOf(anthems.bearer), "https://example.org/a.png")
        assertEquals(listOf(expected), broadcasterStations(KXmlParser().apply { setInput(StringReader(xml)) }))
    }

    @Test fun findsOtherStationsByTheirDabLabel() {
        val times = station("Times Radio")
        val bbc = station("BBC R1 Anthems", "BBC Radio 1 Anthems")
        val london = station("Capital FM", "Capital London")
        val leeds = station("Capital FM", "Capital Yorkshire")
        val all = listOf(listOf(bbc, station("BBC R1 Dance", "BBC Radio 1 Dance")), listOf(london, leeds), listOf(times))
        val lists = BroadcasterIndex(all)
        assertEquals(times, lists.byName("Times Radio"))
        assertEquals(bbc, lists.byName("BBC R1 Anthems"))
        assertEquals(bbc, lists.byName("BBC Radio1Anthms"))
        assertEquals(london, lists.byName("CapitalFM"))
        assertEquals(times, lists.byName("Times"))
        val national = station("LBC UK")
        assertEquals(national, BroadcasterIndex(listOf(listOf(station("LBC News"), national))).byName("LBC"))
        assertNull(lists.byName("Radio"))
        assertNull(lists.byName("BBC Radio 1"))
        assertNull(lists.byName("Capital"))
        assertNull(BroadcasterIndex(all + listOf(listOf(times.copy(logo = "https://example.org/other.png")))).byName("Times Radio"))
        assertEquals("BBC Radio 1 Anthems", lists.displayName("BBC Radio1Anthms"))
        assertEquals("BBC Radio 1 Dance", lists.displayName("BBC R1 Dance"))
        val local = BroadcasterIndex(listOf(listOf(station("Capital", "Capital Birmingham"))))
        assertEquals("Capital", local.displayName("Capital"))
        // The label alone does not say which region is playing
        assertEquals("Capital FM", lists.displayName("Capital FM"))
    }

    private fun message(answers: Int, body: ByteArrayOutputStream.() -> Unit) = ByteArrayOutputStream().apply {
        write(byteArrayOf(0, 0, 0x81.toByte(), 0x80.toByte(), 0, 1, 0, answers.toByte(), 0, 0, 0, 0))
        name("a", "example", "org")
        write(byteArrayOf(0, 33, 0, 1))
        body()
    }.toByteArray()

    private fun ByteArrayOutputStream.name(vararg labels: String) {
        labels.forEach { write(it.length); write(it.toByteArray()) }
        write(0)
    }

    private fun ByteArrayOutputStream.record(type: Int, vararg data: Int) {
        write(byteArrayOf(0xC0.toByte(), 12, 0, type.toByte(), 0, 1, 0, 0, 0, 60, 0, data.size.toByte()))
        data.forEach { write(it) }
    }

    @Test fun readsCompressedDnsAnswers() {
        val message = message(3) {
            record(1, 127, 0, 0, 1)
            record(DNS_CNAME, 1, 'b'.code, 0xC0, 14)
            record(DNS_SRV, 0, 5, 0, 100, 1, 187, 1, 'c'.code, 0xC0, 14)
        }
        assertEquals(listOf(DnsRecord(DNS_CNAME, "b.example.org"), DnsRecord(DNS_SRV, "c.example.org", 5, 443)), parseDns(message))
    }

    @Test fun malformedDnsAnswersAreIgnored() {
        assertTrue(parseDns(ByteArray(0)).isEmpty())
        val valid = message(1) { record(DNS_SRV, 0, 5, 0, 100, 1, 187, 1, 'c'.code, 0xC0, 14) }
        for (length in valid.indices) assertTrue(parseDns(valid.copyOf(length)).isEmpty())
        // A name that points to itself
        val offset = 12 + 15 + 4 + 12
        assertTrue(parseDns(message(1) { record(DNS_CNAME, 0xC0, offset) }).isEmpty())
    }

    @Test fun joinedWordsBecomeReadableWithoutAList() {
        for ((label, name) in listOf("BBC Radio5Live" to "BBC Radio 5 Live", "CapitalDance" to "Capital Dance",
            "AbsoluteRadio90s" to "Absolute Radio 90s", "Boom  Radio" to "Boom Radio")) assertEquals(name, readableLabel(label))
        for (label in listOf("talkSPORT", "hr1", "SWR3", "1LIVE", "Heart 80s", "KISSTORY", "BR24", "GB News Radio")) {
            assertEquals(label, readableLabel(label))
        }
    }
}
