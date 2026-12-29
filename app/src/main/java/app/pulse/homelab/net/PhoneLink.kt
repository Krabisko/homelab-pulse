package app.pulse.homelab.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Talks to Pulse Desktop over USB: `adb reverse` forwards this localhost port to the PC. */
object PhoneLink {
    const val SECRET = "phone_backup"
    private const val PORT = 27474
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class Request(val cmd: String, val path: String, val code: String)

    @Serializable
    private data class Signed(val mac: String, val body: String)

    /** One line of the file chooser. */
    @Serializable
    data class Row(val name: String = "", val path: String = "", val dir: Boolean = false, val files: Long = 0, val bytes: Long = 0, val picked: Long = 0)

    /** One past backup, newest first in [Status.history]. */
    @Serializable
    @Suppress("PropertyName")
    data class Run(
        val at_ms: Long = 0,
        val copied: Long = 0,
        val bytes: Long = 0,
        val failed: Long = 0,
        val result: String = "",
        val verified: Long? = null,
        val unverified: Long = 0,
        val deleted: Long = 0,
    )

    @Serializable
    @Suppress("PropertyName")
    data class Status(
        val state: String = "",
        val task: String = "",
        val listing: String = "",
        val files_done: Long = 0,
        val files_total: Long = 0,
        val bytes_done: Long = 0,
        val bytes_total: Long = 0,
        val selected_files: Long = 0,
        val selected_bytes: Long = 0,
        val eta_secs: Long = 0,
        val message: String = "",
        val error: String = "",
        val rows: List<Row>? = null,
        val history: List<Run>? = null,
    ) {
        val running get() = state in setOf("scanning", "copying", "verifying", "deleting", "restoring")
    }

    fun parse(line: String): Status = json.decodeFromString(line)

    /** Proves we hold the pairing token without sending it: the PC's one-time nonce and the request are signed. */
    fun sign(token: String, nonce: String, body: String): String {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(token.toByteArray(), "HmacSHA256")) }
        return mac.doFinal((nonce + body).toByteArray()).joinToString("") { "%02x".format(it) }
    }

    /** The status inside a reply, or null unless the PC that knows the token signed it for this request. */
    fun open(token: String, nonce: String, line: String): Status? {
        val reply = json.decodeFromString<Signed>(line)
        val expected = sign(token, nonce + "reply", reply.body)
        return if (MessageDigest.isEqual(expected.toByteArray(), reply.mac.toByteArray())) parse(reply.body) else null
    }

    /** One request, one reply. Null when the PC cannot be reached. */
    suspend fun send(token: String, cmd: String, path: String = "", code: String = ""): Status? = withContext(Dispatchers.IO) {
        runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress("127.0.0.1", PORT), 2000)
                s.soTimeout = 15000
                val reply = s.getInputStream().bufferedReader()
                val nonce = reply.readLine()
                val body = json.encodeToString(Request(cmd, path, code))
                s.getOutputStream().write((json.encodeToString(Signed(sign(token, nonce, body), body)) + "\n").toByteArray())
                val line = reply.readLine()
                // "unauthorized" cannot be signed; all it can do is show the pairing hint.
                if (line.startsWith("{\"error\"")) parse(line) else open(token, nonce, line)
            }
        }.getOrNull()
    }
}

/** Bytes per second over the last few polls, so one slow or fast second does not make the number jump. */
class SpeedMeter {
    private val samples = ArrayDeque<Pair<Long, Long>>() // time in ms, bytes done

    fun add(ms: Long, bytes: Long): Long {
        if (samples.isNotEmpty() && bytes < samples.last().second) samples.clear() // a new run
        samples.addLast(ms to bytes)
        if (samples.size > 5) samples.removeFirst()
        val (t0, b0) = samples.first()
        return if (ms > t0) (bytes - b0) * 1000 / (ms - t0) else 0
    }
}
