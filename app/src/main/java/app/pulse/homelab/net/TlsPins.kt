package app.pulse.homelab.net

import android.content.Context
import android.content.SharedPreferences
import java.net.URL
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Trust on first use for https services: home appliances use self-signed certificates, so the first
 * certificate seen for a host:port is remembered and any other one later is refused.
 */
object TlsPins {
    private lateinit var prefs: SharedPreferences
    fun init(c: Context) { prefs = c.getSharedPreferences("tlspins", Context.MODE_PRIVATE) }

    fun key(u: URL) = "${u.host}:${if (u.port > 0) u.port else u.defaultPort}"
    fun forget(url: String) = runCatching { prefs.edit().remove(key(URL(url))).apply() }

    fun factory(key: String): SSLSocketFactory = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(c: Array<X509Certificate>?, t: String?) {}
            override fun checkServerTrusted(c: Array<X509Certificate>?, t: String?) {
                val fp = MessageDigest.getInstance("SHA-256").digest(c!![0].encoded).joinToString("") { "%02x".format(it) }
                val old = prefs.getString(key, null)
                if (old == null) prefs.edit().putString(key, fp).apply()
                else if (old != fp) throw CertificateException("certificate changed")
            }
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }), null)
    }.socketFactory
}
