package de.radiopult.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverLookupTest {
    private val song = Song("Beyonce", "Halo")
    private val album = "6f8e8119-de1b-39f0-85ca-b5252cb9211d"
    private val single = "2deca8cb-40f6-4580-a5b3-e234a1b26728"
    private val result = """{"recordings":[{"score":100,"title":"Halo","video":false,
        "artist-credit":[{"name":"Beyoncé","artist":{"name":"Beyoncé"}}],
        "releases":[
          {"status":"Official","release-group":{"title":"Halo","id":"$single","primary-type":"Single"}},
          {"status":"Official","release-group":{"title":"I Am… Sasha Fierce","id":"$album","primary-type":"Album"}}
        ]}]}"""
    private val search = ArtworkResponse(200, result.toByteArray())
    private val picture = ArtworkResponse(200, "image".toByteArray())
    private var time = 0L
    private var enabled = true
    private val calls = mutableListOf<String>()

    private fun lookup(respond: (String) -> ArtworkResponse) = CoverLookup(
        clock = { time },
        request = { url, _ -> calls.add(url); respond(url) },
        waitFor = { time += it },
        jitter = { 0.0 },
    )

    private suspend fun CoverLookup.result(song: Song = this@CoverLookupTest.song) = find(song, { enabled }) {
        String(it).takeIf { text -> text == "image" }
    }

    private suspend fun CoverLookup.fetch() = (result() as? CoverResult.Found)?.image

    private fun busy(zone: String?, retryAfter: String? = "1") = ArtworkResponse(503, retryAfter = retryAfter, zone = zone)
    private fun isSearch(url: String) = url.startsWith("https://musicbrainz.org/")

    @Test fun readsGroupsAndRejectsIneligibleRecordingsAndReleases() {
        assertEquals(listOf(album, single), song.musicBrainzGroups(result.toByteArray()))
        assertEquals(listOf(single), song.copy(album = "Halo").musicBrainzGroups(result.toByteArray()))
        for (invalid in listOf(
            result.replace("false", "true"),
            result.replace("\"score\":100", "\"disambiguation\":\"live, from I Am… World Tour\""),
            result.replace("Official", "Bootleg"),
            result.replace("\"primary-type\"", "\"secondary-types\":[\"Compilation\"],\"primary-type\""),
            result.replace(album, "../other").replace(single, "http://example.com"),
            result.replace("Beyoncé", "Tribute Band"),
        )) assertTrue(invalid, song.musicBrainzGroups(invalid.toByteArray()).isEmpty())
    }

    @Test fun liveInsideAnotherWordIsNotALiveVersion() {
        fun concert(title: String) = song.copy(title = title).musicBrainzGroups(
            result.replace("Halo", title).replace("\"primary-type\"", "\"secondary-types\":[\"Live\"],\"primary-type\"").toByteArray(),
        )
        assertTrue(concert("Alive").isEmpty())
        assertFalse(concert("Halo (Live)").isEmpty())
    }

    @Test fun handlesJointArtistCredits() {
        val duet = result.replace("""{"name":"Beyoncé","artist":{"name":"Beyoncé"}}""",
            """{"artist":{"name":"Beyoncé"},"joinphrase":" & "},{"name":"Guest"}""").toByteArray()
        assertEquals(listOf(album, single), song.copy(artist = "Beyonce and Guest").musicBrainzGroups(duet))
        assertTrue(song.copy(artist = "Guest").musicBrainzGroups(duet).isEmpty())
    }

    @Test fun rejectsUnlabelledCompilationsAndPrefersArtistSinglesToUnrelatedAlbums() {
        fun withAlbumArtist(credit: String) = result.replace(
            """"status":"Official","release-group":{"title":"I Am""",
            """"status":"Official","artist-credit":[$credit],"release-group":{"title":"I Am""",
        ).toByteArray()
        for (various in listOf(
            """{"name":"Various Artists"}""",
            """{"name":"V.A.","artist":{"id":"89ad4ac3-39f7-470e-963a-56509c546377"}}""",
        )) assertEquals(listOf(single), song.musicBrainzGroups(withAlbumArtist(various)))
        assertEquals(listOf(single, album), song.musicBrainzGroups(withAlbumArtist("""{"name":"Other"}""")))
        assertEquals(listOf(album, single), song.musicBrainzGroups(withAlbumArtist("""{"name":"Beyoncé"}""")))
    }

    @Test fun acceptsOriginalMixButRejectsRemixesAndLivePerformances() {
        fun groups(note: String) = song.musicBrainzGroups(
            result.replace("\"score\":100", """"disambiguation":"$note"""").toByteArray(),
        )
        assertEquals(listOf(album, single), groups("original mix"))
        assertTrue(groups("live, original mix").isEmpty())
        assertTrue(groups("club mix").isEmpty())
        assertTrue(groups("remix").isEmpty())
        assertEquals("Halo", "Halo (Original Mix)".withoutRelease())
        assertEquals("Halo (Club Mix)", "Halo (Club Mix)".withoutRelease())
    }

    @Test fun matchesAllJointCreditsAcrossSeparatorsAndOrder() {
        val duet = result.replace("""{"name":"Beyoncé","artist":{"name":"Beyoncé"}}""",
            """{"name":"A","joinphrase":" & "},{"name":"B"}""").toByteArray()
        for (name in listOf("A, B", "B and A", "A x B", "B feat. A")) {
            assertEquals(listOf(album, single), song.copy(artist = name).musicBrainzGroups(duet))
        }
        assertTrue(song.copy(artist = "A, C").musicBrainzGroups(duet).isEmpty())
    }

    @Test fun searchesAndMatchesTrailingArticlesAndLooksBeyondFirstTenRecordings() {
        val recording = result.substringAfter('[').substringBeforeLast(']').replace("Beyoncé", "The Automatic")
        val rows = List(24) { """{"title":"Unrelated"}""" } + recording
        val response = """{"recordings":[${rows.joinToString(",")}]}""".toByteArray()
        assertEquals("The The", "The The".artistName())
        for (name in listOf("Automatic The", "Automatic, The")) {
            val track = song.copy(artist = name)
            assertTrue(track.searchUrl().contains("limit=100&query=artist%3A%22Automatic%22"))
            assertEquals(listOf(album, single), track.musicBrainzGroups(response))
        }
    }

    @Test fun followsArchiveRedirectsAndTriesOneAlternativeOnMissingOrBadImage() = runBlocking {
        for (missing in listOf(ArtworkResponse(404), ArtworkResponse(200, byteArrayOf(0)))) {
            calls.clear()
            val responses = listOf(search, ArtworkResponse(307, location = "https://archive.org/download/art"),
                ArtworkResponse(302, location = "https://ia123.archive.org/art.jpg"), missing, picture)
            val client = lookup { responses[calls.lastIndex] }
            assertEquals("image", client.fetch())
            assertEquals("https://coverartarchive.org/release-group/$album/front-500", calls[1])
            assertEquals("https://coverartarchive.org/release-group/$single/front-500", calls.last())
            assertEquals(5, calls.size)
        }
    }

    @Test fun refusesUntrustedRedirectsAndLoops() = runBlocking {
        for (host in listOf("http://archive.org", "https://archive.org.example.org", "https://fakearchive.org",
            "https://test@archive.org", "https://archive.org:123", "//localhost", "https://127.0.0.1")) {
            assertNull(archiveRedirect("https://coverartarchive.org/", host))
        }
        val client = lookup { if (calls.size == 1) search else ArtworkResponse(307, location = "/loop") }
        assertNull(client.fetch())
        assertEquals(3, calls.size)
    }

    @Test fun checksConsentAgainBeforeEachRequest() = runBlocking {
        enabled = false
        val client = lookup { enabled = false; search }
        assertNull(client.fetch())
        assertTrue(calls.isEmpty())
        enabled = true
        assertNull(client.fetch())
        assertEquals(1, calls.size)
        enabled = true
        val redirect = lookup {
            if (it.startsWith("https://musicbrainz.org/")) search
            else { enabled = false; ArtworkResponse(307, location = "https://archive.org/art") }
        }
        assertNull(redirect.fetch())
        assertEquals(3, calls.size)
    }

    @Test fun startsAtMostOneSearchPerSecondWhateverTheAnswer() = runBlocking {
        val starts = mutableListOf<Long>()
        val answers = listOf(ArtworkResponse(200, """{"recordings":[]}""".toByteArray()), busy("global"), busy("search"), null)
        val client = lookup {
            starts += time
            time += 300
            answers[calls.size % answers.size] ?: throw java.io.IOException()
        }
        repeat(40) { client.retryWhileBusy { client.result(Song("Artist $it", "Title")) } }
        assertTrue(starts.size >= 40)
        assertTrue(starts.zipWithNext().all { (a, b) -> b - a >= 1000 })
    }

    @Test fun retriesSoonWhenTheServiceItselfIsBusy() = runBlocking {
        for (zone in listOf("global", "search")) {
            calls.clear()
            time = 0
            val client = lookup { if (!isSearch(it)) picture else if (calls.size <= 3) busy(zone) else search }
            assertEquals("image", client.retryWhileBusy { client.result() })
            assertEquals(17_000L, time)
            assertEquals(5, calls.size)
        }
    }

    @Test fun retriesTimeoutsAndFailedHandshakes() = runBlocking {
        for (error in listOf(java.net.SocketTimeoutException(), javax.net.ssl.SSLHandshakeException("closed"))) {
            calls.clear()
            val client = lookup { if (calls.size <= 2) throw error else if (isSearch(it)) search else picture }
            assertEquals("image", client.retryWhileBusy { client.result() })
        }
    }

    @Test fun givesUpForLongerWhenAnOutageLasts() = runBlocking {
        val client = lookup { busy("global") }
        assertNull(client.retryWhileBusy { client.result() })
        assertEquals(7, calls.size)
        // Neither the same song nor the next one gets through during the pause
        assertEquals(CoverResult.Busy(120_000), client.result())
        assertEquals(CoverResult.Busy(120_000), client.result(Song("A", "B")))
        assertEquals(7, calls.size)
        time += 120_000
        assertEquals(CoverResult.Busy(240_000), client.result())
        assertEquals(8, calls.size)
    }

    @Test fun stopsAtOnceWhenThisDeviceIsLimited() = runBlocking {
        for (refusal in listOf(busy("ip"), busy(null), ArtworkResponse(429), busy("global", retryAfter = "120"))) {
            calls.clear()
            val client = lookup { refusal }
            assertNull(client.retryWhileBusy { client.result() })
            assertEquals(1, calls.size)
            assertTrue((client.result() as CoverResult.Busy).wait >= 120_000)
        }
        assertEquals(60_000L, retryDelay("Thu, 1 Jan 1970 00:01:00 GMT", 0))
        assertEquals(0L, retryDelay("bad date"))
    }

    @Test fun failedImageDoesNotSearchAgainOrStopOtherSearches() = runBlocking {
        var archiveDown = true
        val client = lookup { if (isSearch(it)) search else if (archiveDown) ArtworkResponse(502) else picture }
        assertTrue(client.result() is CoverResult.Busy)
        time += 1100
        client.result(song.copy(title = "Other"))
        assertEquals(2, calls.count(::isSearch))
        archiveDown = false
        assertEquals("image", client.retryWhileBusy { client.result() })
        assertEquals(2, calls.count(::isSearch))
        client.clear()
        assertEquals("image", client.fetch())
        assertEquals(3, calls.count(::isSearch))
    }

    @Test fun spreadsRetriesOverAtLeastOneSecond() = runBlocking {
        val client = CoverLookup({ time }, { _, _ -> busy("global") }, { time += it }, { 0.999 })
        assertEquals(CoverResult.Busy(2999), client.result())
    }

    @Test fun secondCallerWaitsInsteadOfAskingAgain() = runBlocking {
        val client = lookup { busy("global") }
        client.result()
        assertEquals(CoverResult.Busy(2000), client.result())
        assertEquals(1, calls.size)
    }

    @Test fun retryRespectsOptOutDuringBackoff() = runBlocking {
        val client = CoverLookup({ time }, { url, _ -> calls.add(url); busy("global") }, { time += it; enabled = false }, { 0.0 })
        assertNull(client.retryWhileBusy { client.result() })
        assertEquals(1, calls.size)
    }

    @Test fun failuresAreNotMissingCovers() = runBlocking {
        assertTrue(lookup { ArtworkResponse(200, "bad JSON".toByteArray()) }.result() is CoverResult.Busy)
        assertTrue(lookup { throw java.io.IOException() }.result() is CoverResult.Busy)
        assertEquals(CoverResult.None, lookup { if (isSearch(it)) search else ArtworkResponse(404) }.result())
    }

    @Test(expected = CancellationException::class)
    fun preservesCancellation() = runBlocking<Unit> {
        lookup { throw CancellationException() }.fetch()
    }
}
