package app.pulse.homelab

import app.pulse.homelab.data.Connector
import app.pulse.homelab.data.Server
import app.pulse.homelab.data.ServerType
import app.pulse.homelab.net.Services
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import kotlin.concurrent.thread

class ServicesTest {
    private fun srv(c: Connector?, url: String) = Server(name = "x", host = "127.0.0.1", type = ServerType.OTHER, checkPort = 80, connector = c?.name.orEmpty(), connectorUrl = url)

    @Test fun noConnectorGivesNothing() = runBlocking { assertNull(Services.summary(srv(null, ""), null)) }

    @Test fun nutReadsStatusChargeAndRuntime() = runBlocking {
        val ss = ServerSocket(0)
        thread {
            ss.accept().use { s ->
                val rd = s.getInputStream().bufferedReader(); val out = s.getOutputStream()
                fun say(t: String) { out.write("$t\n".toByteArray()); out.flush() }
                while (true) {
                    when (val l = rd.readLine() ?: break) {
                        "LIST UPS" -> { say("BEGIN LIST UPS"); say("UPS apc \"Back-UPS\""); say("END LIST UPS") }
                        "GET VAR apc ups.status" -> say("VAR apc ups.status \"OL CHRG\"")
                        "GET VAR apc battery.charge" -> say("VAR apc battery.charge \"100\"")
                        "GET VAR apc battery.runtime" -> say("VAR apc battery.runtime \"2700\"")
                        else -> say("ERR UNKNOWN $l")
                    }
                }
            }
        }
        assertEquals("UPS: on mains · 100% · 45 min left", Services.summary(srv(Connector.NUT, "127.0.0.1:${ss.localPort}"), null))
    }

    @Test fun unreachableServiceReportsNoAnswerInsteadOfThrowing() = runBlocking {
        val port = ServerSocket(0).use { it.localPort } // closed again: nothing listens
        assertTrue(Services.summary(srv(Connector.JELLYFIN, "http://127.0.0.1:$port"), "t")!!.endsWith("no answer"))
    }

    private fun http(handler: (method: String, path: String, headers: com.sun.net.httpserver.Headers) -> Pair<Int, String>): Pair<com.sun.net.httpserver.HttpServer, String> {
        val h = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        h.createContext("/") { ex ->
            val (code, body) = handler(ex.requestMethod, ex.requestURI.toString(), ex.requestHeaders)
            val b = body.toByteArray(); ex.sendResponseHeaders(code, if (b.isEmpty()) -1 else b.size.toLong()); if (b.isNotEmpty()) ex.responseBody.use { it.write(b) }; ex.close()
        }
        h.start(); return h to "http://127.0.0.1:${h.address.port}"
    }

    @Test fun jellyfinCountsStreamsAndWrongTokenIsReported() = runBlocking {
        val (h, url) = http { _, _, hd ->
            if (hd.getFirst("X-Emby-Token") != "good") 401 to "" else 200 to """[{"NowPlayingItem":{}},{"Id":"2"}]"""
        }
        assertEquals("Jellyfin: 1 streaming", Services.summary(srv(Connector.JELLYFIN, url), "good"))
        assertEquals("Jellyfin: wrong token", Services.summary(srv(Connector.JELLYFIN, url), "bad"))
        h.stop(0)
    }

    @Test fun piholeV6LogsInReadsAndLogsOut() = runBlocking {
        val calls = mutableListOf<String>()
        val (h, url) = http { m, path, hd ->
            calls += "$m $path"
            when {
                m == "POST" && path == "/api/auth" -> 200 to """{"session":{"sid":"abc"}}"""
                path == "/api/stats/summary" && hd.getFirst("sid") == "abc" -> 200 to """{"queries":{"total":1234,"percent_blocked":8.4}}"""
                m == "DELETE" -> 204 to ""
                else -> 404 to ""
            }
        }
        assertEquals("Pi-hole: 1234 queries · 8% blocked", Services.summary(srv(Connector.PIHOLE, url), "pw"))
        assertTrue(calls.toString(), "DELETE /api/auth" in calls)
        h.stop(0)
    }

    @Test fun piholeV5FallsBackToTokenQuery() = runBlocking {
        val (h, url) = http { _, path, _ ->
            if (path.startsWith("/admin/api.php?summaryRaw&auth=tok")) 200 to """{"dns_queries_today":50,"ads_percentage_today":20.0}""" else 404 to ""
        }
        assertEquals("Pi-hole: 50 queries · 20% blocked", Services.summary(srv(Connector.PIHOLE, url), "tok"))
        h.stop(0)
    }
}

