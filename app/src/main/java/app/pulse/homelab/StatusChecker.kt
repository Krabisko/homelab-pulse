package app.pulse.homelab

import android.content.Context
import androidx.glance.appwidget.updateAll
import app.pulse.homelab.data.AppSettings
import app.pulse.homelab.data.Server
import app.pulse.homelab.data.ServerDao
import app.pulse.homelab.data.SettingsRepository
import app.pulse.homelab.data.StatusSnapshot
import app.pulse.homelab.net.Reach
import app.pulse.homelab.net.Reachability
import app.pulse.homelab.widget.StatusWidget
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

data class CheckResults(
    val servers: Map<Long, Reach>,
    val pc: Reach?,
    val checkedAtMillis: Long,
)

/** Runs one round of checks (all servers plus the PC in parallel) and refreshes the widget. */
class StatusChecker(
    private val context: Context,
    private val dao: ServerDao,
    private val settings: SettingsRepository,
) {
    suspend fun checkAll(): CheckResults = coroutineScope {
        val servers = dao.getAll()
        val s = settings.current()
        val serverJobs = servers.map { srv -> async { srv to Reachability.check(srv.host, srv.checkPort) } }
        val pcJob = s.pcHost.takeIf { it.isNotBlank() }?.let { async { Reachability.check(it, s.pcSshPort) } }
        val results = serverJobs.awaitAll()
        val pc = pcJob?.await()
        val now = System.currentTimeMillis()
        settings.saveStatus(snapshot(results, s, pc, now))
        runCatching { StatusWidget().updateAll(context) }
        CheckResults(results.associate { it.first.id to it.second }, pc, now)
    }

    private fun snapshot(results: List<Pair<Server, Reach>>, s: AppSettings, pc: Reach?, now: Long) =
        StatusSnapshot(
            checkedAtMillis = now,
            entries = buildList {
                if (pc != null) add(StatusSnapshot.Entry(s.pcName, pc is Reach.Up, (pc as? Reach.Up)?.latencyMs, isPc = true))
                results.forEach { (srv, r) ->
                    add(StatusSnapshot.Entry(srv.name, r is Reach.Up, (r as? Reach.Up)?.latencyMs))
                }
            },
        )
}
