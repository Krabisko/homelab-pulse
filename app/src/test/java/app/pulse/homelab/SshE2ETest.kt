package app.pulse.homelab

import app.pulse.homelab.net.HostKeyPins
import app.pulse.homelab.net.Ssh
import app.pulse.homelab.net.SshOutcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Real SSH round trip against a throwaway sshd. Skipped unless PULSE_SSH_E2E_PORT and
 * PULSE_SSH_E2E_DIR are set (the dir holds the sshd's authorized_keys file).
 */
class SshE2ETest {
    private val port = System.getenv("PULSE_SSH_E2E_PORT")?.toIntOrNull()
    private val dir = System.getenv("PULSE_SSH_E2E_DIR")?.let(::File)
    private val user = System.getProperty("user.name")

    private class MemPins : HostKeyPins {
        val map = mutableMapOf<String, String>()
        override fun get(hostPort: String) = map[hostPort]
        override fun put(hostPort: String, keyBase64: String) { map[hostPort] = keyBase64 }
    }

    @Test fun forcedCommandRunsAndHostKeyIsPinned() = runBlocking {
        assumeTrue(port != null && dir != null)
        val marker = File(dir, "marker").apply { delete() }
        val key = Ssh.generateKey("e2e")
        File(dir, "authorized_keys").writeText("""restrict,command="touch ${marker.absolutePath}" ${key.publicLine}""" + "\n")

        val pins = MemPins()
        assertEquals(SshOutcome.Ok(), Ssh.runForced("127.0.0.1", port!!, user, key.privateKey, pins))
        assertTrue("forced command should have run", marker.exists())
        assertEquals("host key pinned on first use", 1, pins.map.size)

        // Same pin again: still OK.
        assertEquals(SshOutcome.Ok(), Ssh.runForced("127.0.0.1", port, user, key.privateKey, pins))

        // Tampered pin: refused.
        pins.map.replaceAll { _, _ -> "AAAAC3NzaC1lZDI1NTE5AAAAIOZcm5l2fE0aB1nW3l0dGFtcGVyZWRrZXlibG9iMTIz" }
        val changed = Ssh.runForced("127.0.0.1", port, user, key.privateKey, pins)
        assertTrue("expected HostKeyChanged, got $changed", changed is SshOutcome.HostKeyChanged)
    }

    @Test fun nonZeroExitAndWrongKeyAreFailures() = runBlocking {
        assumeTrue(port != null && dir != null)
        val key = Ssh.generateKey("e2e")
        File(dir, "authorized_keys").writeText("""restrict,command="echo 'sudo: a password is required' >&2; exit 1" ${key.publicLine}""" + "\n")
        val failed = Ssh.runForced("127.0.0.1", port!!, user, key.privateKey, MemPins())
        assertEquals(SshOutcome.Failed("sudo: a password is required"), failed)

        val other = Ssh.generateKey("not-authorized")
        val rejected = Ssh.runForced("127.0.0.1", port, user, other.privateKey, MemPins())
        assertTrue("$rejected", rejected is SshOutcome.Failed && rejected.message.contains("authorized_keys"))
    }

    @Test fun stdoutComesBackAndCommandReachesTheServer() = runBlocking {
        assumeTrue(port != null && dir != null)
        val key = Ssh.generateKey("e2e")
        File(dir, "authorized_keys").writeText("""restrict,command="echo got \"${'$'}SSH_ORIGINAL_COMMAND\"" ${key.publicLine}""" + "\n")
        val o = Ssh.runForced("127.0.0.1", port!!, user, key.privateKey, MemPins(), command = "AA:BB:CC:DD:EE:FF")
        assertEquals(SshOutcome.Ok("got AA:BB:CC:DD:EE:FF\n"), o)
    }
}
