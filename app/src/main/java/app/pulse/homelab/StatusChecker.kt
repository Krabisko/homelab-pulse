package app.pulse.homelab

import android.content.Context
import androidx.glance.appwidget.updateAll
import app.pulse.homelab.data.Check
import app.pulse.homelab.data.History
import app.pulse.homelab.data.Server
import app.pulse.homelab.net.NetworkInfo
import app.pulse.homelab.net.Services
import app.pulse.homelab.data.ServerDao
import app.pulse.homelab.data.SettingsRepository
import app.pulse.homelab.data.StatusSnapshot
import app.pulse.homelab.net.HostKeyPins
import app.pulse.homelab.net.Metrics
import app.pulse.homelab.net.Reach
import app.pulse.homelab.net.Reachability
import app.pulse.homelab.net.Ssh
import app.pulse.homelab.net.SshOutcome
import app.pulse.homelab.widget.StatusWidget
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

data class CheckResults(
    val servers: Map<Long, Reach>,
    val metrics: Map<Long, Metrics>,
    val checkedAtMillis: Long,
    /** One status line per machine that has a service connector, e.g. "Pi-hole: 12345 queries · 8% blocked". */
    val services: Map<Long, String> = emptyMap(),
)

/** Runs one round of checks (all servers in parallel) and refreshes the widget. */
class StatusChecker(
    private val context: Context,
    private val dao: ServerDao,
    private val settings: SettingsRepository,
    private val keys: KeyManager,
    private val pins: HostKeyPins,
) {
    suspend fun checkAll(): CheckResults = coroutineScope {
        val servers = dao.getAll()
        val results = servers.map { srv -> async { srv to Reachability.check(srv.host, srv.checkPort) } }.awaitAll()
        val metrics = results.filter { (srv, r) -> r is Reach.Up && srv.sshUser.isNotBlank() }
            .map { (srv, _) -> async { stats(srv)?.let { srv.id to it } } }.awaitAll().filterNotNull().toMap()
        // shortcut: fills blank specs only; clear the field in the editor to fetch again.
        servers.filter { it.specs.isBlank() }.forEach { srv ->
            metrics[srv.id]?.specs?.let { dao.upsert(srv.copy(specs = "$it · ${Metrics.gb(metrics[srv.id]!!.memTotalKb)} GB RAM")) }
        }
        val now = System.currentTimeMillis()
        val services = results.filter { (srv, r) -> r is Reach.Up && srv.connector.isNotBlank() }
            .map { (srv, _) -> async { service(srv, now)?.let { srv.id to it } } }.awaitAll().filterNotNull().toMap()
        record(results, now)
        settings.saveStatus(snapshot(results, now))
        runCatching { StatusWidget().updateAll(context) }
        CheckResults(results.associate { it.first.id to it.second }, metrics, now, services)
    }

    private val serviceCache = java.util.concurrent.ConcurrentHashMap<Long, Pair<Long, String>>()

    /** Services are read at most once a minute: the dashboard polls faster than that. */
    private suspend fun service(srv: Server, now: Long): String? {
        serviceCache[srv.id]?.takeIf { now - it.first < 60_000 }?.let { return it.second }
        val token = runCatching { context.container.secrets.get("svc_${srv.id}")?.decodeToString() }.getOrNull()
        return Services.summary(srv, token)?.also { serviceCache[srv.id] = now to it }
    }

    /** Samples go to the history only when the phone has a path and something answered, so "VPN off" never counts as downtime. */
    private suspend fun record(results: List<Pair<Server, Reach>>, now: Long) {
        if (!NetworkInfo.hasPath(context) || results.none { it.second is Reach.Up }) return
        val checks = context.container.db.checks()
        for ((srv, r) in results) {
            val up = r is Reach.Up
            val last = checks.last(srv.id)
            if (last == null || last.up != up || now - last.at >= History.MIN_GAP_MS) checks.insert(Check(serverId = srv.id, at = now, up = up))
        }
        checks.prune(now - History.KEEP_MS)
    }

    /** Any failure (no stats key on that machine yet, host key changed) just hides the metrics line. */
    private suspend fun stats(srv: Server): Metrics? = runCatching {
        val o = Ssh.runForced(srv.host, srv.sshPort, srv.sshUser, keys.privateKey(KeyRole.STATS), pins, command = "stats", timeoutMs = 3000) // pulse-stats takes ~1 s
        (o as? SshOutcome.Ok)?.stdout?.let(Metrics::parse)
    }.getOrNull()

    private fun snapshot(results: List<Pair<Server, Reach>>, now: Long) = StatusSnapshot(
        checkedAtMillis = now,
        entries = results.map { (srv, r) ->
            StatusSnapshot.Entry(srv.name, r is Reach.Up, (r as? Reach.Up)?.latencyMs, srv.id, srv.canWake, srv.canSuspend)
        },
    )
}
