@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.pulse.homelab.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.pulse.homelab.AppContainer
import app.pulse.homelab.R
import app.pulse.homelab.data.Check
import app.pulse.homelab.data.History
import java.text.DateFormat
import java.util.Date

private const val DAY = 24L * 3600 * 1000

@Composable
fun HistoryScreen(serverId: Long, c: AppContainer, onBack: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var rows by remember { mutableStateOf<List<Check>?>(null) }
    LaunchedEffect(Unit) {
        name = c.db.servers().get(serverId)?.name.orEmpty()
        rows = c.db.checks().since(serverId, System.currentTimeMillis() - History.KEEP_MS)
    }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(name.ifBlank { "History" }) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), "Back") } },
        )
    }) { padding ->
        val r = rows ?: return@Scaffold
        val now = System.currentTimeMillis()
        val incidents = History.incidents(r).asReversed()
        LazyColumn(Modifier.padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    for ((label, days) in listOf("24 hours" to 1, "7 days" to 7, "30 days" to 30)) {
                        Column {
                            Text(History.uptimePct(r, now - days * DAY)?.let { "%.2f%%".format(it) } ?: "no data", style = MaterialTheme.typography.titleLarge)
                            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Text(
                    "Samples are saved while the app or its background check runs, and only when your phone can reach your network.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text("Incidents", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 16.dp))
                if (incidents.isEmpty()) Text("None in the last 30 days.")
            }
            items(incidents) { i ->
                val fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                Column {
                    Text(fmt.format(Date(i.start)))
                    Text(
                        if (i.end == null) "still down" else "down for ${duration(i.end - i.start)}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** "5 min", "2 h 10 min"; at least 1 min, since down time is only known to the sampling gap. */
internal fun duration(ms: Long): String {
    val m = (ms / 60_000).coerceAtLeast(1)
    return if (m < 60) "$m min" else "${m / 60} h ${m % 60} min"
}
