package app.pulse.homelab.net

import app.pulse.homelab.data.Connector
import app.pulse.homelab.data.Server
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

/**
 * One-line status from a service on a machine, read with a read-only API token. Tokens travel only
 * over the URL you typed; https uses the normal certificate check, and falls back to remembering the first certificate (see [TlsPins]) for self-signed appliances.
 */
object Services {
    private val json = Json { ignoreUnknownKeys = true }

    /** Short text for the dashboard, or a short error such as "wrong token". Never throws. */
    suspend fun summary(s: Server, token: String?): String? {
        val c = Connector.fromName(s.connector) ?: return null
        val base = baseUrl(s, c)
        if (c.needsToken && token.isNullOrBlank()) return "${c.label}: no token yet"
        return withContext(Dispatchers.IO) {
            runCatching { fetch(c, base, token.orEmpty(), s.host) }.getOrElse { e ->
                when {
                    e is HttpError && e.code == 404 && c == Connector.TRUENAS -> "TrueNAS: API not found (needs a newer version)"
                    e is HttpError && (e.code == 401 || e.code == 403) -> "${c.label}: wrong token"
                    e is HttpError -> "${c.label}: HTTP ${e.code}"
                    else -> "${c.label}: no answer"
                }
            }
        }
    }

    private fun fetch(c: Connector, base: String, token: String, host: String): String = when (c) {
        Connector.PIHOLE -> pihole(base, token)
        Connector.JELLYFIN -> {
            val n = json.parseToJsonElement(get("$base/Sessions", mapOf("X-Emby-Token" to token))).jsonArray
                .count { it.jsonObject["NowPlayingItem"] != null }
            if (n == 0) "Jellyfin: idle" else "Jellyfin: $n streaming"
        }
        Connector.PLEX -> {
            val n = json.parseToJsonElement(get("$base/status/sessions", mapOf("X-Plex-Token" to token, "Accept" to "application/json")))
                .jsonObject["MediaContainer"]?.jsonObject?.get("size")?.jsonPrimitive?.intOrNull ?: 0
            if (n == 0) "Plex: idle" else "Plex: $n streaming"
        }
        Connector.HOME_ASSISTANT -> {
            val states = json.parseToJsonElement(get("$base/api/states", mapOf("Authorization" to "Bearer $token"))).jsonArray
            val bad = states.count { it.jsonObject["state"]?.jsonPrimitive?.contentOrNull == "unavailable" }
            "${states.size} entities" + if (bad > 0) " · $bad unavailable" else ""
        }
        Connector.SONARR, Connector.RADARR -> {
            val h = mapOf("X-Api-Key" to token)
            val queued = json.parseToJsonElement(get("$base/api/v3/queue/status", h)).jsonObject["totalCount"]?.jsonPrimitive?.intOrNull ?: 0
            val issues = json.parseToJsonElement(get("$base/api/v3/health", h)).jsonArray.size
            "${c.label}: $queued queued" + if (issues > 0) " · $issues health issue${if (issues > 1) "s" else ""}" else ""
        }
        Connector.NUT -> nutTarget(base, host, c.defaultPort).let { (h, p) -> nut(h, p) }
        Connector.PROXMOX -> proxmoxGuests(base, token).let { g -> "Proxmox: ${g.count { it.running }}/${g.size} guests running" }
        Connector.OPNSENSE -> opnsenseLine(get("$base/api/routes/gateway/status", basic(token)))
        Connector.TRUENAS -> truenas(base, token).let { (pools, alerts) -> truenasLine(pools, alerts) }
    }

    /** "OPNsense: 1/2 gateways online" from the gateway status reply. */
    fun opnsenseLine(text: String): String {
        val gw = json.parseToJsonElement(text).jsonObject["items"]?.jsonArray.orEmpty()
        val up = gw.count { g -> g.jsonObject["status_translated"]?.jsonPrimitive?.contentOrNull.equals("online", true) || g.jsonObject["status"]?.jsonPrimitive?.contentOrNull == "none" }
        return "OPNsense: $up/${gw.size} gateways online"
    }

