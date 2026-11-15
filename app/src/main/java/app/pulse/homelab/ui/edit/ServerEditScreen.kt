@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.pulse.homelab.ui.edit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ButtonGroupDefaults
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.pulse.homelab.R
import app.pulse.homelab.data.Server
import app.pulse.homelab.data.ServerDao
import app.pulse.homelab.data.ServerType
import app.pulse.homelab.ui.icon
import kotlinx.coroutines.launch

@Composable
fun ServerEditScreen(serverId: Long?, dao: ServerDao, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf(serverId == null) }
    var existing by remember { mutableStateOf<Server?>(null) }
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(ServerType.PROXMOX) }
    var port by remember { mutableStateOf(ServerType.PROXMOX.defaultPort.toString()) }
    var webUrl by remember { mutableStateOf("") }
    // Keep suggesting a web URL until the user types their own.
    var webUrlTouched by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(serverId) {
        if (serverId != null) {
            dao.get(serverId)?.let { s ->
                existing = s; name = s.name; host = s.host; type = s.type
                port = s.checkPort.toString(); webUrl = s.webUrl; webUrlTouched = true
            }
            loaded = true
        }
    }
    if (!webUrlTouched) {
        webUrl = type.defaultWebUrl(host.trim(), port.toIntOrNull() ?: type.defaultPort).orEmpty()
    }

    val portNum = port.toIntOrNull()
    val valid = name.isNotBlank() && host.isNotBlank() && portNum != null && portNum in 1..65535

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (serverId == null) "Add server" else "Edit server") },
                navigationIcon = {
                    IconButton(onClick = onDone) { Icon(painterResource(R.drawable.ic_arrow_back), "Back") }
                },
                actions = {
                    if (existing != null) {
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(painterResource(R.drawable.ic_delete), "Delete")
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (!loaded) return@Scaffold
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Type", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupGap), modifier = Modifier.fillMaxWidth()) {
                val types = ServerType.entries
                types.forEachIndexed { i, t ->
                    ToggleButton(
                        checked = type == t,
                        onCheckedChange = {
                            val wasDefault = port.toIntOrNull() == type.defaultPort
                            type = t
                            if (wasDefault || port.isBlank()) port = t.defaultPort.toString()
                            if (name.isBlank() || ServerType.entries.any { it.label == name }) name = t.label
                        },
                        shapes = when (i) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            types.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = ButtonDefaults.ExtraSmallContentPadding,
                    ) {
                        Icon(painterResource(t.icon), contentDescription = t.label)
                    }
                }
            }
            Text(type.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            OutlinedTextField(
                value = name, onValueChange = { name = it }, label = { Text("Name") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = host, onValueChange = { host = it.trim() }, label = { Text("IP address or hostname") },
                placeholder = { Text("192.168.1.10") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                value = port, onValueChange = { v -> port = v.filter(Char::isDigit).take(5) },
                label = { Text("Fallback TCP port") },
                supportingText = { Text("Checked when ping gets no answer") },
                isError = port.isNotEmpty() && (portNum == null || portNum !in 1..65535),
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            OutlinedTextField(
                value = webUrl, onValueChange = { webUrl = it.trim(); webUrlTouched = true },
                label = { Text("Web UI (opens on tap)") },
                supportingText = { Text("Leave empty for none") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    scope.launch {
                        dao.upsert(
                            (existing ?: Server(name = "", host = "", type = type, checkPort = 0)).copy(
                                name = name.trim(), host = host.trim(), type = type,
                                checkPort = portNum!!, webUrl = webUrl.trim(),
                            ),
                        )
                        onDone()
                    }
                },
                enabled = valid,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Save") }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${existing?.name}?") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { existing?.let { dao.delete(it) }; onDone() }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

private val ButtonGroupGap = 2.dp
