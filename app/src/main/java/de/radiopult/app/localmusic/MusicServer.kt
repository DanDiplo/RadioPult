package de.radiopult.app.localmusic

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Kleiner HTTP-Server im Heimnetz, über den das Radio die Musik vom Handy abholt
 * (UNDOK macht das genauso). Er liefert nur Stücke, die gerade in der Warteschlange sind,
 * unter /track/<id>, und nur an das Radio [client]; Bereichsanfragen (Range) für das Spulen werden unterstützt.
 */
internal class MusicServer(private val log: (String) -> Unit = {}, private val open: (Track) -> InputStream?) {

    private var socket: ServerSocket? = null
    private val connections = ArrayDeque<Socket>()

    /** Stücke, die das Radio abrufen darf. */
    @Volatile
    var allowed: Map<Long, Track> = emptyMap()

    /** The only device that gets an answer. */
    @Volatile
    var client: InetAddress? = null

    val port: Int get() = socket?.localPort ?: 0

    fun start(address: InetAddress) {
        if (socket != null) return
        val s = ServerSocket(0, 8, address)
        socket = s
        thread(name = "radiopult-music", isDaemon = true) {
            while (!s.isClosed) {
                val connection = try {
                    s.accept()
                } catch (ignored: IOException) {
                    if (!s.isClosed) Thread.sleep(200)
                    continue
                }
                if (connection.inetAddress != client) {
                    log("music server refused another device")
                    runCatching { connection.close() }
                    continue
                }
                admit(connection)
                thread(isDaemon = true) {
                    try {
                        connection.use(::serve)
                    } catch (ignored: IOException) {
                        // The radio hung up, for example to skip within the track
                    } finally {
                        synchronized(connections) { connections.remove(connection) }
                    }
                }
            }
        }
    }

    fun stop() {
        runCatching { socket?.close() }
        socket = null
        synchronized(connections) {
            connections.forEach { runCatching { it.close() } }
            connections.clear()
        }
    }

    /** A radio that opens more and more connections no longer needs the oldest one. */
    private fun admit(connection: Socket) = synchronized(connections) {
        connections.addLast(connection)
        while (connections.size > MAX_CONNECTIONS) runCatching { connections.removeFirst().close() }
    }

    private fun serve(connection: Socket) {
        connection.soTimeout = 30_000
        val out = connection.getOutputStream()
        val lines = readHead(connection.getInputStream()) ?: return out.answer("400 Bad Request")
        val parts = lines.first().split(' ')
        val method = parts[0]
        val id = parts.getOrNull(1).orEmpty().takeIf { it.startsWith(PATH) }?.removePrefix(PATH)?.substringBefore('.')?.toLongOrNull()
        val track = id?.let { allowed[it] }
        if (track == null || (method != "GET" && method != "HEAD")) return out.answer("404 Not Found")
        val range = lines.drop(1).firstOrNull { it.startsWith("range:", ignoreCase = true) }?.substringAfter(':')?.trim()
        // Open it first: a file that is gone must not look like an empty track
        val input = try {
            open(track)
        } catch (ignored: IOException) {
            null
        } catch (ignored: SecurityException) {
            null // access to the music was withdrawn
        } ?: return out.answer("404 Not Found")
        input.use { send(out, it, track, range, head = method == "HEAD") }
    }

    private fun OutputStream.answer(status: String, extra: String = "") =
        write("HTTP/1.1 $status\r\n${extra}Content-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))

    private fun send(out: OutputStream, input: InputStream, track: Track, header: String?, head: Boolean) {
        val size = track.size.takeIf { it > 0 }
        val part = if (size == null) null else byteRange(header, size)
        if (part != null && part.isEmpty()) return out.answer("416 Range Not Satisfiable", "Content-Range: bytes */$size\r\n")
        val length = part?.let { it.last - it.first + 1 } ?: size
        out.write(
            buildString {
                append(if (part != null) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
                append("Content-Type: ${track.mime.filter { it > ' ' && it < '\u007f' }}\r\n")
                append(if (size != null) "Accept-Ranges: bytes\r\n" else "Accept-Ranges: none\r\n")
                if (length != null) append("Content-Length: $length\r\n")
                if (part != null) append("Content-Range: bytes ${part.first}-${part.last}/$size\r\n")
                append("transferMode.dlna.org: Streaming\r\n")
                append("Connection: close\r\n\r\n")
            }.toByteArray(Charsets.ISO_8859_1),
        )
        if (head) return
        var skip = part?.first ?: 0L
        while (skip > 0) {
            val n = input.skip(skip)
            // Never send the wrong part of the file
            if (n <= 0 && input.read() < 0) return
            skip -= if (n <= 0) 1 else n
        }
        val buf = ByteArray(64 * 1024)
        var left = length ?: Long.MAX_VALUE
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) break
            out.write(buf, 0, n)
            left -= n
        }
        out.flush()
    }

    internal companion object {
        private const val PATH = "/track/"
        private const val MAX_CONNECTIONS = 6
        private const val MAX_HEAD = 8 * 1024

        /** Request line and headers; null if they are incomplete or too long. */
        private fun readHead(input: InputStream): List<String>? {
            val source = input.buffered()
            val head = StringBuilder()
            while (head.length < MAX_HEAD) {
                val c = source.read()
                if (c < 0) return null
                if (c == '\r'.code) continue
                if (c == '\n'.code && (head.isEmpty() || head.last() == '\n')) return head.lines().filter { it.isNotEmpty() }.ifEmpty { null }
                head.append(c.toChar())
            }
            return null
        }

        /**
         * The requested part of a file with [size] bytes. Null means all of it, also for headers that are to be ignored
         * (malformed, or several parts at once). An empty range means that there is no such part.
         */
        fun byteRange(header: String?, size: Long): LongRange? {
            val match = Regex("bytes=(\\d*)-(\\d*)").matchEntire(header?.replace(" ", "").orEmpty()) ?: return null
            val (from, to) = match.destructured
            if (from.isEmpty() && to.isEmpty()) return null
            if (from.isEmpty()) {
                // The last bytes of the file
                val count = to.toLongOrNull() ?: return null
                return if (count == 0L) LongRange.EMPTY else maxOf(0, size - count)..size - 1
            }
            val start = from.toLongOrNull() ?: return null
            val end = if (to.isEmpty()) size - 1 else to.toLongOrNull() ?: return null
            if (end < start && to.isNotEmpty()) return null
            return if (start >= size) LongRange.EMPTY else start..minOf(end, size - 1)
        }
    }
}