    /** "TrueNAS: tank online · 2 alerts" from the pool list and the alert list. */
    fun truenasLine(poolsText: String, alertsText: String): String {
        val pools = json.parseToJsonElement(poolsText).jsonArray.joinToString(", ") {
            val o = it.jsonObject; "${o["name"]?.jsonPrimitive?.contentOrNull} ${o["status"]?.jsonPrimitive?.contentOrNull?.lowercase()}"
        }
        val alerts = json.parseToJsonElement(alertsText).jsonArray.count { it.jsonObject["dismissed"]?.jsonPrimitive?.contentOrNull != "true" }
        return "TrueNAS: ${pools.ifBlank { "no pools" }}" + if (alerts > 0) " · $alerts alert${if (alerts > 1) "s" else ""}" else ""
    }

    /** Pools and alerts as JSON text, over the JSON-RPC WebSocket (REST is gone in newer TrueNAS). Same certificate rule as [request]. */
    private fun truenas(base: String, token: String): Pair<String, String> {
        val url = base.replaceFirst("http", "ws") + "/api/current"
        val key = TlsPins.key(URL(base))
        if (base.startsWith("https") && key !in TlsPins.selfSigned) {
            try { return truenasRpc(url, token, null) } catch (_: javax.net.ssl.SSLException) { TlsPins.selfSigned += key }
        }
        return truenasRpc(url, token, key.takeIf { base.startsWith("https") })
    }

    /** Logs in with the API key, then asks `pool.query` and `alert.list`. A refused key throws [HttpError] 401. */
    internal fun truenasRpc(url: String, token: String, pinKey: String?): Pair<String, String> {
        val client = okhttp3.OkHttpClient.Builder().connectTimeout(2500, java.util.concurrent.TimeUnit.MILLISECONDS).readTimeout(3000, java.util.concurrent.TimeUnit.MILLISECONDS).apply {
            if (pinKey != null) sslSocketFactory(TlsPins.factory(pinKey), TlsPins.trust(pinKey)).hostnameVerifier { _, _ -> true }
        }.build()
        val done = java.util.concurrent.CompletableFuture<Pair<String, String>>()
        val results = HashMap<Int, String>()
        fun call(ws: okhttp3.WebSocket, id: Int, method: String, params: String) =
            ws.send("""{"jsonrpc":"2.0","id":$id,"method":"$method","params":$params}""")
        val ws = client.newWebSocket(okhttp3.Request.Builder().url(url).build(), object : okhttp3.WebSocketListener() {
            override fun onOpen(webSocket: okhttp3.WebSocket, response: okhttp3.Response) { call(webSocket, 1, "auth.login_with_api_key", JsonArray(listOf(JsonPrimitive(token))).toString()) }
            override fun onMessage(webSocket: okhttp3.WebSocket, text: String) {
                val m = json.parseToJsonElement(text).jsonObject
                val id = m["id"]?.jsonPrimitive?.intOrNull ?: return
                val r = m["result"]
                when {
                    id == 1 && r?.jsonPrimitive?.contentOrNull != "true" -> done.completeExceptionally(HttpError(401))
                    id == 1 -> { call(webSocket, 2, "pool.query", "[]"); call(webSocket, 3, "alert.list", "[]") }
                    m["error"] != null -> done.completeExceptionally(HttpError(500))
                    else -> { results[id] = r.toString(); if (results.size == 2) done.complete(results.getValue(2) to results.getValue(3)) }
                }
            }
            override fun onFailure(webSocket: okhttp3.WebSocket, t: Throwable, response: okhttp3.Response?) { done.completeExceptionally(response?.let { HttpError(it.code) } ?: t) }
        })
        try { return done.get(6, java.util.concurrent.TimeUnit.SECONDS) }
        catch (e: java.util.concurrent.ExecutionException) { throw e.cause ?: e }
        finally { ws.cancel(); client.dispatcher.executorService.shutdown(); client.connectionPool.evictAll() }
    }

    fun baseUrl(s: Server, c: Connector) = s.connectorUrl.trim().trimEnd('/').ifBlank { "${if (c.https) "https" else "http"}://${s.host}:${c.defaultPort}" }

    private fun basic(token: String) = mapOf("Authorization" to "Basic " + java.util.Base64.getEncoder().encodeToString(token.toByteArray()))

    class Guest(val vmid: Int, val name: String, val node: String, val kind: String, val running: Boolean)

