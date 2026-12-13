package app.pulse.homelab

import android.content.SharedPreferences
import app.pulse.homelab.net.Services
import app.pulse.homelab.net.TlsPins
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import javax.net.ssl.SSLException

/** The self-signed certificate rule for TrueNAS over wss://: remember the first certificate, refuse a different one later. */
class TruenasTlsTest {
    /** In-memory stand-in for the app's SharedPreferences. */
    private class MemPrefs : SharedPreferences {
        val map = HashMap<String, Any?>()
        override fun getAll(): MutableMap<String, *> = map
        override fun getString(key: String, defValue: String?) = map[key] as String? ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?) = defValues
        override fun getInt(key: String, defValue: Int) = map[key] as Int? ?: defValue
        override fun getLong(key: String, defValue: Long) = map[key] as Long? ?: defValue
        override fun getFloat(key: String, defValue: Float) = map[key] as Float? ?: defValue
        override fun getBoolean(key: String, defValue: Boolean) = map[key] as Boolean? ?: defValue
        override fun contains(key: String) = map.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            override fun putString(key: String, value: String?) = apply { map[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = this
            override fun putInt(key: String, value: Int) = apply { map[key] = value }
            override fun putLong(key: String, value: Long) = apply { map[key] = value }
            override fun putFloat(key: String, value: Float) = apply { map[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { map[key] = value }
            override fun remove(key: String) = apply { map.remove(key) }
            override fun clear() = apply { map.clear() }
            override fun commit() = true
            override fun apply() {}
        }
    }

    @Before fun freshPins() = TlsPins.init(MemPrefs())

    /** A fake TrueNAS over TLS with [cert]; every upgrade is answered like the real one for pool.query and alert.list. */
    private fun server(cert: HeldCertificate, upgrades: Int = 2): MockWebServer = MockWebServer().apply {
        useHttps(HandshakeCertificates.Builder().heldCertificate(cert).build().sslSocketFactory(), false)
        repeat(upgrades) {
            enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val id = Regex(""""id":(\d+)""").find(text)!!.groupValues[1]
                    val result = when {
                        "auth.login_with_api_key" in text -> "true"
                        "pool.query" in text -> """[{"name":"NAS","status":"ONLINE"}]"""
                        else -> "[]"
                    }
                    webSocket.send("""{"jsonrpc":"2.0","id":$id,"result":$result}""")
                }
            }))
        }
        start(java.net.InetAddress.getByName("127.0.0.1"), 0)
    }

    private fun cert() = HeldCertificate.Builder().commonName("truenas").addSubjectAlternativeName("127.0.0.1").build()
    private fun url(s: MockWebServer) = "wss://127.0.0.1:${s.port}/api/current"
    private fun causes(e: Throwable) = generateSequence(e) { it.cause }.toList()

    @Test fun selfSignedCertificateFailsTheNormalCheckSoTheAppFallsBackToPinning() {
        val s = server(cert(), 1)
        val e = runCatching { Services.truenasRpc(url(s), "k", null) }.exceptionOrNull()
        assertTrue("got $e", e is SSLException)
        s.shutdown()
    }

    @Test fun firstCertificateIsRememberedAndAcceptedAgain() {
        val c = cert(); val s = server(c)
        assertEquals("[{\"name\":\"NAS\",\"status\":\"ONLINE\"}]", Services.truenasRpc(url(s), "k", "nas:443").first)
        assertEquals("[{\"name\":\"NAS\",\"status\":\"ONLINE\"}]", Services.truenasRpc(url(s), "k", "nas:443").first)
        s.shutdown()
    }

    @Test fun aDifferentCertificateLaterIsRefused() {
        val first = server(cert(), 1)
        Services.truenasRpc(url(first), "k", "nas:443")
        first.shutdown()
        val other = server(cert(), 1)
        val e = runCatching { Services.truenasRpc(url(other), "k", "nas:443") }.exceptionOrNull()
        assertTrue("got ${e?.let(::causes)}", e != null && causes(e).any { it.message?.contains("certificate changed") == true })
        other.shutdown()
    }
}
