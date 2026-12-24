package de.radiopult.app

import android.annotation.SuppressLint
import android.net.DnsResolver
import android.os.Build
import android.os.CancellationSignal
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

internal const val DNS_CNAME = 5
internal const val DNS_SRV = 33

/** [priority] and [port] are only set for SRV records. */
internal data class DnsRecord(val type: Int, val target: String, val priority: Int = 0, val port: Int = 0)

/** CNAME and SRV answers of a raw DNS response. Malformed messages count as no answer. */
internal fun parseDns(message: ByteArray): List<DnsRecord> {
    var pos = 0
    fun byte(at: Int) = message[at].toInt() and 0xFF
    fun short(at: Int) = (byte(at) shl 8) or byte(at + 1)

    /** Reads a name at [start] and returns it with the position after it. Names may point to earlier ones. */
    fun name(start: Int): Pair<String, Int> {
        val labels = mutableListOf<String>()
        var at = start
        var end = -1
        repeat(128) {
            val length = byte(at)
            when {
                length == 0 -> return labels.joinToString(".") to if (end < 0) at + 1 else end
                length and 0xC0 == 0xC0 -> {
                    if (end < 0) end = at + 2
                    at = short(at) and 0x3FFF
                }
                length > 63 -> throw IndexOutOfBoundsException()
                else -> {
                    labels += String(message, at + 1, length, Charsets.US_ASCII)
                    at += length + 1
                }
            }
        }
        throw IndexOutOfBoundsException()
    }

    return try {
        val questions = short(4)
        val answers = short(6)
        pos = 12
        repeat(questions) { pos = name(pos).second + 4 }
        buildList {
            repeat(answers) {
                pos = name(pos).second
                val type = short(pos)
                val length = short(pos + 8)
                val data = pos + 10
                when (type) {
                    DNS_CNAME -> add(DnsRecord(type, name(data).first))
                    DNS_SRV -> add(DnsRecord(type, name(data + 6).first, short(data), short(data + 4)))
                }
                pos = data + length
            }
        }
    } catch (_: IndexOutOfBoundsException) {
        emptyList()
    }
}

/** Ask the phone's own DNS service. Android cannot look up these record types before version 10. */
internal suspend fun dnsLookup(name: String, type: Int): List<DnsRecord> {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
    return withTimeoutOrNull(5000) { rawLookup(name, type) }?.let(::parseDns).orEmpty().filter { it.type == type }
}

@SuppressLint("WrongConstant") // The annotation only lists A and AAAA, but any record type is accepted
@RequiresApi(Build.VERSION_CODES.Q)
private suspend fun rawLookup(name: String, type: Int): ByteArray? = suspendCancellableCoroutine { result ->
    val signal = CancellationSignal()
    result.invokeOnCancellation { signal.cancel() }
    DnsResolver.getInstance().rawQuery(
        null, name, DnsResolver.CLASS_IN, type, DnsResolver.FLAG_EMPTY, Dispatchers.IO.asExecutor(), signal,
        object : DnsResolver.Callback<ByteArray> {
            override fun onAnswer(answer: ByteArray, rcode: Int) {
                if (result.isActive) result.resume(answer.takeIf { rcode == 0 })
            }

            override fun onError(error: DnsResolver.DnsException) {
                if (result.isActive) result.resume(null)
            }
        },
    )
}
