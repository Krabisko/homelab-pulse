@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.animation.ExperimentalAnimationApi::class, androidx.compose.animation.ExperimentalSharedTransitionApi::class)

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.pulse.homelab.net.Metrics
import androidx.compose.animation.animateBounds
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import app.pulse.homelab.R
import app.pulse.homelab.data.MetricId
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

/** The metric tiles: order and visibility come from settings. Hold a tile to edit; in edit mode each tile moves or hides, and hidden ones can be added back. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun StatGrid(
    state: DashboardState, editing: Boolean, onEdit: () -> Unit,
    onMove: (MetricId, Int) -> Unit, onHide: (MetricId) -> Unit, onShow: (MetricId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reporting = state.servers.mapNotNull { s -> state.metrics[s.id]?.let { s to it } }
    val m = reporting.map { it.second }
    val latencies = state.servers.mapNotNull { state.results[it.id] }.filterIsInstance<app.pulse.homelab.net.Reach.Up>().map { it.latencyMs }
    val temp = m.mapNotNull { it.tempC }.maxOrNull()
    fun has(id: MetricId) = when (id) {
        MetricId.CPU, MetricId.MEMORY, MetricId.DOWNLOAD, MetricId.UPLOAD -> m.isNotEmpty()
        MetricId.HOTTEST -> temp != null
        MetricId.RESPONSE -> latencies.isNotEmpty()
    }
    val s = state.settings
    val tiles = visibleMetrics(s.metricOrder, s.metricHidden).filter(::has)
    val hidden = normalizedOrder(s.metricOrder).filter { it in s.metricHidden }
    if (tiles.isEmpty() && !(editing && hidden.isNotEmpty())) return
    val cs = MaterialTheme.colorScheme
    val palette = listOf(cs.primary, cs.tertiary, cs.secondary, cs.error)
    fun colour(i: Int) = palette[i % palette.size]
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.geometry.Rect>()
    androidx.compose.ui.layout.LookaheadScope {
    val scope = this
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.foundation.layout.FlowRow(
            maxItemsInEachRow = 2,
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tiles.forEach { id ->
                androidx.compose.runtime.key(id) {
                    val edit = if (editing) TileEdit(
                        earlier = if (tiles.indexOf(id) > 0) ({ onMove(id, -1) }) else null,
                        later = if (tiles.indexOf(id) < tiles.lastIndex) ({ onMove(id, +1) }) else null,
                        hide = { onHide(id) },
                    ) else null
                    // animateBounds glides a tile to its new place with the expressive spatial spring when the order changes.
                    MetricTile(
                        id.label, onHold = if (editing) null else onEdit, edit = edit,
                        modifier = Modifier.weight(1f).animateBounds(scope, boundsTransform = { _, _ -> spatial }),
                    ) {
                        when (id) {
                            MetricId.CPU -> {
                                val pct = m.map { it.cpuPct }
                                Donut(
                                    track = cpuSlots(pct.size),
                                    arcs = cpuArcs(pct).mapIndexed { i, a -> a to colour(i) },
                                    centre = "${pct.average().roundToInt()}%",
                                )
                                reporting.forEachIndexed { i, (srv, x) -> LegendRow(colour(i), srv.name, "${x.cpuPct.roundToInt()}%") }
                            }
                            MetricId.MEMORY -> {
                                val total = m.sumOf { it.memTotalKb }; val used = m.sumOf { it.memUsedKb }
                                Donut(
                                    track = listOf(Arc(0f, 1f)),
                                    arcs = memoryArcs(m.map { it.memUsedKb }, total).mapIndexed { i, a -> a to colour(i) },
                                    centre = "${if (total > 0) (used * 100 / total) else 0}%",
                                )
                                reporting.forEachIndexed { i, (srv, x) -> LegendRow(colour(i), srv.name, "${Metrics.gb(x.memUsedKb)}/${Metrics.gb(x.memTotalKb)} GB") }
                            }
                            MetricId.HOTTEST -> Text("$temp °C", style = MaterialTheme.typography.titleMedium)
                            MetricId.RESPONSE -> Text("${latencies.average().roundToInt()} ms avg", style = MaterialTheme.typography.titleMedium)
                            MetricId.DOWNLOAD -> Text(Metrics.rate(m.sumOf { it.rxBps }), style = MaterialTheme.typography.titleMedium)
                            MetricId.UPLOAD -> Text(Metrics.rate(m.sumOf { it.txBps }), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
            if (tiles.size % 2 == 1) Box(Modifier.weight(1f))
        }
        if (editing && hidden.isNotEmpty()) AddMetricMenu(hidden, onShow)
    }
    }
}

/** Edit mode only: lists the hidden metrics; picking one puts it back. */
@Composable
private fun AddMetricMenu(hidden: List<MetricId>, onShow: (MetricId) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        androidx.compose.material3.FilledTonalButton(onClick = { open = true }, shapes = androidx.compose.material3.ButtonDefaults.shapes()) {
            androidx.compose.material3.Icon(painterResource(R.drawable.ic_add), null, Modifier.size(18.dp))
            Text("Add metric", Modifier.padding(start = 8.dp))
        }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            hidden.forEach { id -> androidx.compose.material3.DropdownMenuItem(text = { Text(id.label) }, onClick = { open = false; onShow(id) }) }
        }
    }
}

