package de.radiopult.app

import de.radiopult.app.localmusic.LocalPlayerUi
import de.radiopult.app.localmusic.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class AlbumArtworkTest {
    private val song = Song("Radiohead", "Karma Police")
    private val radio = RadioUi(
        connected = true, power = true, playing = true, modeKey = 1, modes = listOf(Mode(1, "DAB+", "DAB")),
        station = "BBC Radio 6 Music", artist = song.artist, text = song.title,
    )
    private val album = AlbumResult(song.copy(album = "OK Computer"), "album", true, 95)

    @Test fun readsStructuredFieldsAccordingToSource() {
        assertEquals(song, radio.currentSong())
        assertNull(radio.copy(text = "").currentSong())
        assertNull(radio.copy(artist = "").currentSong())
        assertNull(radio.copy(artist = radio.station).currentSong())
        assertNull(radio.copy(text = radio.station).currentSong())
        assertEquals(album.song, radioSong("BLUETOOTH", song.title, song.artist, "other text", "OK Computer"))
    }

    @Test fun parsesCommonBroadcastForms() {
        for (text in listOf("Now playing: Radiohead - Karma Police", "Radiohead – Karma Police",
            "Karma Police by Radiohead", "Jetzt läuft: Karma Police von Radiohead")) {
            assertEquals(song, radio.copy(artist = "", text = text).currentSong())
        }
        assertEquals(song, radio.copy(artist = "Radiohead — Karma Police", text = "").currentSong())
        assertEquals(song, radio.copy(text = "Karma Police - Radiohead").currentSong())
        assertEquals(song, radio.copy(text = "Karma Police by Radiohead").currentSong())
        assertEquals(song, radio.copy(artist = "Radiohead - Karma Police", text = "Radiohead - Karma Police").currentSong())
        assertNull(radio.copy(text = "Another Artist - Another Song").currentSong())
        assertNull(radio.copy(artist = "", text = "Radiohead - Karma Police - next up").currentSong())
    }

    @Test fun ignoresStoppedOrUnreliablePlayback() {
        assertNull(radio.copy(connected = false).currentSong())
        assertNull(radio.copy(power = false).currentSong())
        assertNull(radio.copy(error = "timeout").currentSong())
        assertNull(radio.copy(playing = false).currentSong())
        assertNull(radio.copy(buffering = true).currentSong())
    }

    @Test fun onlyUsesThePlayingTrackFromThePhoneQueue() {
        val track = Track(1, song.title, song.artist, album.song.album, 200000, "audio/mpeg", 6400000)
        val local = LocalPlayerUi(active = true, playing = true, queue = listOf(track, track.copy(artist = "")), index = 0)
        assertEquals(album.song, local.currentSong())
        assertNull(local.copy(index = 1).currentSong())
        assertNull(local.copy(playing = false).currentSong())
        assertNull(local.copy(starting = true).currentSong())
        assertNull(local.copy(active = false).currentSong())
    }

    @Test fun rejectsPlaceholdersAndPrivateFields() {
        for (text in listOf("unknown", "<unknown>", "N/A", "a".repeat(121), "one\ntwo", "title.mp3",
            "http://10.0.0.1/stream", "/storage/music/title", "someone@example.com", "192.168.0.1", "track:\"other\"")) {
            assertNull(text, radio.copy(text = text).currentSong())
        }
        assertEquals(Song("AC/DC", "Thunderstruck"), radio.copy(artist = "AC/DC", text = "Thunderstruck").currentSong())
    }

    @Test fun sendsOnlyEncodedArtistAndTitle() {
        val query = Song("A & B", "Song #1", "Private Album").searchUrl()
        assertTrue(query.startsWith("https://musicbrainz.org/ws/2/recording/?"))
        assertTrue(query.contains("artist%3A%22A+%26+B%22"))
        assertTrue(query.contains("recording%3A%22Song+%231%22"))
        assertFalse(query.contains("Private"))
    }

    @Test fun leavesOutOnlyVersionsThatTheTitleDoesNotName() {
        fun excluded(title: String) = URLDecoder.decode(Song("Artist", title).searchUrl(), "UTF-8")
            .substringAfter(" AND NOT comment:(").substringBefore(")").split(" OR ")
        assertTrue(excluded("Alive").containsAll(listOf("live", "demo", "karaoke")))
        assertFalse("live" in excluded("Song (Live)"))
        assertTrue("remix" in excluded("Song (Live)"))
        // A studio recording is often on compilations too, so releases must not be excluded
        assertFalse(Song("Queen", "Bohemian Rhapsody").searchUrl().contains("secondarytype"))
    }

    @Test fun prefersTheEarliestAlbumOverLaterReRecordings() {
        val original = album.copy(groupId = "original", date = "1989-03-28", score = 90)
        val later = album.copy(groupId = "later", date = "2007-09-28", score = 100)
        val undated = album.copy(groupId = "undated", score = 100)
        assertEquals(listOf("original", "later"), song.coverGroups(listOf(undated, later, original)))
    }

    @Test fun requiresArtistTitleAndAnyKnownAlbum() {
        assertTrue(song.coverGroups(listOf(album.copy(song = song.copy(artist = "Cover band")))).isEmpty())
        assertTrue(song.coverGroups(listOf(album.copy(song = song.copy(title = "Karma Police (Live)")))).isEmpty())
        assertTrue(song.copy(album = "Other").coverGroups(listOf(album)).isEmpty())
        assertEquals(listOf("album"), Song("RADIOHEAD", "Karma   police", "Ok computer").coverGroups(listOf(album)))
    }

    @Test fun prefersAlbumThenOneDistinctAlternativeUnlessAlbumSpecified() {
        val single = AlbumResult(song.copy(album = song.title), "single", false, 100)
        val results = listOf(single, album, album, single.copy(groupId = "other", score = 70))
        assertEquals(listOf("album", "single"), song.coverGroups(results))
        assertEquals(listOf("single"), single.song.coverGroups(listOf(single, album)))
    }

    private fun finds(artist: String, title: String, foundArtist: String, foundTitle: String) =
        Song(artist, title).coverGroups(listOf(album.copy(song = Song(foundArtist, foundTitle, "Album")))).isNotEmpty()

    @Test fun ignoresReleaseNotesCreditsAndSpelling() {
        for ((played, found) in listOf(
            Song("Eagles", "Hotel California") to Song("Eagles", "Hotel California (2013 Remaster)"),
            Song("David Bowie", "Heroes") to Song("David Bowie", "\"Heroes\" (2017 Remaster)"),
            Song("David Bowie", "Heroes") to Song("David Bowie", "Heroes (Single Version; 2002 Digital Remaster)"),
            Song("Beyonce", "Halo") to Song("Beyoncé", "Halo"),
            Song("Beatles", "Help!") to Song("The Beatles", "Help! - Remastered 2009"),
            Song("Calvin Harris & Dua Lipa", "One Kiss") to Song("Calvin Harris", "One Kiss"),
            Song("Calvin Harris", "One Kiss (feat. Dua Lipa)") to Song("Calvin Harris", "One Kiss"),
            Song("Mark Ronson ft. Bruno Mars", "Uptown Funk") to Song("Mark Ronson", "Uptown Funk (feat. Bruno Mars)"),
            Song("Florence and the Machine", "Dog Days") to Song("Florence + The Machine", "Dog Days"),
        )) assertTrue("$played", finds(played.artist, played.title, found.artist, found.title))
    }

    @Test fun otherRecordingsStayDifferent() {
        for (title in listOf("Hello (Live)", "Hello (Live; Remastered)", "Hello (Acoustic)", "Hello (R3HAB Remix)",
            "Hello - Live at Wembley", "Hello (Karaoke Version)", "Hello Again", "Hello (Taylor's Version)")) {
            assertFalse(title, finds("Adele", "Hello", "Adele", title))
        }
        assertTrue(finds("Adele", "Hello (Live)", "Adele", "Hello (Live)"))
        assertFalse(finds("Adele", "Hello", "Adele Tribute Band", "Hello"))
        assertFalse(finds("Simon & Garfunkel", "The Boxer", "Garfunkel", "The Boxer"))
    }

    @Test fun fullArtistCreditWinsOverTheFirstName() {
        val single = AlbumResult(Song("Simon", "The Boxer", "A"), "single", false, 100)
        val duo = AlbumResult(Song("Simon & Garfunkel", "The Boxer", "B"), "duo", false, 90)
        assertEquals("duo", Song("Simon and Garfunkel", "The Boxer").coverGroups(listOf(single, duo)).first())
    }
}
