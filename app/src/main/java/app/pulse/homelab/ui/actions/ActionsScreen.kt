@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package app.pulse.homelab.ui.actions

import app.pulse.homelab.ui.SubPage
import app.pulse.homelab.ui.itemMotion
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LoadingIndicator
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
    val s by c.settings.settings.collectAsStateWithLifecycle(null)
    app.pulse.homelab.ui.ProvideHaptics(app.pulse.homelab.ui.rememberHaptics(s?.haptics ?: true)) { ActionsBody(serverId, c, onBack) }
}

@Composable
private fun ActionsBody(serverId: Long, c: AppContainer, onBack: () -> Unit) {
    val haptics = app.pulse.homelab.ui.LocalHaptics.current
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf<Server?>(null) }
    var list by remember { mutableStateOf<Result<List<Action>>?>(null) }
    var confirm by remember { mutableStateOf<Action?>(null) }
    val settings by c.settings.settings.collectAsStateWithLifecycle(null)
    val ask = settings?.confirmActions ?: true
    var running by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<Pair<String, Result<ActionResult>>?>(null) }

    LaunchedEffect(Unit) {
        val s = c.db.servers().get(serverId) ?: return@LaunchedEffect
        server = c.status.route(s) // the away address when the home one does not answer
        list = c.actions.list(server!!)
    }

    // A finished action buzzes: confirm when it exited 0, reject otherwise.
    LaunchedEffect(result) { result?.let { (_, r) -> if (r.getOrNull()?.exit == 0) haptics.confirm() else haptics.reject() } }

    fun run(a: Action) {
        val s = server ?: return
        running = a.name
        scope.launch { result = a.name to c.actions.run(s, a.name); running = null }
    }

    SubPage(title = server?.name?.let { "$it actions" } ?: "Actions", onBack = onBack) { padding ->
        val l = list
        LazyColumn(Modifier.padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                when {
                    l == null -> LoadingIndicator()
                    l.isFailure -> Text(
                        "Could not read the actions: ${l.exceptionOrNull()?.message}. Run the Actions setup script from Setup and help on this machine.",
                        color = MaterialTheme.colorScheme.error,
                    )
                    l.getOrThrow().isEmpty() -> Text("No actions yet. Add executable files to /etc/homelab-pulse/actions on the machine.")
                    else -> Text(if (ask) "Tap an action to run it on the machine. It asks first." else "Tap an action to run it now. Hold one to see what it does.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(l?.getOrNull().orEmpty(), key = { it.name }) { a ->
                val shape = RoundedCornerShape(24.dp)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    shape = shape,
                    // Hold always shows what the action does; tap runs it at once when asking is switched off.
                    modifier = itemMotion().fillMaxWidth().clip(shape).combinedClickable(
                        onClick = { if (running == null) { if (ask) confirm = a else run(a) } },
                        onLongClick = { if (running == null) confirm = a }, onLongClickLabel = "Show what it does",
                    ),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(a.name, style = MaterialTheme.typography.titleMedium)
                        if (a.description.isNotBlank()) Text(a.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (running == a.name) LoadingIndicator(Modifier.padding(top = 8.dp))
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
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { scope.launch { c.settings.save(c.settings.current().copy(confirmActions = !ask)) } },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(checked = !ask, onCheckedChange = null)
                        Column {
                            Text("Run without asking", style = MaterialTheme.typography.bodyMedium)
                            Text("A tap runs it as root at once. Hold an action to see this again.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    val sc = script
                    when {
                        sc == null -> TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = {
                            val s = server ?: return@TextButton
                            scope.launch { script = c.actions.show(s, a.name) }
                        }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("Show what the script does") }
                        sc.isSuccess -> Text(sc.getOrThrow().ifBlank { "(empty file)" }, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                        else -> Text("Could not read the script: ${sc.exceptionOrNull()?.message}. Run the Actions setup script again to update the machine.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { confirm = null; run(a) }) { Text("Run") }
            },
            dismissButton = { TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { confirm = null }) { Text("Cancel") } },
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
            confirmButton = { TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { result = null }) { Text("Close") } },
        )
    }
}

/** What the machine's forced command executes for this action. */
private fun runLine(name: String) = "sudo /usr/local/sbin/pulse-run run $name"
