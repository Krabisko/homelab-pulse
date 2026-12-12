@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.pulse.homelab.ui.dashboard

import app.pulse.homelab.container
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.pulse.homelab.net.Metrics
import app.pulse.homelab.ui.theme.statusColors
import kotlin.math.roundToInt

/** Health ring plus "all online" or "N down"; tapping it opens the Alerts tab when something is down. */
@Composable
fun SummaryHero(state: DashboardState, subtitle: String, onOpenAlerts: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.statusColors
    val total = state.servers.size
    val down = total - state.upCount
    val checked = state.checkedAtMillis != 0L
    val bad = checked && down > 0
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (bad) colors.downContainer else colors.upContainer,
            contentColor = if (bad) colors.onDownContainer else colors.onUpContainer,
        ),
        shape = RoundedCornerShape(28.dp),
        modifier = modifier.fillMaxWidth().clickable(enabled = bad, onClick = onOpenAlerts),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    progress = { if (total == 0) 0f else state.upCount.toFloat() / total },
                    modifier = Modifier.size(72.dp), strokeWidth = 8.dp,
                    color = if (bad) colors.down else colors.up, trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.4f),
                )
                Text("${state.upCount}/$total", style = MaterialTheme.typography.titleMedium)
            }
            Column {
                Text(
                    when { !checked -> "Checking…"; down == 0 -> "All systems online"; down == 1 -> "1 machine down"; else -> "$down machines down" },
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(subtitle, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Totals over the machines that report stats; empty when none do. */
@Composable
fun StatGrid(state: DashboardState, modifier: Modifier = Modifier) {
    val m = state.metrics.values.toList()
    val latencies = state.results.values.filterIsInstance<app.pulse.homelab.net.Reach.Up>().map { it.latencyMs }
    val stats = buildList {
        if (m.isNotEmpty()) {
            add("CPU" to "${m.map { it.cpuPct }.average().roundToInt()}% avg")
            val used = m.sumOf { it.memUsedKb }; val tot = m.sumOf { it.memTotalKb }
            add("Memory" to "${Metrics.gb(used)} / ${Metrics.gb(tot)} GB")
            m.mapNotNull { it.tempC }.maxOrNull()?.let { add("Hottest" to "$it °C") }
        }
        // Response sits before the network pair, so Download and Upload share the last row.
        if (latencies.isNotEmpty()) add("Response" to "${latencies.average().roundToInt()} ms avg")
        if (m.isNotEmpty()) {
            add("Download" to Metrics.rate(m.sumOf { it.rxBps }))
            add("Upload" to Metrics.rate(m.sumOf { it.txBps }))
        }
    }
    if (stats.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        stats.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { (label, value) -> StatTile(label, value, Modifier.weight(1f)) }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier) {
    Card(shape = RoundedCornerShape(20.dp), modifier = modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** One line per machine that has a service connector (Pi-hole queries, Jellyfin streams…). */
@Composable
fun ServicesCard(state: DashboardState, modifier: Modifier = Modifier) {
    val lines = state.servers.mapNotNull { s -> state.services[s.id]?.let { s.name to it } }
    if (lines.isEmpty()) return
    Card(shape = RoundedCornerShape(24.dp), modifier = modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Services", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            lines.forEach { (name, text) ->
                Column {
                    Text(name, style = MaterialTheme.typography.bodyLarge)
                    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (state.servers.any { it.connector == app.pulse.homelab.data.Connector.PIHOLE.name }) PiholePause()
        }
    }
}

/** Pause ad blocking on all Pi-holes at once, or resume it. */
@Composable
private fun PiholePause() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun go(sec: Int?) = scope.launch {
        val r = context.container.pausePihole(sec)
        android.widget.Toast.makeText(context, if (r == "ok") (if (sec == null) "Blocking resumed" else "Blocking paused") else r, android.widget.Toast.LENGTH_LONG).show()
    }
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(30 to "30 s", 300 to "5 min", 600 to "10 min").forEach { (s, l) -> androidx.compose.material3.AssistChip(onClick = { go(s) }, label = { Text("Pause $l") }) }
        androidx.compose.material3.AssistChip(onClick = { go(null) }, label = { Text("Resume") })
    }
}
