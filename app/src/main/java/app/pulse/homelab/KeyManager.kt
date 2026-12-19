package app.pulse.homelab

import android.content.Context
import app.pulse.homelab.data.SecretStore
import app.pulse.homelab.net.Ssh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The app-owned SSH keys. Each is only ever good for one forced command on one host. */
enum class KeyRole(val id: String, val comment: String) {
    WAKE("wake", "homelab-pulse-wake"),
    SUSPEND("suspend", "homelab-pulse-suspend"),
    STATS("stats", "homelab-pulse-stats"),
    RUN("run", "homelab-pulse-run"),
    SESSION("session", "homelab-pulse-session"),
}

class KeyManager(context: Context, private val secrets: SecretStore) {
    private val prefs = context.getSharedPreferences("public_keys", Context.MODE_PRIVATE)
    private val lock = Mutex()

    /** Public key line (`ssh-ed25519 AAAA… comment`), generating the pair on first use. */
    suspend fun publicKey(role: KeyRole): String = ensure(role)

    suspend fun privateKey(role: KeyRole): ByteArray {
        ensure(role)
        return withContext(Dispatchers.IO) { secrets.get(role.id) } ?: error("Missing ${role.id} key")
    }

    /** Throws away the pair; a new one is made next time (you must re-add it on the server). */
    suspend fun regenerate(role: KeyRole): String {
        lock.withLock {
            secrets.delete(role.id)
            prefs.edit().remove(role.id).apply()
        }
        return ensure(role)
    }

    private suspend fun ensure(role: KeyRole): String = lock.withLock {
        prefs.getString(role.id, null)?.let { return it }
        withContext(Dispatchers.Default) {
            val kp = Ssh.generateKey(role.comment)
            secrets.put(role.id, kp.privateKey)
            prefs.edit().putString(role.id, kp.publicLine).apply()
            kp.publicLine
        }
    }
}
