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
 * over the URL you typed; https uses the normal certificate check, so on a LAN use http:// or a real certificate.
 */
object Services {
    private val json = Json { ignoreUnknownKeys = true }

    /** Short text for the dashboard, or a short error such as "wrong token". Never throws. */
    suspend fun summary(s: Server, token: String?): String? {
        val c = Connector.fromName(s.connector) ?: return null
        val base = s.connectorUrl.trim().trimEnd('/').ifBlank { "http://${s.host}:${c.defaultPort}" }
        return withContext(Dispatchers.IO) {
            runCatching { fetch(c, base, token.orEmpty(), s.host) }.getOrElse { e ->
                when {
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
    }

    /** NUT address: "host", "host:port" or a URL; a blank field falls back to the machine's own host. */
    fun nutTarget(base: String, ownHost: String, defaultPort: Int): Pair<String, Int> {
        val t = base.removePrefix("http://").removePrefix("https://").trimEnd('/')
        val h = t.substringBeforeLast(':').takeIf { it.isNotBlank() } ?: ownHost
        return h to (t.substringAfterLast(':', "").toIntOrNull() ?: defaultPort)
    }

    private fun pihole(base: String, token: String): String {
        // v6: log in for a session, read the summary, log out (sessions are limited). v5: token in the query.
        val login = runCatching { post("$base/api/auth", """{"password":${JsonPrimitive(token)}}""") }
        val body = login.getOrNull()
        if (body == null) {
            if ((login.exceptionOrNull() as? HttpError)?.code == 404) {
                val o = json.parseToJsonElement(get("$base/admin/api.php?summaryRaw&auth=$token", emptyMap())).jsonObject
                return piholeLine(o["dns_queries_today"]?.jsonPrimitive?.intOrNull, o["ads_percentage_today"]?.jsonPrimitive?.doubleOrNull)
            }
            throw login.exceptionOrNull()!!
        }
        val sid = json.parseToJsonElement(body).jsonObject["session"]?.jsonObject?.get("sid")?.jsonPrimitive?.contentOrNull ?: throw HttpError(401)
        try {
            val q = json.parseToJsonElement(get("$base/api/stats/summary", mapOf("sid" to sid))).jsonObject["queries"]?.jsonObject
            return piholeLine(q?.get("total")?.jsonPrimitive?.intOrNull, q?.get("percent_blocked")?.jsonPrimitive?.doubleOrNull)
        } finally {
            runCatching { request("DELETE", "$base/api/auth", mapOf("sid" to sid), null) }
        }
    }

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
    private fun post(url: String, body: String) = request("POST", url, mapOf("Content-Type" to "application/json"), body)

    private fun request(method: String, url: String, headers: Map<String, String>, body: String?): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 2500; c.readTimeout = 3000; c.instanceFollowRedirects = false
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toByteArray()) } }
        val code = c.responseCode
        if (code !in 200..299) throw HttpError(code)
        return c.inputStream.use { it.readBytes().decodeToString() }
    }
}
