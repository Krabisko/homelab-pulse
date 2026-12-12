package app.pulse.homelab

import app.pulse.homelab.data.ServerType
import app.pulse.homelab.net.Discovery
import org.junit.Assert.assertEquals
import org.junit.Test

class DiscoveryTest {
    @Test fun guessUsesPortsThenName() {
        assertEquals(ServerType.PROXMOX, Discovery.guess(listOf(22, 8006), "whatever"))
        assertEquals(ServerType.HOME_ASSISTANT, Discovery.guess(listOf(8123), null))
        assertEquals(ServerType.TRUENAS, Discovery.guess(listOf(443), "truenas.home.arpa"))
        assertEquals(ServerType.RASPBERRY_PI, Discovery.guess(listOf(22), "pi-4.lan"))
        assertEquals(ServerType.OTHER, Discovery.guess(listOf(22), null))
        assertEquals(ServerType.OPNSENSE, Discovery.guess(listOf(80, 443), "OPNsense - Login"))
        assertEquals(ServerType.DNS, Discovery.guess(listOf(80), "Pi-hole beta"))
    }

    @Test fun nameFallsBackFromHostnameToTitleToIp() {
        assertEquals("nas", app.pulse.homelab.net.Found("1.2.3.4", listOf(80), "nas.home.arpa", "x").name)
        assertEquals("TrueNAS", app.pulse.homelab.net.Found("1.2.3.4", listOf(80), null, "TrueNAS").name)
        assertEquals("1.2.3.4", app.pulse.homelab.net.Found("1.2.3.4", listOf(80), null, null).name)
    }

    @Test fun candidatesFollowThePrefixAndStopAtA24() {
        val me = byteArrayOf(192.toByte(), 168.toByte(), 1, 50)
        val c24 = Discovery.candidates(me, 24)
        assertEquals(253, c24.size)
        assertEquals(false, "192.168.1.50" in c24)
        assertEquals("192.168.1.1", c24.first())
        assertEquals(listOf("192.168.1.1", "192.168.1.2", "192.168.1.3"), Discovery.candidates(byteArrayOf(192.toByte(), 168.toByte(), 1, 4), 29).take(3))
        assertEquals(5, Discovery.candidates(byteArrayOf(192.toByte(), 168.toByte(), 1, 129.toByte()), 29).size) // .129 in .128/29: 6 hosts minus self
        assertEquals(253, Discovery.candidates(me, 16).size) // bigger than a /24 is cut to it
    }
}
