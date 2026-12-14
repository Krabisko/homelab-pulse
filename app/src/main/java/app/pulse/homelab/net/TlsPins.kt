package app.pulse.homelab.net

import android.content.Context
import android.content.SharedPreferences
import java.net.URL
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Fallback for https services whose certificate Android does not trust (home appliances are self-signed):
 * the first certificate seen for a host:port is remembered and any other one later is refused.
 * Services with a real certificate never get here.
 */
object TlsPins {
    private lateinit var prefs: SharedPreferences
    fun init(c: Context) { prefs = c.getSharedPreferences("tlspins", Context.MODE_PRIVATE) }
    internal fun init(p: SharedPreferences) { prefs = p }

    /** host:port pairs whose certificate failed the normal check; they go straight to the pinned check. */
    val selfSigned: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    fun key(u: URL) = "${u.host}:${if (u.port > 0) u.port else u.defaultPort}"
    fun forget(url: String) = runCatching { val k = key(URL(url)); prefs.edit().remove(k).apply(); selfSigned -= k }

    fun trust(key: String): X509TrustManager = object : X509TrustManager {
        override fun checkClientTrusted(c: Array<X509Certificate>?, t: String?) {}
        override fun checkServerTrusted(c: Array<X509Certificate>?, t: String?) {
            val fp = fingerprint(c!![0].encoded)
            val old = prefs.getString(key, null)
            if (old == null) prefs.edit().putString(key, fp).apply()
            else if (old != fp) throw CertificateException("certificate changed")
        }
        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
    }

    /** Accepts the host only when the certificate it presented is the pinned one (the trust manager has just stored or checked it). */
    fun verifier(key: String): HostnameVerifier = HostnameVerifier { _, session ->
        runCatching { fingerprint(session.peerCertificates[0].encoded) == prefs.getString(key, null) }.getOrDefault(false)
    }

    private fun fingerprint(der: ByteArray) = MessageDigest.getInstance("SHA-256").digest(der).joinToString("") { "%02x".format(it) }

    fun factory(key: String): SSLSocketFactory = SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(trust(key)), null) }.socketFactory
}
