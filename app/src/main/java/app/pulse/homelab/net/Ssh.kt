package app.pulse.homelab.net

import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.KeyPair
import com.jcraft.jsch.UserInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Base64

data class SshKeyPair(val privateKey: ByteArray, val publicLine: String)

/** Outcome of running one forced-command SSH call. */
sealed interface SshOutcome {
    data class Ok(val stdout: String = "") : SshOutcome
    data class Failed(val message: String) : SshOutcome
    data class HostKeyChanged(val fingerprint: String) : SshOutcome
}

/**
 * Pinned host keys, trust-on-first-use. The store is keyed by "host:port" and holds the
 * base64 key blob; anything different from the pinned value is refused.
 */
interface HostKeyPins {
    fun get(hostPort: String): String?
    fun put(hostPort: String, keyBase64: String)
}

object Ssh {
    init {
        // Android's dexer ignores the jar's Java 15 multi-release classes, so pin the
        // BouncyCastle implementations for Ed25519 signing, key generation and X25519 kex.
        JSch.setConfig("keypairgen.eddsa", "com.jcraft.jsch.bc.KeyPairGenEdDSA")
        JSch.setConfig("keypairgen_fromprivate.eddsa", "com.jcraft.jsch.bc.KeyPairGenEdDSA")
        JSch.setConfig("ssh-ed25519", "com.jcraft.jsch.bc.SignatureEd25519")
        JSch.setConfig("xdh", "com.jcraft.jsch.bc.XDH")
    }

    fun generateKey(comment: String): SshKeyPair {
        val kp = KeyPair.genKeyPair(JSch(), KeyPair.ED25519)
        // OpenSSH v1 format: the only one JSch writes for Ed25519. Unencrypted here; SecretStore encrypts it.
        val prv = ByteArrayOutputStream().also { kp.writeOpenSSHv1PrivateKey(it, null) }.toByteArray()
        val pub = ByteArrayOutputStream().also { kp.writePublicKey(it, comment) }.toString().trim()
        kp.dispose()
        return SshKeyPair(prv, pub)
    }

    /** OpenSSH-style SHA256 fingerprint of a key blob. */
    fun fingerprint(blob: ByteArray): String =
        "SHA256:" + Base64.getEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(blob))

    /**
     * How to read the end of a call. The server's forced command decides what runs; we only
     * look at its exit status. For suspend the PC may drop the link before reporting one,
     * which counts as success once the channel was open.
     */
    fun interpret(
        exitStatus: Int?,
        channelOpened: Boolean,
        dropAllowed: Boolean,
        stderr: String,
        stdout: String = "",
    ): SshOutcome =
        when {
            exitStatus == 0 -> SshOutcome.Ok(stdout)
            exitStatus == null && channelOpened && dropAllowed -> SshOutcome.Ok()
            exitStatus == null -> SshOutcome.Failed("Connection closed before the command finished")
            else -> SshOutcome.Failed(stderr.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
                ?: "Command exited with status $exitStatus")
        }

    /**
     * Connects with [privateKey] and runs the server's forced command. The server sees
     * [command] only as SSH_ORIGINAL_COMMAND; the relay wrapper reads the MAC from it.
     */
    suspend fun runForced(
        host: String,
        port: Int,
        user: String,
        privateKey: ByteArray,
        pins: HostKeyPins,
        dropAllowed: Boolean = false,
        command: String = "pulse",
        timeoutMs: Int = 8000,
    ): SshOutcome = withContext(Dispatchers.IO) {
        val repo = TofuRepository(pins, port)
        val jsch = JSch().apply {
            addIdentity("pulse", privateKey, null, null)
            hostKeyRepository = repo
        }
        var channelOpened = false
        val stderr = ByteArrayOutputStream()
        val stdout = ByteArrayOutputStream()
        val session = jsch.getSession(user, host, port)
        try {
            session.setConfig("StrictHostKeyChecking", "yes")
            session.setConfig("PreferredAuthentications", "publickey")
            session.timeout = timeoutMs
            session.connect(timeoutMs)
            val ch = session.openChannel("exec") as com.jcraft.jsch.ChannelExec
            ch.setCommand(command)
            ch.setErrStream(stderr, true)
            ch.outputStream = stdout
            ch.connect(timeoutMs)
            channelOpened = true
            val deadline = System.currentTimeMillis() + timeoutMs
            while (!ch.isClosed && session.isConnected && System.currentTimeMillis() < deadline) {
                Thread.sleep(100)
            }
            val status = if (ch.isClosed) ch.exitStatus.takeIf { it >= 0 } else null
            ch.disconnect()
            interpret(status, channelOpened, dropAllowed, stderr.toString(), stdout.toString())
        } catch (e: JSchException) {
            when {
                repo.changedFingerprint != null -> SshOutcome.HostKeyChanged(repo.changedFingerprint!!)
                channelOpened && dropAllowed -> SshOutcome.Ok()
                e.message?.contains("Auth fail", true) == true ->
                    SshOutcome.Failed("Key rejected — is the public key in authorized_keys?")
                else -> SshOutcome.Failed(e.message ?: "SSH error")
            }
        } catch (e: Exception) {
            if (channelOpened && dropAllowed) SshOutcome.Ok() else SshOutcome.Failed(e.message ?: e.javaClass.simpleName)
        } finally {
            session.disconnect()
        }
    }

    private class TofuRepository(private val pins: HostKeyPins, private val port: Int) : HostKeyRepository {
        var changedFingerprint: String? = null

        private fun id(host: String): String {
            // JSch passes "[host]:port" for non-22 ports and plain "host" for 22.
            val h = host.removePrefix("[").substringBefore("]:")
            return "$h:$port"
        }

        override fun check(host: String, key: ByteArray): Int {
            val b64 = Base64.getEncoder().encodeToString(key)
            val pinned = pins.get(id(host))
            return when (pinned) {
                null -> { pins.put(id(host), b64); HostKeyRepository.OK }
                b64 -> HostKeyRepository.OK
                else -> { changedFingerprint = fingerprint(key); HostKeyRepository.CHANGED }
            }
        }

        override fun add(hostkey: HostKey?, ui: UserInfo?) {}
        override fun remove(host: String?, type: String?) {}
        override fun remove(host: String?, type: String?, key: ByteArray?) {}
        override fun getKnownHostsRepositoryID(): String = "pulse-pins"
        override fun getHostKey(): Array<HostKey> = emptyArray()
        override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
    }
}
