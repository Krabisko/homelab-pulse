package app.pulse.homelab.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address

class NetworkInfo(context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)

    /** True when on Wi-Fi or Ethernet without a VPN in front, i.e. a LAN broadcast can reach the PC. */
    fun onLan(): Boolean {
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    /** Directed broadcast for the current Wi-Fi/Ethernet subnet, e.g. 192.168.1.255. */
    fun subnetBroadcast(): String? {
        val lp = cm.getLinkProperties(cm.activeNetwork) ?: return null
        val la = lp.linkAddresses.firstOrNull { it.address is Inet4Address } ?: return null
        return broadcastFor(la.address.address, la.prefixLength)
    }

    companion object {
        /** Wi-Fi, Ethernet or VPN is up: a machine that does not answer is really down, not just out of reach. */
        fun hasPath(context: Context): Boolean {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
            return caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        }

        fun broadcastFor(ip: ByteArray, prefix: Int): String {
            val addr = ip.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) }
            val mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
            val bcast = (addr and mask) or (mask.inv() and 0xFFFFFFFFL)
            return (3 downTo 0).joinToString(".") { ((bcast shr (it * 8)) and 0xFF).toString() }
        }
    }
}
