@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.pulse.homelab.ui.insights

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.pulse.homelab.AppContainer
import app.pulse.homelab.data.Check
import app.pulse.homelab.data.History
import app.pulse.homelab.data.Server
import app.pulse.homelab.net.Reach
import app.pulse.homelab.ui.dashboard.DashboardState
import app.pulse.homelab.ui.icon
import app.pulse.homelab.ui.theme.statusColors
import java.text.DateFormat
import java.util.Date

private const val DAY = 24L * 3600 * 1000

/** A past or ongoing outage of one machine. */
private data class Outage(val server: Server, val start: Long, val end: Long?)

/** The last 30 days of samples, grouped by machine. Reloaded about once a minute while the tab is open. */
@Composable
private fun rememberChecks(c: AppContainer, state: DashboardState): Map<Long, List<Check>> {
    var rows by remember { mutableStateOf(emptyMap<Long, List<Check>>()) }
    LaunchedEffect(state.checkedAtMillis / 60_000, state.servers.size) {
        rows = c.db.checks().all(System.currentTimeMillis() - History.KEEP_MS).groupBy { it.serverId }
    }
    return rows
}

private fun outages(state: DashboardState, checks: Map<Long, List<Check>>): List<Outage> =
    state.servers.flatMap { s -> History.incidents(checks[s.id].orEmpty()).map { Outage(s, it.start, it.end) } }

/** `5 min`, `2 h 10 min`, `3 d 4 h`. */
private fun span(ms: Long): String {
    val m = (ms / 60_000).coerceAtLeast(0)
    return when {
        m < 1 -> "under a minute"
        m < 60 -> "$m min"
        m < 24 * 60 -> "${m / 60} h ${m % 60} min"
        else -> "${m / (24 * 60)} d ${m / 60 % 24} h"
    }
}

private fun stamp(ms: Long) = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

@Composable
private fun Page(title: String, subtitle: String, content: @Composable (PaddingValues) -> Unit) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { LargeFlexibleTopAppBar(title = { Text(title) }, subtitle = { Text(subtitle) }, scrollBehavior = scroll) },
        content = content,
    )
}

@Composable
private fun Empty(title: String, text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun AlertsScreen(c: AppContainer, state: DashboardState, onEditServer: (Long) -> Unit) {
    val checks = rememberChecks(c, state)
    var resolvedTab by rememberSaveable { mutableStateOf(false) }
    val all = outages(state, checks)
    // Live result wins: a machine that is down right now is active even before its first sample is stored.
    val active = state.servers.filter { state.results[it.id] is Reach.Down }
        .map { s -> s to (all.firstOrNull { it.server.id == s.id && it.end == null }?.start ?: state.checkedAtMillis) }
    val resolved = all.filter { it.end != null }.sortedByDescending { it.end }
    val colors = MaterialTheme.statusColors
    Page("Alerts", "${active.size} active") { padding ->
        Column(Modifier.padding(padding)) {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!resolvedTab, { resolvedTab = false }, { Text("Active ${active.size}") })
                FilterChip(resolvedTab, { resolvedTab = true }, { Text("Resolved ${resolved.size}") })
            }
            SilenceRow()
            if (!resolvedTab && active.isEmpty()) Empty("No active alerts", "All your machines are answering.")
            else if (resolvedTab && resolved.isEmpty()) Empty("Nothing resolved yet", "Outages from the last 30 days show here.")
            else LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!resolvedTab) items(active, key = { it.first.id }) { (s, since) ->
                    AlertCard(s, "Down for ${span(System.currentTimeMillis() - since)}", "since ${stamp(since)}", colors.downContainer, colors.onDownContainer) { onEditServer(s.id) }
                } else items(resolved, key = { "${it.server.id}-${it.start}" }) { o ->
                    AlertCard(o.server, "Was down ${span(o.end!! - o.start)}", stamp(o.start), MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurface) { onEditServer(o.server.id) }
                }
            }
        }
    }
}

/** Maintenance window: no alerts for a while. A machine still down when it ends alerts on the next check. */
@Composable
private fun SilenceRow() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var until by remember { mutableStateOf(app.pulse.homelab.CheckWorker.silenceUntil(ctx)) }
    val on = until > System.currentTimeMillis()
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (on) "Silenced until ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(until))}" else "Silence alerts", style = MaterialTheme.typography.labelLarge)
        listOf(1, 4, 24).forEach { h ->
            FilterChip(false, { app.pulse.homelab.CheckWorker.silenceFor(ctx, h); until = app.pulse.homelab.CheckWorker.silenceUntil(ctx) }, { Text("${h}h") })
        }
        if (on) FilterChip(true, { app.pulse.homelab.CheckWorker.silenceFor(ctx, 0); until = 0 }, { Text("Off") })
    }
}