class NutTargetTest {
    @Test fun hostAndPortComeFromTheFieldElseTheMachine() {
        assertEquals("10.0.0.9" to 3493, Services.nutTarget("10.0.0.9:3493", "10.0.0.2", 3493))
        assertEquals("10.0.0.9" to 3494, Services.nutTarget("10.0.0.9:3494", "10.0.0.2", 3493))
        assertEquals("10.0.0.9" to 3493, Services.nutTarget("10.0.0.9", "10.0.0.2", 3493))
        assertEquals("10.0.0.2" to 3493, Services.nutTarget("http://10.0.0.2:3493", "10.0.0.2", 3493))
    }

    @Test fun proxmoxGuestsSkipTemplatesAndSort() {
        val g = Services.parseGuests("""{"data":[
            {"vmid":200,"name":"web","node":"pve","type":"lxc","status":"stopped"},
            {"vmid":100,"name":"nas","node":"pve","type":"qemu","status":"running"},
            {"vmid":9000,"name":"tmpl","node":"pve","type":"qemu","status":"stopped","template":1},
            {"vmid":1,"node":"pve","type":"storage"}]}""")
        assertEquals(listOf(100, 200), g.map { it.vmid })
        assertEquals(listOf(true, false), g.map { it.running })
    }

    @Test fun opnsenseCountsOnlineGateways() {
        assertEquals("OPNsense: 1/2 gateways online", Services.opnsenseLine("""{"items":[{"name":"WAN","status":"none","status_translated":"Online"},{"name":"WAN2","status":"down","status_translated":"Offline"}]}"""))
        assertEquals("OPNsense: 0/0 gateways online", Services.opnsenseLine("{}"))
    }

    @Test fun arpAcceptsListOrRowsAndPrefersHostname() {
        val rows = """[{"ip":"192.168.1.5","hostname":"printer","manufacturer":"HP"},{"ip":"192.168.1.6","hostname":"?","manufacturer":"Apple"},{"ip":"192.168.1.7","hostname":""}]"""
        val expect = mapOf("192.168.1.5" to "printer", "192.168.1.6" to "Apple")
        assertEquals(expect, Services.parseArp(rows))
        assertEquals(expect, Services.parseArp("""{"rows":$rows}"""))
    }

    @Test fun truenasLineShowsPoolsAndOpenAlerts() {
        assertEquals(
            "TrueNAS: tank online · 1 alert",
            Services.truenasLine("""[{"name":"tank","status":"ONLINE"}]""", """[{"dismissed":false},{"dismissed":true}]"""),
        )
        assertEquals("TrueNAS: no pools", Services.truenasLine("[]", "[]"))
    }

    /** Fake TrueNAS: accepts only key "good", answers pool.query and alert.list. */
    private fun fakeTruenas(): okhttp3.mockwebserver.MockWebServer = okhttp3.mockwebserver.MockWebServer().apply {
        enqueue(okhttp3.mockwebserver.MockResponse().withWebSocketUpgrade(object : okhttp3.WebSocketListener() {
            override fun onMessage(webSocket: okhttp3.WebSocket, text: String) {
                val id = Regex(""""id":(\d+)""").find(text)!!.groupValues[1]
                val result = when {
                    "auth.login_with_api_key" in text -> if ("\"good\"" in text) "true" else "false"
                    "pool.query" in text -> """[{"name":"NAS","status":"ONLINE"}]"""
                    else -> """[{"dismissed":false}]"""
                }
                webSocket.send("""{"jsonrpc":"2.0","id":$id,"result":$result}""")
            }
        }))
        start()
    }

    @Test fun truenasReadsPoolsAndAlertsOverWebSocket() {
        val s = fakeTruenas()
        val (pools, alerts) = Services.truenasRpc(s.url("/api/current").toString().replaceFirst("http", "ws"), "good", null)
        assertEquals("TrueNAS: NAS online · 1 alert", Services.truenasLine(pools, alerts))
        s.shutdown()
    }

    @Test fun truenasWrongKeyIs401() {
        val s = fakeTruenas()
        val e = runCatching { Services.truenasRpc(s.url("/api/current").toString().replaceFirst("http", "ws"), "bad", null) }.exceptionOrNull()
        assertTrue(e is Services.HttpError && e.code == 401)
        s.shutdown()
    }
}