    /** Every VM and container on the cluster (templates left out). Needs an API token with audit rights. */
    fun proxmoxGuests(base: String, token: String): List<Guest> =
        parseGuests(get("$base/api2/json/cluster/resources?type=vm", mapOf("Authorization" to "PVEAPIToken=$token")))

    fun parseGuests(text: String): List<Guest> =
        json.parseToJsonElement(text).jsonObject["data"]!!.jsonArray.map { it.jsonObject }.filter { it["template"]?.jsonPrimitive?.intOrNull != 1 }.map {
            Guest(it["vmid"]!!.jsonPrimitive.int, it["name"]?.jsonPrimitive?.contentOrNull ?: "?", it["node"]!!.jsonPrimitive.content,
                it["type"]!!.jsonPrimitive.content, it["status"]?.jsonPrimitive?.contentOrNull == "running")
        }.filter { it.kind == "qemu" || it.kind == "lxc" }.sortedBy { it.vmid }

    /** [op] is one of start, shutdown, reboot, stop. Returns the task id Proxmox answers with. */
    fun proxmoxPower(base: String, token: String, g: Guest, op: String): String {
        require(op in setOf("start", "shutdown", "reboot", "stop") && g.node.matches(Regex("[A-Za-z0-9.-]+")))
        return post("$base/api2/json/nodes/${g.node}/${g.kind}/${g.vmid}/status/$op", "", mapOf("Authorization" to "PVEAPIToken=$token"))
    }

    /** IP to name from the router's ARP table, so the LAN scan can name hosts that have no reverse DNS. Empty on any failure. */
    fun arpNames(s: Server, token: String): Map<String, String> = runCatching {
        val base = s.connectorUrl.trim().trimEnd('/').ifBlank { "https://${s.host}" }
        parseArp(get("$base/api/diagnostics/interface/search_arp", basic(token)))
    }.getOrDefault(emptyMap())

