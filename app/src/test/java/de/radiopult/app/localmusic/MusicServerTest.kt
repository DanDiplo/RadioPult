package de.radiopult.app.localmusic

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.Socket

class MusicServerTest {
    private val local = InetAddress.getByName("127.0.0.1")
    private val music = ByteArray(200_000) { (it % 251).toByte() }
    private val track = Track(7, "Song", "", "", 1000, "audio/mpeg", music.size.toLong())
    private val server = MusicServer { if (it.id == 7L) music.inputStream() else null }

    @Before fun start() {
        server.client = local
        server.allowed = mapOf(7L to track, 8L to track.copy(id = 8))
        server.start(local)
    }

    @After fun stop() = server.stop()

    private fun ask(request: String): Pair<String, ByteArray> = Socket(local, server.port).use { s ->
        s.soTimeout = 5000
        s.getOutputStream().write(request.toByteArray())
        val all = runCatching { s.getInputStream().readBytes() }.getOrDefault(ByteArray(0))
        val end = String(all, Charsets.ISO_8859_1).indexOf("\r\n\r\n")
        if (end < 0) "" to all else String(all, 0, end) to all.copyOfRange(end + 4, all.size)
    }

    private fun get(path: String, extra: String = "", method: String = "GET") = ask("$method $path HTTP/1.1\r\nHost: x\r\n$extra\r\n")

    @Test fun servesAWholeTrackAndParts() {
        val (head, body) = get("/track/7.mp3")
        assertTrue(head.startsWith("HTTP/1.1 200"))
        assertArrayEquals(music, body)
        val (partHead, part) = get("/track/7.mp3", "Range: bytes=100000-100099\r\n")
        assertTrue(partHead.startsWith("HTTP/1.1 206") && "Content-Range: bytes 100000-100099/200000" in partHead)
        assertArrayEquals(music.copyOfRange(100_000, 100_100), part)
        assertArrayEquals(music.copyOfRange(199_990, 200_000), get("/track/7.mp3", "range: bytes=-10\r\n").second)
        assertTrue(get("/track/7.mp3", "Range: bytes=200000-\r\n").first.startsWith("HTTP/1.1 416"))
    }

    @Test fun answersHeadWithoutTheTrack() {
        val (head, body) = get("/track/7.mp3", method = "HEAD")
        assertTrue("Content-Length: 200000" in head)
        assertEquals(0, body.size)
    }

    @Test fun offersNothingButTheQueue() {
        listOf("/track/9.mp3", "/", "/7.mp3", "7", "/track/../7", "/track/8.mp3").forEach {
            assertTrue(it, get(it).first.startsWith("HTTP/1.1 404"))
        }
        assertTrue(get("/track/7.mp3", method = "POST").first.startsWith("HTTP/1.1 404"))
    }

    @Test fun ignoresOtherDevices() {
        server.client = InetAddress.getByName("192.0.2.1")
        assertEquals("" to 0, get("/track/7.mp3").let { it.first to it.second.size })
        server.client = null
        assertEquals("" to 0, get("/track/7.mp3").let { it.first to it.second.size })
    }

    @Test fun survivesNonsenseAndManyConnections() {
        assertTrue(ask("GET /track/7.mp3 HTTP/1.1\r\n" + "X".repeat(8300 - 28)).first.let { it.isEmpty() || "400" in it })
        val idle = List(20) { Socket(local, server.port) }
        assertTrue(get("/track/7.mp3").first.startsWith("HTTP/1.1 200"))
        idle.forEach { it.close() }
    }

    @Test fun readsRangesLikeTheStandard() {
        fun range(h: String?) = MusicServer.byteRange(h, 1000)
        listOf(null, "", "bytes=-", "bytes=a-b", "bytes=5-2", "items=0-1", "bytes=0-1,5-6").forEach { assertNull(it, range(it)) }
        assertEquals(0L..999L, range("bytes=0-"))
        assertEquals(10L..999L, range("bytes=10-5000"))
        assertEquals(0L..999L, range("bytes=-5000"))
        assertTrue(range("bytes=1000-")!!.isEmpty())
        assertTrue(range("bytes=-0")!!.isEmpty())
    }
}
