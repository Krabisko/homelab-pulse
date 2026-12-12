@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.pulse.homelab.ui.actions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.pulse.homelab.AppContainer
import app.pulse.homelab.R
import app.pulse.homelab.data.Server
import app.pulse.homelab.net.Action
import app.pulse.homelab.net.ActionResult
import kotlinx.coroutines.launch

@Composable
fun ActionsScreen(serverId: Long, c: AppContainer, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf<Server?>(null) }
    var list by remember { mutableStateOf<Result<List<Action>>?>(null) }
    var confirm by remember { mutableStateOf<Action?>(null) }
    var running by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<Pair<String, Result<ActionResult>>?>(null) }

    LaunchedEffect(Unit) {
        val s = c.db.servers().get(serverId) ?: return@LaunchedEffect
        server = c.status.route(s) // the away address when the home one does not answer
        list = c.actions.list(server!!)
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(server?.name?.let { "$it actions" } ?: "Actions") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), "Back") } },
        )
    }) { padding ->
        val l = list
        LazyColumn(Modifier.padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                when {
                    l == null -> CircularProgressIndicator()
                    l.isFailure -> Text(
                        "Could not read the actions: ${l.exceptionOrNull()?.message}. Run the Actions setup script from Setup and help on this machine.",
                        color = MaterialTheme.colorScheme.error,
                    )
                    l.getOrThrow().isEmpty() -> Text("No actions yet. Add executable files to /etc/homelab-pulse/actions on the machine.")
                    else -> Text("Tap an action to run it on the machine. It asks first.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(l?.getOrNull().orEmpty()) { a ->
                Card(
                    onClick = { if (running == null) confirm = a },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(a.name, style = MaterialTheme.typography.titleMedium)
                        if (a.description.isNotBlank()) Text(a.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (running == a.name) CircularProgressIndicator(Modifier.padding(top = 8.dp))
                    }
                }
            }
        }
    }

    confirm?.let { a ->
        var script by remember(a) { mutableStateOf<Result<String>?>(null) }
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Run ${a.name}?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("It runs as root on ${server?.name ?: "the machine"}.")
                    if (a.description.isNotBlank()) Text(a.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Command: ${runLine(a.name)}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    val sc = script
                    when {
                        sc == null -> TextButton(onClick = {
                            val s = server ?: return@TextButton
                            scope.launch { script = c.actions.show(s, a.name) }
                        }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("Show what the script does") }
                        sc.isSuccess -> Text(sc.getOrThrow().ifBlank { "(empty file)" }, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                        else -> Text("Could not read the script: ${sc.exceptionOrNull()?.message}. Run the Actions setup script again to update the machine.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    val s = server ?: return@TextButton
                    running = a.name
                    scope.launch { result = a.name to c.actions.run(s, a.name); running = null }
                }) { Text("Run") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }

    result?.let { (name, r) ->
        AlertDialog(
            onDismissRequest = { result = null },
            title = { Text(name) },
            text = {
                val res = r.getOrNull()
                val text = res?.let { it.output.ifBlank { "(no output)" } + "\n\n" + if (it.exit == 0) "Done." else "Exit status ${it.exit ?: "unknown"}." }
                    ?: "Failed: ${r.exceptionOrNull()?.message}"
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("$ ${runLine(name)}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { result = null }) { Text("Close") } },
        )
    }
}

/** What the machine's forced command executes for this action. */
private fun runLine(name: String) = "sudo /usr/local/sbin/pulse-run run $name"