    /** IP to name from an ARP table reply (a list, or an object with "rows"). The host name wins over the maker's name. */
    fun parseArp(text: String): Map<String, String> {
        val root = json.parseToJsonElement(text)
        val rows = (root as? JsonArray) ?: root.jsonObject["rows"]!!.jsonArray
        return rows.map { it.jsonObject }.mapNotNull { r ->
            val ip = r["ip"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val n = r["hostname"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() && it != "?" } ?: r["manufacturer"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            n?.let { ip to it }
        }.toMap()
    }

    /** Pause blocking on a Pi-hole for [seconds], or resume it when null. Never throws; returns "ok" or a short error. */
    fun piholePause(s: Server, token: String, seconds: Int?): String = runCatching {
        val base = s.connectorUrl.trim().trimEnd('/').ifBlank { "http://${s.host}:80" }
        piholeSession(base, token,
            v5 = { get("$base/admin/api.php?${if (seconds == null) "enable" else "disable=$seconds"}&auth=$token", emptyMap()) },
            v6 = { sid -> post("$base/api/dns/blocking", if (seconds == null) """{"blocking":true}""" else """{"blocking":false,"timer":$seconds}""", mapOf("sid" to sid)) })
        "ok"
    }.getOrElse { "${s.name}: ${it.message}" }

    /** NUT address: "host", "host:port" or a URL; a blank field falls back to the machine's own host. */
    fun nutTarget(base: String, ownHost: String, defaultPort: Int): Pair<String, Int> {
        val t = base.removePrefix("http://").removePrefix("https://").trimEnd('/')
        val h = t.substringBeforeLast(':').takeIf { it.isNotBlank() } ?: ownHost
        return h to (t.substringAfterLast(':', "").toIntOrNull() ?: defaultPort)
    }

    /** v6: log in for a session, run [v6], log out (sessions are limited). v5 has no sessions: [v5] with the token in the query. */
    private fun <T> piholeSession(base: String, token: String, v5: () -> T, v6: (String) -> T): T {
        val login = runCatching { post("$base/api/auth", """{"password":${JsonPrimitive(token)}}""") }
        val body = login.getOrNull()
        if (body == null) {
            if ((login.exceptionOrNull() as? HttpError)?.code == 404) return v5()
            throw login.exceptionOrNull()!!
        }
        val sid = json.parseToJsonElement(body).jsonObject["session"]?.jsonObject?.get("sid")?.jsonPrimitive?.contentOrNull ?: throw HttpError(401)
        try { return v6(sid) } finally { runCatching { request("DELETE", "$base/api/auth", mapOf("sid" to sid), null) } }
    }

    private fun pihole(base: String, token: String): String = piholeSession(base, token,
        v5 = {
            val o = json.parseToJsonElement(get("$base/admin/api.php?summaryRaw&auth=$token", emptyMap())).jsonObject
            piholeLine(o["dns_queries_today"]?.jsonPrimitive?.intOrNull, o["ads_percentage_today"]?.jsonPrimitive?.doubleOrNull)
        },
        v6 = { sid ->
            val q = json.parseToJsonElement(get("$base/api/stats/summary", mapOf("sid" to sid))).jsonObject["queries"]?.jsonObject
            piholeLine(q?.get("total")?.jsonPrimitive?.intOrNull, q?.get("percent_blocked")?.jsonPrimitive?.doubleOrNull)
        })

    private fun piholeLine(total: Int?, pct: Double?) = "Pi-hole: ${total ?: "?"} queries" + (pct?.let { " · %.0f%% blocked".format(it) } ?: "")

    /** NUT speaks a plain text protocol on port 3493 and needs no login. Reports the first UPS. */
    private fun nut(host: String, port: Int): String = Socket().use { s ->
        s.connect(InetSocketAddress(host, port), 2000); s.soTimeout = 2000
        val out = s.getOutputStream(); val rd = s.getInputStream().bufferedReader()
        fun ask(cmd: String): List<String> {
            out.write("$cmd\n".toByteArray()); out.flush()
            val lines = mutableListOf<String>()
            while (true) { val l = rd.readLine() ?: break; lines += l; if (l.startsWith("END LIST") || l.startsWith("VAR ") || l.startsWith("ERR")) break }
            return lines
        }
        val ups = ask("LIST UPS").firstOrNull { it.startsWith("UPS ") }?.split(' ')?.getOrNull(1) ?: return "UPS: none found"
        fun v(name: String) = ask("GET VAR $ups $name").firstOrNull { it.startsWith("VAR ") }?.substringAfter('"')?.substringBeforeLast('"')
        val status = v("ups.status")?.let { if (it.startsWith("OL")) "on mains" else if (it.startsWith("OB")) "ON BATTERY" else it } ?: "?"
        listOfNotNull("UPS: $status", v("battery.charge")?.let { "$it%" }, v("battery.runtime")?.toIntOrNull()?.let { "${it / 60} min left" }).joinToString(" · ")
    }

    class HttpError(val code: Int) : Exception("HTTP $code")

    private fun get(url: String, headers: Map<String, String>) = request("GET", url, headers, null)
    private fun post(url: String, body: String, headers: Map<String, String> = emptyMap()) = request("POST", url, mapOf("Content-Type" to "application/json") + headers, body)

    /** https: the normal Android check first (real certificates, host name). Only when that fails does the remembered-certificate check take over, for self-signed appliances. */
    private fun request(method: String, url: String, headers: Map<String, String>, body: String?): String {
        val key = TlsPins.key(URL(url))
        if (url.startsWith("https") && key !in TlsPins.selfSigned) {
            try { return send(method, url, headers, body, pinned = false) } catch (_: javax.net.ssl.SSLException) { TlsPins.selfSigned += key }
        }
        return send(method, url, headers, body, pinned = true)
    }

    private fun send(method: String, url: String, headers: Map<String, String>, body: String?, pinned: Boolean): String {
        val u = URL(url)
        val c = u.openConnection() as HttpURLConnection
        if (pinned && c is javax.net.ssl.HttpsURLConnection) { c.sslSocketFactory = TlsPins.factory(TlsPins.key(u)); c.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true } }
        c.requestMethod = method; c.connectTimeout = 2500; c.readTimeout = 3000; c.instanceFollowRedirects = false
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toByteArray()) } }
        val code = c.responseCode
        if (code !in 200..299) throw HttpError(code)
        return c.inputStream.use { it.readBytes().decodeToString() }
    }
}
