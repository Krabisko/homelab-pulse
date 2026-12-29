package app.pulse.homelab.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.InetSocketAddress
import java.net.Socket

/** Talks to Pulse Desktop over USB: `adb reverse` forwards this localhost port to the PC. */
object PhoneLink {
    const val SECRET = "phone_backup"
    private const val PORT = 27474
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class Request(val token: String, val cmd: String)

    @Serializable
    @Suppress("PropertyName")
    data class Status(
        val state: String = "",
        val files_done: Long = 0,
        val files_total: Long = 0,
        val bytes_done: Long = 0,
        val bytes_total: Long = 0,
        val message: String = "",
        val error: String = "",
    )

    fun parse(line: String): Status = json.decodeFromString(line)

    /** One request, one reply. Null when the PC cannot be reached. */
    suspend fun send(token: String, cmd: String): Status? = withContext(Dispatchers.IO) {
        runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress("127.0.0.1", PORT), 2000)
                s.soTimeout = 2000
                s.getOutputStream().write((json.encodeToString(Request(token, cmd)) + "\n").toByteArray())
                parse(s.getInputStream().bufferedReader().readLine())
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
