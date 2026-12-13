@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package app.pulse.homelab.ui.actions

import app.pulse.homelab.ui.SubPage
import app.pulse.homelab.ui.itemMotion
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.pulse.homelab.AppContainer
import app.pulse.homelab.R
import app.pulse.homelab.data.Connector
import app.pulse.homelab.data.Server
import app.pulse.homelab.net.Services
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** VMs and containers of a Proxmox cluster, with power buttons. Every power action asks first and names the guest. */
@Composable
fun GuestsScreen(serverId: Long, c: AppContainer, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf<Server?>(null) }
    var token by remember { mutableStateOf("") }
    var list by remember { mutableStateOf<Result<List<Services.Guest>>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf<Pair<Services.Guest, String>?>(null) }
    var note by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(reload) {
        val s = c.db.servers().get(serverId) ?: return@LaunchedEffect
        server = c.status.route(s) // the away address when the home one does not answer
        token = runCatching { c.secrets.get("svc_${s.id}")?.decodeToString() }.getOrNull().orEmpty()
        list = withContext(Dispatchers.IO) { runCatching { Services.proxmoxGuests(Services.baseUrl(server!!, Connector.PROXMOX), token) } }
    }

    SubPage(title = server?.name?.let { "$it guests" } ?: "Guests", onBack = onBack) { padding ->
        val l = list
        LazyColumn(Modifier.padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                when {
                    l == null -> LoadingIndicator()
                    l.isFailure -> Text("Could not read the guests: ${l.exceptionOrNull()?.message}. Check the token and its role.", color = MaterialTheme.colorScheme.error)
                    else -> note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            items(l?.getOrNull().orEmpty(), key = { it.vmid }) { g ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), modifier = itemMotion().fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("${g.name} (${g.vmid})", style = MaterialTheme.typography.titleMedium)
                        Text("${if (g.kind == "lxc") "Container" else "VM"} on ${g.node} · ${if (g.running) "running" else "stopped"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (g.running) { listOf("shutdown", "reboot", "stop").forEach { op -> TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { confirm = g to op }) { Text(op.replaceFirstChar { it.uppercase() }) } } }
                            else TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { confirm = g to "start" }) { Text("Start") }
                        }
                    }
                }
            }
        }
    }

    confirm?.let { (g, op) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("${op.replaceFirstChar { it.uppercase() }} ${g.name}?") },
            text = { Text("${if (g.kind == "lxc") "Container" else "VM"} ${g.vmid} \"${g.name}\" on ${g.node}." + if (op == "stop") " Stop cuts the power without shutting the guest down first." else "") },
            confirmButton = {
                TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = {
                    confirm = null
                    val s = server ?: return@TextButton
                    scope.launch {
                        note = withContext(Dispatchers.IO) {
                            runCatching { Services.proxmoxPower(Services.baseUrl(s, Connector.PROXMOX), token, g, op); "Sent $op to ${g.name}." }
                                .getOrElse { "Failed: ${it.message}. The token needs the PVEVMUser role." }
                        }
                        kotlinx.coroutines.delay(2000); reload++
                    }
                }) { Text(op.replaceFirstChar { it.uppercase() }) }
            },
            dismissButton = { TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}
