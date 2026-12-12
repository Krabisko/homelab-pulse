package app.pulse.homelab.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

sealed interface Reach {
    data class Up(val latencyMs: Long, val method: Method) : Reach
    data object Down : Reach

    enum class Method(val label: String) { PING("ping"), TCP("tcp") }
}

object Reachability {
    private val TIME_RE = Regex("""time[=<]\s*([0-9]+(?:\.[0-9]+)?)\s*ms""")

    /** Extracts the round-trip time from one line of `ping` output, rounded to whole ms. */
    fun parsePingMs(output: String): Long? =
        TIME_RE.find(output)?.groupValues?.get(1)?.toDoubleOrNull()?.let { Math.round(it) }

    /** Ping first; if ping is blocked, missing, or gets no reply, try a TCP connect on [port]. */
    suspend fun check(host: String, port: Int, timeoutMs: Int = 2000): Reach = withContext(Dispatchers.IO) {
        ping(host, timeoutMs)?.let { return@withContext Reach.Up(it, Reach.Method.PING) }
        if (port in 1..65535) tcp(host, port, timeoutMs)?.let { return@withContext Reach.Up(it, Reach.Method.TCP) }
        Reach.Down
    }

    /** One TCP connect, no ping: a quick yes or no for choosing between two addresses. */
    suspend fun tcpUp(host: String, port: Int, timeoutMs: Int): Boolean = withContext(Dispatchers.IO) { port in 1..65535 && tcp(host, port, timeoutMs) != null }

    private fun ping(host: String, timeoutMs: Int): Long? = runCatching {
        val waitSec = ((timeoutMs + 999) / 1000).coerceAtLeast(1)
        val proc = ProcessBuilder("/system/bin/ping", "-c", "1", "-W", waitSec.toString(), "-n", host)
            .redirectErrorStream(true)
            .start()
        val finished = proc.waitFor(timeoutMs + 1500L, TimeUnit.MILLISECONDS)
        if (!finished) {
            proc.destroyForcibly(); return null
        }
        val out = proc.inputStream.bufferedReader().readText()
        if (proc.exitValue() != 0) null else parsePingMs(out) ?: 0L
    }.getOrNull()

    private fun tcp(host: String, port: Int, timeoutMs: Int): Long? = runCatching {
        Socket().use { s ->
            val start = System.nanoTime()
            s.connect(InetSocketAddress(host, port), timeoutMs)
            (System.nanoTime() - start) / 1_000_000
        }
    }.getOrNull()
}
