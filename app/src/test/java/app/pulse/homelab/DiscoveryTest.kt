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
        assertEquals(ServerType.RASPBERRY_PI, Discovery.guess(listOf(22), "pi-hole.lan"))
        assertEquals(ServerType.OTHER, Discovery.guess(listOf(22), null))
    }

    @Test fun candidatesCoverTheSubnetWithoutSelf() {
        val c = Discovery.candidates(byteArrayOf(192.toByte(), 168.toByte(), 1, 50))
        assertEquals(253, c.size)
        assertEquals(false, "192.168.1.50" in c)
        assertEquals("192.168.1.1", c.first())
    }
}