@Composable
private fun AlertCard(s: Server, title: String, detail: String, bg: androidx.compose.ui.graphics.Color, fg: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = bg, contentColor = fg),
        shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(painterResource(s.type.icon), null, Modifier.size(28.dp))
            Column {
                Text(s.name, style = MaterialTheme.typography.titleMedium)
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text(detail, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun AnalyticsScreen(c: AppContainer, state: DashboardState, onEditServer: (Long) -> Unit) {
    val checks = rememberChecks(c, state)
    var timeline by rememberSaveable { mutableStateOf(false) }
    val now = System.currentTimeMillis()
    Page("Analytics", "Uptime and incidents, last 30 days") { padding ->
        Column(Modifier.padding(padding)) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                listOf("Overview", "Timeline").forEachIndexed { i, label ->
                    SegmentedButton(
                        selected = timeline == (i == 1), onClick = { timeline = i == 1 },
                        shape = SegmentedButtonDefaults.itemShape(i, 2),
                    ) { Text(label) }
                }
            }
            if (state.servers.isEmpty() || checks.isEmpty()) Empty("No analytics yet", "Uptime builds up while your machines are checked.")
            else if (timeline) Timeline(outages(state, checks))
            else Overview(state, checks, now, onEditServer)
        }
    }
}

@Composable
private fun Overview(state: DashboardState, checks: Map<Long, List<Check>>, now: Long, onEditServer: (Long) -> Unit) {
    val colors = MaterialTheme.statusColors
    val week = state.servers.mapNotNull { History.uptimePct(checks[it.id].orEmpty(), now - 7 * DAY) }
    val outages = outages(state, checks)
    val longest = outages.maxOfOrNull { (it.end ?: now) - it.start }
    val maxMs = state.results.values.filterIsInstance<Reach.Up>().maxOfOrNull { it.latencyMs }?.coerceAtLeast(1) ?: 1L
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), shape = RoundedCornerShape(28.dp)) {
                Row(Modifier.padding(20.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Big(week.takeIf { it.isNotEmpty() }?.average()?.let { "%.2f%%".format(it) } ?: "–", "uptime, 7 days")
                    Big("${outages.size}", "outages")
                    Big(longest?.let(::span) ?: "none", "longest")
                }
            }
        }
        items(state.servers, key = { it.id }) { s ->
            val rows = checks[s.id].orEmpty()
            val d7 = History.uptimePct(rows, now - 7 * DAY)
            Card(shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth().clickable { onEditServer(s.id) }) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(painterResource(s.type.icon), null, Modifier.size(24.dp))
                        Text(s.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        (state.results[s.id] as? Reach.Up)?.let { Text("${it.latencyMs} ms", style = MaterialTheme.typography.labelLarge) }
                    }
                    LinearProgressIndicator(
                        progress = { ((d7 ?: 0.0) / 100).toFloat() }, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        color = if ((d7 ?: 100.0) >= 99) colors.up else colors.down,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        for ((label, days) in listOf("24 h" to 1, "7 d" to 7, "30 d" to 30)) {
                            Text("$label  ${History.uptimePct(rows, now - days * DAY)?.let { "%.1f%%".format(it) } ?: "–"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    (state.results[s.id] as? Reach.Up)?.let {
                        LinearProgressIndicator(progress = { it.latencyMs.toFloat() / maxMs }, modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.tertiary, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
                    }
                }
            }
        }
    }
}

@Composable
private fun Big(value: String, label: String) = Column {
    Text(value, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
}

@Composable
private fun Timeline(outages: List<Outage>) {
    val colors = MaterialTheme.statusColors
    // Each outage gives a "went down" and, once over, a "back up" event.
    val events = outages.flatMap { o ->
        listOfNotNull(Triple(o.start, o.server, false), o.end?.let { Triple(it, o.server, true) })
    }.sortedByDescending { it.first }
    if (events.isEmpty()) return Empty("No incidents", "Nothing went down in the last 30 days.")
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(events, key = { "${it.second.id}-${it.first}-${it.third}" }) { (at, s, up) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(12.dp).background(if (up) colors.up else colors.down, CircleShape))
                Column {
                    Text("${s.name} ${if (up) "back up" else "went down"}", style = MaterialTheme.typography.bodyLarge)
                    Text(stamp(at), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
