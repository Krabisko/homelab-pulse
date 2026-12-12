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
import java.net.HttpURLConnection
import java.net.Socket
import java.net.URL
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** A host on the LAN that answered on at least one well-known port. */
data class Found(val ip: String, val ports: List<Int>, val hostname: String?, val title: String? = null) {
    val name get() = hostname?.substringBefore('.')?.takeIf { it.isNotBlank() } ?: title?.take(30) ?: ip
    val type get() = Discovery.guess(ports, listOfNotNull(hostname, title).joinToString(" "))
}

object Discovery {
    val PORTS = listOf(22, 80, 443, 8006, 8123, 8096)

    /** Port first (8006 is Proxmox only), then the name; anything else is "Other". */
    fun guess(ports: List<Int>, hostname: String?): ServerType {
        val h = hostname?.lowercase().orEmpty()
        return when {
            8006 in ports || "proxmox" in h -> ServerType.PROXMOX
            8123 in ports || "home assistant" in h -> ServerType.HOME_ASSISTANT
            8096 in ports || "jellyfin" in h || "plex" in h -> ServerType.MEDIA
            "pi-hole" in h || "adguard" in h -> ServerType.DNS
            "truenas" in h || "unraid" in h || h.startsWith("nas") -> ServerType.TRUENAS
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

    /** Host addresses of the subnet [ip]/[prefix] without [ip] itself; a subnet bigger than a /24 is cut to the /24 around [ip]. */
    fun candidates(ip: ByteArray, prefix: Int): List<String> {
        val addr = ip.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) }
        val p = prefix.coerceIn(24, 30)
        val mask = (0xFFFFFFFFL shl (32 - p)) and 0xFFFFFFFFL
        val net = addr and mask
        val last = net or (mask.inv() and 0xFFFFFFFFL)
        return ((net + 1) until last).filter { it != addr }.map { a -> (3 downTo 0).joinToString(".") { ((a shr (it * 8)) and 0xFF).toString() } }
    }

    /** TCP-connect scan, 100 at a time. Reverse DNS is asked only for hosts that answered. */
    suspend fun scan(context: Context, names: Map<String, String> = emptyMap()): List<Found>? = coroutineScope {
        val (ip, prefix) = localAddress(context) ?: return@coroutineScope null
        val gate = Semaphore(100)
        val open = candidates(ip, prefix).flatMap { host -> PORTS.map { host to it } }.map { (host, port) ->
            async(Dispatchers.IO) { gate.withPermit { (host to port).takeIf { openPort(host, port) } } }
        }.awaitAll().filterNotNull().groupBy({ it.first }, { it.second })
        open.map { (host, ports) ->
            async(Dispatchers.IO) {
                val name = withTimeoutOrNull(2000) { async(Dispatchers.IO) { reverse(host) }.await() }
                val title = withTimeoutOrNull(3000) { async(Dispatchers.IO) { pageTitle(host, ports) }.await() }
                Found(host, ports.sorted(), name ?: names[host], title)
            }
        }.awaitAll().sortedBy { it.ip.substringAfterLast('.').toInt() }
    }

    private fun openPort(host: String, port: Int) = runCatching { Socket().use { it.connect(InetSocketAddress(host, port), 600); true } }.getOrDefault(false)

    private fun reverse(host: String): String? = runCatching { InetAddress.getByName(host).canonicalHostName }.getOrNull()?.takeIf { it != host }

    /** A label for the first web port that answers: page title, else the login realm or Server header. */
    private fun pageTitle(host: String, ports: List<Int>): String? {
        for ((port, tls) in listOf(443 to true, 8006 to true, 80 to false, 8123 to false, 8096 to false)) {
            if (port !in ports) continue
            val label = label(host, port, tls) ?: continue
            if (label.lowercase() !in GENERIC) return label
        }
        return null
    }

    private val GENERIC = setOf("login", "index", "welcome", "home", "sign in", "untitled", "document", "")
    private val TITLE = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val REALM = Regex("realm=\"([^\"]+)\"", RegexOption.IGNORE_CASE)

    /**
     * One GET of "/" (one redirect hop followed, http to https included). Nothing is sent but the
     * request, so self-signed certificates (every home appliance) are accepted here and nowhere else.
     */
    private fun label(host: String, port: Int, tls: Boolean, hops: Int = 1): String? = runCatching {
        val c = URL(if (tls) "https" else "http", host, port, "/").openConnection() as HttpURLConnection
        if (c is HttpsURLConnection) { c.sslSocketFactory = TRUST_ALL.socketFactory; c.hostnameVerifier = HostnameVerifier { _, _ -> true } }
        c.connectTimeout = 1500; c.readTimeout = 1500; c.instanceFollowRedirects = false
        val code = c.responseCode
        val loc = c.getHeaderField("Location")
        if (code in 301..308 && loc != null && hops > 0) {
            val u = URL(URL(if (tls) "https" else "http", host, port, "/"), loc)
            if (u.host == host) return@runCatching label(host, if (u.port > 0) u.port else u.defaultPort, u.protocol == "https", hops - 1)
        }
        val body = (if (code < 400) c.inputStream else c.errorStream)?.use { it.readNBytes(8192).decodeToString() }.orEmpty()
        TITLE.find(body)?.groupValues?.get(1)?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotBlank() }
            ?: c.getHeaderField("WWW-Authenticate")?.let { REALM.find(it)?.groupValues?.get(1) }
            ?: c.getHeaderField("Server")?.takeIf { it.isNotBlank() }
    }.getOrNull()

    private val TRUST_ALL: SSLContext by lazy {
        SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(object : X509TrustManager {
                override fun checkClientTrusted(c: Array<X509Certificate>?, t: String?) {}
                override fun checkServerTrusted(c: Array<X509Certificate>?, t: String?) {}
                override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
            }), null)
        }
    }
}
