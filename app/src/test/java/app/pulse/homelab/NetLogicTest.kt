package app.pulse.homelab

import app.pulse.homelab.data.WakeMethod
import app.pulse.homelab.net.NetworkInfo
import app.pulse.homelab.net.Reachability
import app.pulse.homelab.net.Ssh
import app.pulse.homelab.net.SshOutcome
import app.pulse.homelab.net.WakeOnLan
import app.pulse.homelab.net.WakeRoute
import com.jcraft.jsch.JSch
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetLogicTest {

    @Test fun parsesMacFormats() {
        val expected = byteArrayOf(0x00, 0x1A, 0x2B, 0x3C, 0x4D, 0x5E)
        assertArrayEquals(expected, WakeOnLan.parseMac("00:1a:2b:3c:4d:5e"))
        assertArrayEquals(expected, WakeOnLan.parseMac("00-1A-2B-3C-4D-5E"))
        assertArrayEquals(expected, WakeOnLan.parseMac(" 001A2B3C4D5E "))
    }

    @Test fun rejectsBadMacs() {
        assertNull(WakeOnLan.parseMac("00:1a:2b:3c:4d"))
        assertNull(WakeOnLan.parseMac("00:1a:2b:3c:4d:5g"))
        assertNull(WakeOnLan.parseMac("00:1a-2b:3c:4d:5e")) // mixed separators
        assertNull(WakeOnLan.parseMac(""))
    }

    @Test fun formatsMacWithColons() {
        assertEquals("00:1A:2B:3C:4D:5E", WakeOnLan.formatMac(WakeOnLan.parseMac("00-1a-2b-3c-4d-5e")!!))
        assertEquals("00:1A:2B:3C:4D:5E", WakeOnLan.formatMac(WakeOnLan.parseMac("001a2b3c4d5e")!!))
    }

    @Test fun relayMustConfirmTheRequestedMac() {
        val mac = "AA:BB:CC:DD:EE:FF"
        assertTrue(PcController.relayResult("pulse-wake ok $mac\n", mac, "PC").ok)
        // Old fixed-MAC relay line: exit 0, no output, possibly woke a different PC.
        assertFalse(PcController.relayResult("", mac, "PC").ok)
        assertFalse(PcController.relayResult("pulse-wake ok 11:22:33:44:55:66", mac, "PC").ok)
    }

    @Test fun magicPacketLayout() {
        val mac = WakeOnLan.parseMac("AA:BB:CC:DD:EE:FF")!!
        val p = WakeOnLan.magicPacket(mac)
        assertEquals(102, p.size)
        for (i in 0 until 6) assertEquals(0xFF.toByte(), p[i])
        for (rep in 0 until 16) assertArrayEquals(mac, p.copyOfRange(6 + rep * 6, 12 + rep * 6))
    }

    @Test fun wakeRouteSelection() {
        assertEquals(listOf(WakeRoute.DIRECT), WakeOnLan.routes(WakeMethod.AUTO, onLan = true, relayConfigured = true))
        // Off the LAN the relay's own result must surface; no silent broadcast fallback.
        assertEquals(listOf(WakeRoute.RELAY), WakeOnLan.routes(WakeMethod.AUTO, onLan = false, relayConfigured = true))
        assertEquals(listOf(WakeRoute.DIRECT), WakeOnLan.routes(WakeMethod.AUTO, onLan = false, relayConfigured = false))
        assertEquals(listOf(WakeRoute.DIRECT), WakeOnLan.routes(WakeMethod.DIRECT, onLan = false, relayConfigured = true))
        assertEquals(listOf(WakeRoute.RELAY), WakeOnLan.routes(WakeMethod.PROXMOX_SSH, onLan = true, relayConfigured = true))
    }

    @Test fun parsesPingOutput() {
        val linux = "64 bytes from 192.168.1.10: icmp_seq=1 ttl=64 time=0.523 ms"
        assertEquals(1L, Reachability.parsePingMs(linux))
        assertEquals(12L, Reachability.parsePingMs("icmp_seq=1 ttl=63 time=12.4 ms"))
        assertEquals(1L, Reachability.parsePingMs("time<1 ms"))
        assertNull(Reachability.parsePingMs("Request timeout for icmp_seq 0"))
    }

    @Test fun subnetBroadcast() {
        assertEquals("192.168.1.255", NetworkInfo.broadcastFor(byteArrayOf(192.toByte(), 168.toByte(), 1, 42), 24))
        assertEquals("10.0.15.255", NetworkInfo.broadcastFor(byteArrayOf(10, 0, 12, 7), 22))
    }

    @Test fun suspendDropCountsAsSuccess() {
        assertEquals(SshOutcome.Ok(), Ssh.interpret(null, channelOpened = true, dropAllowed = true, stderr = ""))
        assertTrue(Ssh.interpret(null, channelOpened = true, dropAllowed = false, stderr = "") is SshOutcome.Failed)
        assertTrue(Ssh.interpret(null, channelOpened = false, dropAllowed = true, stderr = "") is SshOutcome.Failed)
        assertEquals(SshOutcome.Ok(), Ssh.interpret(0, channelOpened = true, dropAllowed = false, stderr = ""))
        val f = Ssh.interpret(1, true, true, "\nsudo: a password is required\n") as SshOutcome.Failed
        assertEquals("sudo: a password is required", f.message)
    }

    @Test fun generatesLoadableEd25519KeyWithBouncyCastle() {
        val kp = Ssh.generateKey("test-comment")
        assertTrue(kp.publicLine, kp.publicLine.startsWith("ssh-ed25519 AAAA"))
        assertTrue(kp.publicLine.endsWith("test-comment"))
        // JSch must be able to load what it wrote, exactly as the app does at connect time.
        JSch().addIdentity("t", kp.privateKey, null, null)
        assertTrue(Ssh.fingerprint(byteArrayOf(1, 2, 3)).startsWith("SHA256:"))
    }
}
