package app.pulse.homelab.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.pulse.homelab.data.ServerType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/** A host on the LAN that answered on at least one well-known port. */
data class Found(val ip: String, val ports: List<Int>, val hostname: String?) {
    val name get() = hostname?.substringBefore('.')?.takeIf { it.isNotBlank() } ?: ip
    val type get() = Discovery.guess(ports, hostname)
}

object Discovery {
    val PORTS = listOf(22, 80, 443, 8006, 8123, 8096)

    /** Port first (8006 is Proxmox only), then the name; anything else is "Other". */
    fun guess(ports: List<Int>, hostname: String?): ServerType {
        val h = hostname?.lowercase().orEmpty()
        return when {
            8006 in ports -> ServerType.PROXMOX
            8123 in ports -> ServerType.HOME_ASSISTANT
            8096 in ports -> ServerType.MEDIA
            "truenas" in h || h.startsWith("nas") -> ServerType.TRUENAS
            "opnsense" in h || "router" in h -> ServerType.OPNSENSE
            "pi" in h.split('-', '.') || "raspberry" in h -> ServerType.RASPBERRY_PI
            else -> ServerType.OTHER
        }
    }

    /** The Wi-Fi or Ethernet IPv4 address and prefix; the VPN tunnel's own subnet is no use here. */
    fun localAddress(context: Context): Pair<ByteArray, Int>? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        for (n in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(n) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) continue
            val la = cm.getLinkProperties(n)?.linkAddresses?.firstOrNull { it.address is Inet4Address } ?: continue
            return la.address.address to la.prefixLength
        }
        return null
    }

    /** Every host address of the /24 around [ip] (a bigger subnet is capped to it), without [ip] itself. */
    fun candidates(ip: ByteArray): List<String> {
        val base = ip.take(3).joinToString(".") { (it.toInt() and 0xFF).toString() }
        val own = ip[3].toInt() and 0xFF
        return (1..254).filter { it != own }.map { "$base.$it" }
    }

    /** TCP-connect scan, 100 at a time. Reverse DNS is asked only for hosts that answered. */
    suspend fun scan(context: Context): List<Found>? = coroutineScope {
        val (ip, _) = localAddress(context) ?: return@coroutineScope null
        val gate = Semaphore(100)
        val open = candidates(ip).flatMap { host -> PORTS.map { host to it } }.map { (host, port) ->
            async(Dispatchers.IO) { gate.withPermit { (host to port).takeIf { openPort(host, port) } } }
        }.awaitAll().filterNotNull().groupBy({ it.first }, { it.second })
        open.map { (host, ports) ->
            async(Dispatchers.IO) {
                val name = withTimeoutOrNull(2000) { async(Dispatchers.IO) { reverse(host) }.await() }
                Found(host, ports.sorted(), name)
            }
        }.awaitAll().sortedBy { it.ip.substringAfterLast('.').toInt() }
    }

    private fun openPort(host: String, port: Int) = runCatching { Socket().use { it.connect(InetSocketAddress(host, port), 300); true } }.getOrDefault(false)

    private fun reverse(host: String): String? = runCatching { InetAddress.getByName(host).canonicalHostName }.getOrNull()?.takeIf { it != host }
}
