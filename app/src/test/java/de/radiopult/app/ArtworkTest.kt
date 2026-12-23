package de.radiopult.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkTest {
    private val first = Preset(1, "Radio One", "web", "https://example.org/one")
    private val second = Preset(4, "Radio Two", "other", "https://example.org/two")
    private val ui = RadioUi(host = "kitchen", modeKey = 1, presets = listOf(first, second))

    @Test fun remoteHostsRequireOptInAndExactMatch() {
        fun image(url: String, external: Boolean = false) = radioImage("kitchen", url, "Station", "", "", external)
        assertNotNull(image("http://kitchen:8080/cover"))
        assertNull(image("https://kitchen.example.com/cover"))
        assertNull(image("https://kitchen@elsewhere.example/cover", true))
        assertNull(image("file:///system/image", true))
        assertNull(image("https:bad", true))
        assertNotNull(image("https://cdn.example.org/cover", true))
    }

    @Test fun reusedImageUrlIdentifiesTheCurrentTrackAndReceiver() {
        val art = radioImage("kitchen", "http://kitchen/image", "Station", "Artist", "Song")!!
        assertNotEquals(art, art.copy(text = "New song"))
        assertNotEquals(art, art.copy(host = "bedroom"))
    }

    @Test fun swapKeepsSlotNumbersAndMovesStreamAndLogoTogether() {
        val moved = ui.presets.swapped(0, 1)
        assertEquals(listOf(second.copy(key = 1), first.copy(key = 4)), moved)
        assertEquals(ui.logoFor(first), ui.copy(presets = moved).logoFor(moved.last()))
        assertEquals(ui.presets, moved.swapped(1, 0))
        assertEquals(first, ui.presets.first())
    }

    @Test fun stationLogoIsScopedToReceiverSourceAndStream() {
        val id = ui.logoFor(first)!!
        assertEquals(id, ui.logoFor(first.copy(name = "Renamed")))
        assertNotEquals(id, ui.logoFor(first.copy(url = second.url)))
        assertNotEquals(id, ui.copy(modeKey = 2).logoFor(first))
        assertNotEquals(id, ui.copy(host = "bedroom").logoFor(first))
        assertFalse(id.id.contains("https"))
    }

    @Test fun dabPresetsWithoutUrlsUseOnlyUniqueNames() {
        val a = Preset(1, "Local FM")
        val b = Preset(2, "local fm")
        val single = ui.copy(station = "LOCAL FM", presets = listOf(a))
        val duplicate = single.copy(presets = listOf(a, b))
        assertTrue(single.isPlaying(a))
        assertNotNull(single.logoFor(a))
        assertNull(duplicate.logoFor(a))
        assertFalse(duplicate.isPlaying(a))
        assertTrue(duplicate.copy(currentPreset = 2).isPlaying(b))
        assertNull(ui.logoFor(Preset(0, "")))
    }

    @Test fun logoSearchRejectsStreamUrlsAndInvalidImageLocations() {
        assertTrue(validStationQuery("BBC Radio 6 Music"))
        assertFalse(validStationQuery("http://192.168.0.5/private?token=123"))
        assertFalse(validStationQuery("192.168.0.5"))
        assertFalse(validStationQuery("   "))
        assertNull(logoHost("https://localhost/a.png"))
        assertNull(logoHost("https://radio.local/a.png"))
        assertNull(logoHost("http://example.com/logo.png"))
        assertNull(logoHost("https://user:password@example.com/logo.png"))
        assertEquals("example.com", logoHost("https://example.com/logo.png"))
    }

    @Test fun limitsInputAndSamplesBeforeDecoding() {
        assertNull(ByteArray(10001).inputStream().readBounded(10000))
        assertEquals(10000, ByteArray(10000).inputStream().readBounded(10000)?.size)
        assertEquals(1, sampleSize(64, 32, 256))
        assertEquals(16, sampleSize(16000, 8000, 512))
        assertEquals(16, sampleSize(8000, 16000, 512))
    }

    @Test fun missingArtworkHasShortInitials() {
        assertEquals("NW", initials("Night Wave"))
        assertEquals("Ö3", initials("Ö3"))
        assertEquals("B6", initials("BBC Radio 6"))
        assertEquals("", initials(" — "))
    }

    @Test fun invalidOrRepeatedSlotKeysCannotBeSelected() {
        val bad = listOf(first, second, Preset(-1, "Unknown"), Preset(first.key, "Duplicate"), Preset(7, ""))
        assertEquals(listOf(second, Preset(7, "")), ui.copy(presets = bad).validPresets())
    }

    @Test fun dabShortLabelsMatchTheDisplayedStationWithoutLosingServiceSuffixes() {
        val four = Preset(0, "BBC Radio4")
        val extra = Preset(1, "BBC Radio 4 Extra")
        val dab = ui.copy(station = "BBC Radio 4", presets = listOf(four, extra), modes = listOf(Mode(1, "DAB+", "DAB")))
        assertEquals("BBC Radio 4", stationQuery(" BBC  Radio4 "))
        assertEquals("BBC Radio 4", stationQuery("BBC R4"))
        assertTrue(dab.isPlaying(four))
        assertFalse(dab.isPlaying(extra))
        assertEquals(four.name, dab.logoFor(four)?.query)
        assertNull(dab.copy(modes = listOf(Mode(1, "USB", "USB"))).logoFor(four)?.query)
        assertNull(dab.logoFor(first.copy(name = "https://private.example/file"))?.query)
    }

    @Test fun compactDabLabelsUseWordAndNumberBoundaries() {
        for (label in listOf("BBC Radio5Live", "BBC Radio 5Live", "BBCRadio5Live")) {
            assertEquals("BBC Radio 5 Live", stationQuery(label))
            assertEquals(stationMatchKey("BBC Radio 5 Live (320k)"), stationMatchKey(label))
        }
        for (label in listOf("BBC Radio6Music", "BBC Radio 6Music", "BBC-Radio6Music")) {
            assertEquals("BBC Radio 6 Music", stationQuery(label))
            assertEquals(stationMatchKey("BBC Radio 6 Music (128k)"), stationMatchKey(label))
        }
        assertEquals("BBC Radio 1 Dance", stationQuery("BBC Radio1Dance"))
        assertEquals("BBC Radio 1 Anthems", stationQuery("BBC Radio1Anthems"))
        assertTrue("BBC Radio 1Xtra" in stationQueries("BBC Radio1Xtra"))
        assertEquals("BBC Radio 4 Extra", stationQuery("BBC Radio4Extra"))
        assertEquals("Radio 6 Music", stationQuery("Radio6Music"))
        assertEquals("Capital Dance", stationQuery("CapitalDance"))
        assertEquals("Classic FM", stationQuery("ClassicFM"))
        assertEquals("Planet Rock", stationQuery("Planet–Rock [192 kbps]"))
        assertEquals(stationMatchKey("Heart North West"), stationMatchKey("HEART_NorthWest"))
        assertEquals(stationMatchKey("Énergie 2"), stationMatchKey("E\u0301nergie2"))
    }

    @Test fun variantsAreDistinctBoundedAndKeepTheWholeServiceName() {
        assertTrue("Absolute Radio 90s" in stationQueries("AbsoluteRadio90s"))
        assertTrue("BBC Radio 6 Music" in stationQueries("BBC 6Music"))
        assertTrue("Network Radio 7 Hits" in stationQueries("Network7Hits"))
        assertTrue("KISS100" in stationQueries("KISS 100"))
        assertEquals(listOf("Gold"), stationQueries("Gold"))
        val terms = stationQueries("Network-Radio7Dance")
        assertTrue(terms.size in 1..3)
        assertEquals(terms.size, terms.distinct().size)
        assertTrue(terms.all { "Network" in it && "7" in it && "Dance" in it })
        assertTrue(stationQueries("http://private.example/path").isEmpty())
    }

    @Test fun abbreviatedSuffixNeedsOnePossibleExpansion() {
        val live = StationResult("Network Radio 9 Live (128k)", "GB", "https://example.org/live.png")
        val local = StationResult("Network Radio 9 Local", "GB", "")
        val other = live.copy(name = "Network Radio 9 Live Extra", imageUrl = "https://example.org/extra.png")
        assertEquals(listOf(live), logoCandidates("Network R9L", listOf(live, other), true))
        assertTrue(logoCandidates("Network R9L", listOf(live, local), true).isEmpty())
        assertTrue(logoCandidates("Network R9", listOf(live), true).isEmpty())
        assertTrue(logoCandidates("Network R8L", listOf(live), true).isEmpty())
        assertTrue(logoCandidates("Other R9L", listOf(live), true).isEmpty())
        val exact = live.copy(name = "Network Radio 9 L", imageUrl = "https://example.org/l.png")
        assertEquals(listOf(exact), logoCandidates("Network R9L", listOf(live, exact, local), true))
        assertEquals(listOf(exact, live, other), logoCandidates("Network R9L", listOf(other, live, exact), false))
        val shared = other.copy(imageUrl = live.imageUrl)
        assertEquals(listOf(exact, live), logoCandidates("Network R9L", listOf(shared, live, exact), false))
    }

    @Test fun missingRadioWordCanResolveAnEmptyDirectoryEntryInTheSameCountry() {
        val short = StationResult("BBC 6 Music", "GB", "")
        val full = StationResult("BBC Radio 6 Music", "GB", "https://example.org/music.png")
        assertEquals(listOf(full), logoCandidates("BBC 6Music", listOf(short, full), true))
        assertTrue(logoCandidates("BBC 6Music", listOf(short.copy(country = "US"), full), true).isEmpty())
        for ((name, label) in listOf("BBC R5L" to "BBC Radio 5 Live", "BBC R6M" to "BBC Radio 6 Music",
            "BBC Radio4Ex" to "BBC Radio 4 Extra", "Network 8 Hits" to "Network Radio 8 Hits")) {
            val row = full.copy(name = label)
            assertEquals(listOf(row), logoCandidates(name, listOf(row), true))
        }
    }

    @Test fun serviceQualifiersStaySignificant() {
        for ((name, other) in listOf("Kiss" to "Kiss+", "Rock 101.2" to "Rock 1012",
            "Station 1 2" to "Station 12", "Jazz FM" to "Jazz FM UK", "BBC Radio 5" to "BBC Radio 5 Sports Extra",
            "Station East" to "Station West", "Hits" to "Hits Extra", "Radio 1" to "Radio 10")) {
            val row = StationResult(other, "GB", "https://example.org/other.png")
            assertTrue(name, logoCandidates(name, listOf(row), true).isEmpty())
            assertNotEquals(stationMatchKey(name), stationMatchKey(other))
        }
    }

    @Test fun compactLabelsDoNotSelectASiblingOrAnAmbiguousFavourite() {
        val live = Preset(0, "BBC Radio5Live")
        val sport = Preset(1, "BBC Radio5SX")
        val playing = ui.copy(station = "BBC Radio 5 Live", presets = listOf(live, sport))
        assertTrue(playing.isPlaying(live))
        assertFalse(playing.isPlaying(sport))
        assertFalse(playing.copy(presets = listOf(live, Preset(2, "BBC R5L"))).isPlaying(live))
        for (other in listOf("BBC Radio 5 Sports Extra", "BBC Radio 5 Live Sports Extra", "BBC Radio5SX")) {
            assertNotEquals(stationMatchKey(live.name), stationMatchKey(other))
        }
        assertNotEquals(stationMatchKey("BBC Radio 1"), stationMatchKey("BBC Radio1Xtra"))
    }

    @Test fun compactFiveLivePrefersTheBbcImageAndKeepsAnAlternative() {
        val alternative = StationResult("BBC Radio 5 Live (128k)", "GB", "https://example.org/five.png")
        val official = StationResult("BBC Radio 5 Live (320k)", "GB", "https://sounds.files.bbci.co.uk/5live.png")
        val sport = StationResult("BBC Radio 5 Sports Extra", "GB", "https://example.org/sports.png")
        val rows = listOf(alternative, sport, official)
        assertEquals(listOf(official, alternative), logoCandidates("BBC Radio5Live", rows, automatic = true))
        assertEquals(listOf(alternative, official, sport), logoCandidates("BBC Radio5Live", rows, automatic = false))
    }

    @Test fun automaticLookupAcceptsOnlyMatchingStationsAndRejectsAmbiguousCountries() {
        val four = StationResult("BBC Radio 4 (128k)", "GB", "https://example.org/four.png")
        val extra = StationResult("BBC Radio 4 Extra", "GB", "https://example.org/extra.png")
        val rows = listOf(extra, four, four)
        assertEquals(listOf(four), logoCandidates("BBC Radio4", rows, automatic = true))
        assertEquals(listOf(four, extra), logoCandidates("BBC Radio4", rows, automatic = false))
        assertTrue(logoCandidates("BBC Radio4", listOf(extra), automatic = true).isEmpty())
        assertTrue(logoCandidates("BBC Radio4", rows + four.copy(country = "US"), automatic = true).isEmpty())
    }

    @Test fun bbcVectorHasARasterAlternativeWithoutEnablingArbitrarySvg() {
        val root = "https://sounds.files.bbci.co.uk/3.7.0/networks/bbc_radio_four/"
        val bbc = StationResult("BBC Radio 4", "GB", root + "colour_default.svg")
        val other = bbc.copy(imageUrl = "https://example.org/colour_default.svg")
        val result = logoCandidates("BBC Radio4", listOf(bbc, other), automatic = true)
        assertEquals(root + "colour_450x450.png", result.single().imageUrl)
    }

    @Test fun labelsWithoutVowelsMatchTheFullName() {
        val anthems = StationResult("BBC Radio 1 Anthems (128k)", "GB", "https://example.org/anthems.png")
        val rows = listOf(anthems, anthems.copy(name = "BBC Radio 1"), anthems.copy(name = "BBC Radio 1 Dance"))
        assertEquals("BBC Radio 1", networkQuery("BBC Radio1Anthms"))
        assertEquals(listOf(anthems), logoCandidates("BBC Radio1Anthms", rows, automatic = true))
        assertTrue(logoCandidates("BBC Radio1Anthms", rows.drop(1), automatic = true).isEmpty())
        val country = StationResult("Smooth Country", "GB", "https://example.org/country.png")
        assertEquals(listOf(country), logoCandidates("Smooth Cntry", listOf(country), automatic = true))
        assertNull(networkQuery("Heart 80s"))
    }

    @Test fun onlyMissingInnerVowelsCountAsAnAbbreviation() {
        for ((name, other) in listOf("Station Gold" to "Station Goldie", "Station Hits" to "Station Heats Up",
            "Station Rock" to "Station Rocks", "Station Dance" to "Station Trance", "BBC Radio1Anthms" to "BBC Radio 2 Anthems",
            "BBC Radio 5 Live" to "BBC Radio 5 Live Sports Extra", "Hts" to "Hits")) {
            assertTrue(name, logoCandidates(name, listOf(StationResult(other, "GB", "https://example.org/a.png")), true).isEmpty())
        }
    }

    @Test fun directoryImagesUseHttpsAndSkipPlaceholders() {
        assertEquals("https://example.org/a.png", secureUrl("http://example.org/a.png"))
        assertEquals("https://example.org/a.png", secureUrl("https://example.org/a.png"))
        for (url in listOf("https://ui-avatars.com/api/?name=Smooth&format=png", "https://example.org/favicon.ico")) {
            val row = StationResult("Smooth", "GB", url)
            assertTrue(logoCandidates("Smooth", listOf(row), automatic = true).isEmpty())
            assertEquals(listOf(row), logoCandidates("Smooth", listOf(row), automatic = false))
        }
    }

    @Test fun bitrateWithoutBracketsIsIgnored() {
        val times = StationResult("Times Radio 127kbps", "GB", "https://example.org/times.png")
        assertEquals(listOf(times), logoCandidates("Times Radio", listOf(times), automatic = true))
        assertNotEquals(stationMatchKey("Radio"), stationMatchKey("Radio 100"))
    }

    @Test fun listedDabStationsShareTheLogoOfThePlayingOne() {
        val dab = ui.copy(power = true, station = "Night Wave", modes = listOf(Mode(1, "DAB+", "DAB")))
        assertEquals(dab.playingLogo(), dab.dabLogo("Night Wave"))
        assertNotEquals(dab.playingLogo(), dab.dabLogo("Other Wave"))
        assertNull(dab.copy(modes = listOf(Mode(1, "Internet radio", "IR"))).dabLogo("Night Wave"))
    }

    @Test fun playingDabStationHasALogoWithoutAFavourite() {
        val dab = ui.copy(power = true, station = "Night Wave", modes = listOf(Mode(1, "DAB+", "DAB")))
        val logo = dab.playingLogo()!!
        assertEquals("Night Wave", logo.query)
        assertTrue(logo.dab)
        val saved = Preset(9, "Night Wave")
        val withPreset = dab.copy(presets = listOf(saved))
        assertEquals(withPreset.logoFor(saved), withPreset.playingLogo())
        assertNull(dab.copy(power = false).playingLogo())
        assertNull(dab.copy(station = "").playingLogo())
        assertNull(dab.copy(modes = listOf(Mode(1, "Internet radio", "IR"))).playingLogo())
    }
}