private class TileEdit(val earlier: (() -> Unit)?, val later: (() -> Unit)?, val hide: () -> Unit)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun MetricTile(label: String, onHold: (() -> Unit)?, edit: TileEdit?, modifier: Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Card(
        shape = shape,
        modifier = modifier.clip(shape).combinedClickable(onClick = {}, onLongClick = onHold, onLongClickLabel = "Edit metrics"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
            if (edit != null) Row(verticalAlignment = Alignment.CenterVertically) {
                val haptics = app.pulse.homelab.ui.LocalHaptics.current
                listOf(edit.earlier to 0f, edit.later to 180f).forEach { (move, turn) ->
                    androidx.compose.material3.FilledTonalIconButton(onClick = { haptics.tick(); move?.invoke() }, enabled = move != null) {
                        androidx.compose.material3.Icon(painterResource(R.drawable.ic_arrow_back), "Move $label ${if (turn == 0f) "earlier" else "later"}", Modifier.rotate(turn))
                    }
                }
                androidx.compose.material3.TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = edit.hide) { Text("Hide") }
            }
        }
    }
}

/** A ring: [track] segments in a faint colour, [arcs] drawn over them, [centre] text inside. */
@Composable
private fun Donut(track: List<Arc>, arcs: List<Pair<Arc, Color>>, centre: String) {
    val trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.18f)
    Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 12.dp.toPx()
            val topLeft = Offset(stroke / 2, stroke / 2)
            val box = Size(size.width - stroke, size.height - stroke)
            fun draw(a: Arc, c: Color) {
                if (a.sweep > 0f) drawArc(c, -90f + a.start * 360f, a.sweep * 360f, false, topLeft, box, style = Stroke(stroke))
            }
            track.forEach { draw(it, trackColor) }
            arcs.forEach { draw(it.first, it.second) }
        }
        Text(centre, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun LegendRow(colour: Color, name: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).background(colour, CircleShape))
        Text("$name $value", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One line per machine that has a service connector (Pi-hole queries, Jellyfin streams…). */
@Composable
fun ServicesCard(state: DashboardState, onMessage: (String) -> Unit, modifier: Modifier = Modifier) {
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
            if (state.servers.any { it.connector == app.pulse.homelab.data.Connector.PIHOLE.name }) PiholePause(onMessage)
        }
    }
}

/** Pause ad blocking on all Pi-holes at once, or resume it. */
@Composable
private fun PiholePause(onMessage: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun go(sec: Int?) = scope.launch {
        val r = context.container.pausePihole(sec)
        onMessage(if (r == "ok") (if (sec == null) "Blocking resumed" else "Blocking paused") else r)
    }
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(30 to "30 s", 300 to "5 min", 600 to "10 min").forEach { (s, l) -> androidx.compose.material3.AssistChip(onClick = { go(s) }, label = { Text("Pause $l") }) }
        androidx.compose.material3.AssistChip(onClick = { go(null) }, label = { Text("Resume") })
    }
}
