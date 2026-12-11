package app.pulse.homelab.net

import app.pulse.homelab.data.WakeMethod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

enum class WakeRoute { DIRECT, RELAY }

object WakeOnLan {
    private val MAC_RE = Regex("""^([0-9A-Fa-f]{2})([:-]?)([0-9A-Fa-f]{2})(\2[0-9A-Fa-f]{2}){4}$""")

    /** Parses `AA:BB:CC:DD:EE:FF`, `AA-BB-…` or `AABBCCDDEEFF`. Returns null when invalid. */
    fun parseMac(text: String): ByteArray? {
        val t = text.trim()
        if (!MAC_RE.matches(t)) return null
        val hex = t.filter { it.isLetterOrDigit() }
        return ByteArray(6) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    /** `AA:BB:CC:DD:EE:FF`: the only form etherwake and the relay wrapper accept. */
    fun formatMac(mac: ByteArray): String = mac.joinToString(":") { "%02X".format(it) }

    /** 6 × 0xFF followed by the MAC repeated 16 times (102 bytes). */
    fun magicPacket(mac: ByteArray): ByteArray {
        require(mac.size == 6) { "MAC must be 6 bytes" }
        return ByteArray(6) { 0xFF.toByte() } + ByteArray(16 * 6) { mac[it % 6] }
    }

    /**
     * Routes to try. Auto: broadcast directly on the home LAN, go through the Proxmox relay
     * when away (VPN/cellular). No cross-fallback: a UDP broadcast never reports failure, so
     * falling back to it would hide the relay's real error, and it can't cross a VPN anyway.
     */
    fun routes(method: WakeMethod, onLan: Boolean, relayConfigured: Boolean): List<WakeRoute> = when (method) {
        WakeMethod.DIRECT -> listOf(WakeRoute.DIRECT)
        WakeMethod.PROXMOX_SSH -> listOf(WakeRoute.RELAY)
        WakeMethod.AUTO -> if (onLan || !relayConfigured) listOf(WakeRoute.DIRECT) else listOf(WakeRoute.RELAY)
    }

    /** Sends the magic packet to every address in [targets] (subnet broadcast and 255.255.255.255). */
    suspend fun sendDirect(mac: ByteArray, targets: List<String>, port: Int) = withContext(Dispatchers.IO) {
        val payload = magicPacket(mac)
        DatagramSocket().use { socket ->
            socket.broadcast = true
            for (t in targets.distinct()) {
                val addr = InetAddress.getByName(t)
                repeat(3) { socket.send(DatagramPacket(payload, payload.size, addr, port)) }
            }
        }
    }
}
