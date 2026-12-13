package app.pulse.homelab.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts small blobs (SSH private keys) with an AES-256-GCM key that lives in the
 * Android Keystore and never leaves it. Files are stored as IV(12) || ciphertext.
 */
class SecretStore(context: Context) {
    private val dir = File(context.noBackupFilesDir, "secrets").apply { mkdirs() }

    fun put(name: String, plain: ByteArray) {
        val c = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = c.iv + c.doFinal(plain)
        // Written beside the real file and renamed over it: a crash half-way must not leave a cut-off key or token behind.
        val tmp = File(dir, "$name.enc.tmp")
        tmp.writeBytes(out)
        if (!tmp.renameTo(File(dir, "$name.enc"))) { tmp.delete(); error("Could not save $name") }
    }

    fun get(name: String): ByteArray? {
        val f = File(dir, "$name.enc")
        if (!f.exists()) return null
        val data = f.readBytes()
        val c = Cipher.getInstance(TRANSFORM)
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
        return c.doFinal(data, 12, data.size - 12)
    }

    fun delete(name: String) {
        File(dir, "$name.enc").delete()
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private companion object {
        const val ALIAS = "pulse_secrets"
        const val TRANSFORM = "AES/GCM/NoPadding"
    }
}
