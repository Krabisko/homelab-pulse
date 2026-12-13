@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package app.pulse.homelab.ui.edit

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.pulse.homelab.AppContainer
import app.pulse.homelab.R
import app.pulse.homelab.data.Category
import app.pulse.homelab.data.Connector
import app.pulse.homelab.data.Server
import app.pulse.homelab.data.ServerType
import app.pulse.homelab.net.WakeOnLan
import app.pulse.homelab.net.WakeRoute
import app.pulse.homelab.resetHostKey
import app.pulse.homelab.ui.PulseTextField
import app.pulse.homelab.ui.Segmented
import app.pulse.homelab.ui.icon
import app.pulse.homelab.ui.theme.pageBackdrop
import kotlinx.coroutines.launch

/** Values found by the network scan, to start a new machine from. */
data class Prefill(val host: String, val name: String, val type: ServerType, val port: Int)

@Composable
fun ServerEditScreen(serverId: Long?, c: AppContainer, onDone: () -> Unit, prefill: Prefill? = null, onScan: () -> Unit = {}) {
    val dao = c.db.servers()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var loaded by remember { mutableStateOf(serverId == null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    var existing by remember { mutableStateOf<Server?>(null) }
    var others by remember { mutableStateOf(emptyList<Server>()) }
    var name by remember { mutableStateOf(prefill?.name.orEmpty()) }
    var host by remember { mutableStateOf(prefill?.host.orEmpty()) }
    var type by remember { mutableStateOf(prefill?.type ?: ServerType.DESKTOP) }
    var port by remember { mutableStateOf((prefill?.port?.takeIf { it > 0 } ?: ServerType.DESKTOP.defaultPort).toString()) }
    var webUrl by remember { mutableStateOf("") }
    var mac by remember { mutableStateOf("") }
    var sshUser by remember { mutableStateOf("pulsesleep") }
    var sshPort by remember { mutableStateOf("22") }
    var parentId by remember { mutableStateOf<Long?>(null) }
    var alert by remember { mutableStateOf(false) }
    val askNotify = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {}
    var altHost by remember { mutableStateOf("") }
    var specs by remember { mutableStateOf("") }
    var termUser by remember { mutableStateOf("") }
    var actions by remember { mutableStateOf(false) }
    var connector by remember { mutableStateOf<Connector?>(null) }
    var connectorUrl by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") } // blank on edit = keep the saved token
    var hasToken by remember { mutableStateOf(false) }
    // Keep suggesting a web URL until the user types their own.
    var webUrlTouched by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }

    var activeLab by remember { mutableStateOf(1L) }
    LaunchedEffect(serverId) {
        activeLab = c.settings.current().activeLabId
        others = c.labServers().filter { it.id != serverId }
        if (serverId != null) {
            dao.get(serverId)?.let { s ->
                existing = s; name = s.name; host = s.host; type = s.type
                port = s.checkPort.toString(); webUrl = s.webUrl; webUrlTouched = true
                mac = s.mac; sshUser = s.sshUser; sshPort = s.sshPort.toString(); parentId = s.parentId
                alert = s.alert; specs = s.specs; altHost = s.altHost
                termUser = s.termUser; actions = s.actions
                connector = Connector.fromName(s.connector); connectorUrl = s.connectorUrl
                hasToken = runCatching { c.secrets.get("svc_${s.id}") != null }.getOrDefault(false)
            }
            loaded = true
        }
    }
    if (!webUrlTouched) {
        webUrl = type.defaultWebUrl(host.trim(), port.toIntOrNull() ?: type.defaultPort).orEmpty()
    }

    val portNum = port.toIntOrNull()
    val sshPortNum = sshPort.toIntOrNull()
    val macBytes = WakeOnLan.parseMac(mac)
    val macValid = mac.isBlank() || macBytes != null
    val tokenProblem = connector?.tokenProblem(token)
    val valid = name.isNotBlank() && host.isNotBlank() && portNum.isPort() && sshPortNum.isPort() && macValid && tokenProblem == null

    // A new machine goes to the end of the order, not the front.
    fun draft() = (existing ?: Server(name = "", host = "", type = type, checkPort = 0,
        sortOrder = (others.maxOfOrNull { it.sortOrder } ?: -1) + 1, homelabId = activeLab)).copy(
        name = name.trim(), host = host.trim(), type = type, checkPort = portNum ?: type.defaultPort,
        webUrl = webUrl.trim(), mac = macBytes?.let(WakeOnLan::formatMac).orEmpty(),
        sshUser = sshUser.trim(), sshPort = sshPortNum ?: 22,
        parentId = parentId.takeIf { type.category != Category.COMPUTER },
        alert = alert, specs = specs.trim(), altHost = altHost.trim(),
        connector = connector?.name.orEmpty(), connectorUrl = connectorUrl.trim(), termUser = termUser.trim(), actions = actions,
    )

    val bar = androidx.compose.material3.TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        containerColor = MaterialTheme.pageBackdrop,
        topBar = {
            LargeFlexibleTopAppBar(
                scrollBehavior = bar,
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.pageBackdrop, scrolledContainerColor = MaterialTheme.pageBackdrop),
                title = { Text(if (serverId == null) "Add machine" else "Edit machine") },
                navigationIcon = {
                    IconButton(onClick = onDone) { Icon(painterResource(R.drawable.ic_arrow_back), "Back") }
                },
                actions = {
                    if (serverId == null) androidx.compose.material3.TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = onScan) { Text("Scan") }
                    if (existing != null) {
                        androidx.compose.material3.TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = {
                            context.startActivity(app.pulse.homelab.ui.HistoryActivity.intent(context, existing!!.id))
                        }) { Text("History") }
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(painterResource(R.drawable.ic_delete), "Delete")
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (!loaded) return@Scaffold
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Segmented(listOf(0, 1, 2), tab, { listOf("General", "Monitoring", "Control")[it] }) { tab = it }
            Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (tab == 0) {
            Section("Type")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ServerType.entries.forEach { t ->
                    FilterChip(
                        selected = type == t,
                        onClick = {
                            val wasDefault = port.toIntOrNull() == type.defaultPort
                            if (name.isBlank() || ServerType.entries.any { it.label == name }) name = t.label
                            if (wasDefault || port.isBlank()) port = t.defaultPort.toString()
                            if (sshUser in DefaultUsers) sshUser = defaultUser(t)
                            type = t
                        },
                        label = { Text(t.label) },
                        leadingIcon = { Icon(painterResource(t.icon), contentDescription = null, Modifier.size(18.dp)) },
                    )
                }
            }

            PulseTextField(
                value = name, onValueChange = { name = it }, label = { Text("Name") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            PulseTextField(
                value = host, onValueChange = { host = it.trim() }, label = { Text("IP address or hostname") },
                placeholder = { Text("192.168.1.10") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
            PulseTextField(
                value = altHost, onValueChange = { altHost = it.trim() }, label = { Text("Address away from home (optional)") },
                supportingText = { Text("Used when the address above does not answer, e.g. the WireGuard IP") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
            PulseTextField(
                value = port, onValueChange = { v -> port = v.filter(Char::isDigit).take(5) },
                label = { Text("Fallback TCP port") },
                supportingText = { Text("Checked when ping gets no answer") },
                isError = port.isNotEmpty() && !portNum.isPort(),
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            PulseTextField(
                value = webUrl, onValueChange = { webUrl = it.trim(); webUrlTouched = true },
                label = { Text("Web UI (opens on tap)") },
                supportingText = { Text("Leave empty for none") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )

            PulseTextField(
                value = specs, onValueChange = { specs = it }, label = { Text("Specs (optional)") },
                placeholder = { Text("Ryzen 5 5600 · 32 GB · 1 TB NVMe") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            val hosts = others.filter { it.type.category != Category.COMPUTER }
            app.pulse.homelab.ui.ExpressiveVisibility(type.category != Category.COMPUTER && hosts.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Section("Runs on")
                    Text(
                        "Shown under that host in the Host tree layout.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = parentId == null, onClick = { parentId = null }, label = { Text("Nothing") })
                        hosts.forEach { h ->
                            FilterChip(
                                selected = parentId == h.id,
                                onClick = { parentId = h.id },
                                label = { Text(h.name) },
                                leadingIcon = { Icon(painterResource(h.type.icon), null, Modifier.size(18.dp)) },
                            )
                        }
                    }
                }
            }

            }
            if (tab == 1) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Alert me when it's down", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Notifies after 2 failed checks in a row, only when your phone has a network path (home Wi-Fi or VPN).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                androidx.compose.material3.Switch(checked = alert, onCheckedChange = {
                    alert = it
                    // Asked here, when it is needed, not at launch.
                    if (it && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                })
            }

            Section("Service status (optional)")
            Text(
                "Shows one line from a service on this machine, such as queries blocked or streams playing. Use a read-only token. The token stays on this phone and is not in backups.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.FilterChip(selected = connector == null, onClick = { connector = null }, label = { Text("None") })
                Connector.entries.forEach { k ->
                    androidx.compose.material3.FilterChip(selected = connector == k, onClick = { connector = k }, label = { Text(k.label) })
                }
            }
            connector?.let { k ->
                PulseTextField(
                    value = connectorUrl, onValueChange = { connectorUrl = it.trim() }, label = { Text("Service address (optional)") },
                    placeholder = { Text(if (k == Connector.NUT) "host:${k.defaultPort}" else "${if (k.https) "https" else "http"}://${host.ifBlank { "host" }}:${k.defaultPort}") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                if (k.needsToken) PulseTextField(
                    value = token, onValueChange = { token = it.trim() }, label = { Text(if (hasToken) "Token (saved, type to replace)" else "Token") },
                    placeholder = if (k.tokenExample.isNotBlank()) ({ Text(k.tokenExample) }) else null,
                    isError = tokenProblem != null,
                    supportingText = { Text(tokenProblem ?: (k.tokenHint + if (k.https) " https remembers the first certificate it sees." else "")) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                )
                if (connectorUrl.startsWith("https") || (connectorUrl.isBlank() && k.https)) TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), 
                    onClick = { app.pulse.homelab.net.TlsPins.forget(connectorUrl.ifBlank { "https://${host.trim()}:${k.defaultPort}" }) },
                ) { Text("Forget remembered certificate") }
            }

            }
            if (tab == 2) {
            Section("Wake, suspend and stats")
            Text(
                "All optional. A MAC adds Wake. An SSH user set up by the setup script adds stats, and with a MAC also Suspend.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PulseTextField(
                value = mac, onValueChange = { mac = it.trim() }, label = { Text("MAC address") },
                placeholder = { Text("AA:BB:CC:DD:EE:FF") }, isError = !macValid,
                supportingText = { Text(if (macValid) "The setup script prints it" else "Use AA:BB:CC:DD:EE:FF") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PulseTextField(
                    value = sshUser, onValueChange = { sshUser = it.trim() }, label = { Text("SSH user") },
                    singleLine = true, modifier = Modifier.weight(1f),
                )
                PulseTextField(
                    value = sshPort, onValueChange = { v -> sshPort = v.filter(Char::isDigit).take(5) },
                    label = { Text("SSH port") }, isError = !sshPortNum.isPort(),
                    singleLine = true, modifier = Modifier.weight(0.6f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            app.pulse.homelab.ui.ExpressiveVisibility(macBytes != null || host.isNotBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), 
                        onClick = {
                            scope.launch {
                                testing = true
                                val r = c.pc.wake(draft(), only = WakeRoute.RELAY)
                                testing = false
                                snackbar.showSnackbar(r.message)
                            }
                        },
                        enabled = !testing && macBytes != null,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (testing) LoadingIndicator(Modifier.size(20.dp))
                        else Text("Test wake through relay")
                    }
                    OutlinedButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), 
                        onClick = {
                            c.resetHostKey(host.trim(), sshPortNum ?: 22)
                            scope.launch { snackbar.showSnackbar("Host key forgotten. The next connection pins the new one.") }
                        },
                        enabled = host.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) { Text("Reset host key") }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("One-tap actions", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Shows an Actions button that runs commands you defined on the machine, such as restarting a service. Needs the Actions setup script from Setup and help, and the SSH user below.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                androidx.compose.material3.Switch(checked = actions, onCheckedChange = { actions = it })
            }

            Section("Terminal (optional)")
            PulseTextField(
                value = termUser, onValueChange = { termUser = it.trim() }, label = { Text("Your login user") },
                supportingText = { Text("Opens an SSH session in Termux or another SSH app, using your own key there (with the Play build of Termux the command is copied for you to paste). Pulse stores no password or key for it, and its own keys stay limited to one command.") },
                isError = termUser.isNotBlank() && !app.pulse.homelab.Terminal.validUser(termUser),
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            if (existing != null) OutlinedButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), 
                onClick = { app.pulse.homelab.Terminal.open(context, draft())?.let { m -> scope.launch { snackbar.showSnackbar(m) } } },
                enabled = app.pulse.homelab.Terminal.validUser(termUser), modifier = Modifier.fillMaxWidth(),
            ) { Text("Open terminal") }

            }
            }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    scope.launch {
                        val id = dao.upsert(draft()).takeIf { it > 0 } ?: existing!!.id
                        // A saved token belongs to the service it was typed for, so it is dropped when the service or address changes.
                        if (existing != null && token.isBlank() && (connector?.name.orEmpty() != existing!!.connector || connectorUrl.trim() != existing!!.connectorUrl)) c.secrets.delete("svc_$id")
                        if (connector?.needsToken == true && token.isNotBlank()) c.secrets.put("svc_$id", token.toByteArray())
                        if (connector == null) c.secrets.delete("svc_$id")
                        c.status.forgetService(id)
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
                TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = {
                    confirmDelete = false
                    scope.launch { existing?.let { dao.delete(it); c.db.checks().deleteFor(it.id); c.secrets.delete("svc_${it.id}") }; onDone() }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

private fun Int?.isPort() = this != null && this in 1..65535

private val DefaultUsers = setOf("", "pulsesleep", "pulsewake")

/**
 * The user each setup script creates. Other types get none: an SSH user makes the app try to
 * log in every refresh, and appliances like OPNsense lock out a source after failed logins.
 */
private fun defaultUser(t: ServerType) = when {
    t == ServerType.PROXMOX -> "pulsewake"
    t.category == Category.COMPUTER -> "pulsesleep"
    else -> ""
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMediumEmphasized, color = MaterialTheme.colorScheme.primary)
}
