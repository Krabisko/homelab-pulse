@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.pulse.homelab.ui.settings

import android.content.ClipData
import android.content.Intent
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.pulse.homelab.AppContainer
import app.pulse.homelab.KeyRole
import app.pulse.homelab.R
import app.pulse.homelab.data.AppSettings
import app.pulse.homelab.data.WakeMethod
import app.pulse.homelab.net.WakeOnLan
import app.pulse.homelab.net.WakeRoute
import app.pulse.homelab.resetHostKey
import kotlinx.coroutines.launch

/** The exact line to paste into ~/.ssh/authorized_keys for each key. */
fun authorizedKeysLine(role: KeyRole, s: AppSettings, publicKey: String): String = when (role) {
    KeyRole.WAKE ->
        """restrict,command="sudo /usr/sbin/etherwake -i ${s.relayNic.ifBlank { "vmbr0" }} ${s.pcMac.ifBlank { "<PC-MAC>" }.uppercase()}" $publicKey"""
    KeyRole.SUSPEND ->
        """restrict,command="sudo /usr/bin/systemctl suspend" $publicKey"""
}

@Composable
fun SettingsScreen(c: AppContainer, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var s by remember { mutableStateOf<AppSettings?>(null) }
    var wakeKey by remember { mutableStateOf<String?>(null) }
    var suspendKey by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        s = c.settings.current()
        wakeKey = c.keys.publicKey(KeyRole.WAKE)
        suspendKey = c.keys.publicKey(KeyRole.SUSPEND)
    }
    val cur = s
    val macValid = cur == null || cur.pcMac.isBlank() || WakeOnLan.parseMac(cur.pcMac) != null

    fun save(back: Boolean) = scope.launch {
        cur?.let { c.settings.save(it.copy(pcMac = it.pcMac.trim().uppercase())) }
        if (back) onBack() else snackbar.showSnackbar("Saved")
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = { if (macValid) save(back = true) else onBack() }) {
                        Icon(painterResource(R.drawable.ic_arrow_back), "Back")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (cur == null) return@Scaffold
        fun update(f: AppSettings.() -> AppSettings) { s = cur.f() }

        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Section("Desktop PC")
            Field("Name", cur.pcName) { update { copy(pcName = it) } }
            Field("MAC address", cur.pcMac, placeholder = "AA:BB:CC:DD:EE:FF", error = !macValid,
                help = if (macValid) "Needed for Wake-on-LAN" else "Use AA:BB:CC:DD:EE:FF") { update { copy(pcMac = it) } }
            Field("IP address", cur.pcHost, placeholder = "192.168.1.50", keyboard = KeyboardType.Uri,
                help = "Used for the on/off check and for suspend") { update { copy(pcHost = it.trim()) } }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Field("SSH user", cur.pcSshUser, Modifier.weight(1f)) { update { copy(pcSshUser = it.trim()) } }
                NumField("SSH port", cur.pcSshPort, Modifier.weight(0.6f)) { update { copy(pcSshPort = it) } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Field("Broadcast address", cur.pcBroadcast, Modifier.weight(1f), placeholder = "auto",
                    keyboard = KeyboardType.Uri) { update { copy(pcBroadcast = it.trim()) } }
                NumField("WOL port", cur.pcWolPort, Modifier.weight(0.6f)) { update { copy(pcWolPort = it) } }
            }

            Section("Wake method")
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth()) {
                val all = WakeMethod.entries
                all.forEachIndexed { i, m ->
                    ToggleButton(
                        checked = cur.wakeMethod == m,
                        onCheckedChange = { update { copy(wakeMethod = m) } },
                        shapes = when (i) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            all.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text(m.label.substringBefore(" ").replace("Via", "Proxmox"), maxLines = 1) }
                }
            }
            Text(
                when (cur.wakeMethod) {
                    WakeMethod.AUTO -> "On home Wi-Fi the phone broadcasts the magic packet itself. On VPN or mobile data it asks Proxmox to send it."
                    WakeMethod.DIRECT -> "Always broadcast from the phone. Only works on the same LAN."
                    WakeMethod.PROXMOX_SSH -> "Always ask Proxmox over SSH to run etherwake."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Section("Proxmox wake relay")
            Field("Proxmox IP", cur.relayHost, placeholder = "192.168.1.2", keyboard = KeyboardType.Uri) {
                update { copy(relayHost = it.trim()) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Field("SSH user", cur.relaySshUser, Modifier.weight(1f)) { update { copy(relaySshUser = it.trim()) } }
                NumField("SSH port", cur.relaySshPort, Modifier.weight(0.6f)) { update { copy(relaySshPort = it) } }
            }
            Field("Bridge / NIC on Proxmox", cur.relayNic, help = "The interface etherwake sends on, usually vmbr0") {
                update { copy(relayNic = it.trim()) }
            }

            Section("SSH keys")
            Text(
                "Pulse made two keys on this phone. Paste each line into ~/.ssh/authorized_keys for the user on that machine. The command= part means the key can only do that one thing. See docs/SETUP.md for sudoers.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            wakeKey?.let { k ->
                // Without a MAC the line holds the <PC-MAC> placeholder, which breaks the server side.
                KeyCard("Wake key → Proxmox (${cur.relaySshUser})", authorizedKeysLine(KeyRole.WAKE, cur, k),
                    blocked = if (WakeOnLan.parseMac(cur.pcMac) == null) "Enter the PC's MAC address to copy this line." else null,
                    onRegenerate = { scope.launch { wakeKey = c.keys.regenerate(KeyRole.WAKE) } })
            }
            suspendKey?.let { k ->
                KeyCard("Suspend key → PC (${cur.pcSshUser})", authorizedKeysLine(KeyRole.SUSPEND, cur, k),
                    onRegenerate = { scope.launch { suspendKey = c.keys.regenerate(KeyRole.SUSPEND) } })
            }

            Section("Test & trust")
            Button(
                onClick = {
                    scope.launch {
                        testing = true
                        c.settings.save(cur.copy(pcMac = cur.pcMac.trim().uppercase()))
                        val r = c.pc.wake(only = WakeRoute.RELAY)
                        testing = false
                        snackbar.showSnackbar(r.message)
                    }
                },
                enabled = !testing && cur.relayConfigured && cur.pcMac.isNotBlank() && macValid,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (testing) LoadingIndicator(Modifier.padding(end = 8.dp).height(20.dp))
                Text("Send a wake through Proxmox now")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        c.resetHostKey(cur.relayHost, cur.relaySshPort)
                        scope.launch { snackbar.showSnackbar("Proxmox host key forgotten. Next connect pins the new one.") }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Reset Proxmox key") }
                OutlinedButton(
                    onClick = {
                        c.resetHostKey(cur.pcHost, cur.pcSshPort)
                        scope.launch { snackbar.showSnackbar("PC host key forgotten. Next connect pins the new one.") }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("Reset PC key") }
            }

            Section("Status")
            NumField("Refresh every (seconds)", cur.refreshSeconds, Modifier.fillMaxWidth()) {
                update { copy(refreshSeconds = it.coerceIn(5, 3600)) }
            }

            Spacer(Modifier.height(4.dp))
            Button(
                onClick = { save(back = false) },
                enabled = macValid,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Save") }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleMediumEmphasized,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp),
    )
}

@Composable
private fun Field(
    label: String,
    value: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    placeholder: String? = null,
    help: String? = null,
    error: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        supportingText = help?.let { { Text(it) } },
        isError = error,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = modifier,
    )
}

@Composable
private fun NumField(label: String, value: Int, modifier: Modifier, onChange: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { v ->
            text = v.filter(Char::isDigit).take(5)
            text.toIntOrNull()?.let(onChange)
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

@Composable
private fun KeyCard(title: String, line: String, blocked: String? = null, onRegenerate: () -> Unit) {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_key), contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.height(8.dp))
            if (blocked == null) {
                SelectionContainer {
                    Text(line, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            } else {
                Text(blocked, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(enabled = blocked == null, onClick = {
                    scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("authorized_keys", line))) }
                }) {
                    Icon(painterResource(R.drawable.ic_content_copy), null, Modifier.height(18.dp))
                    Spacer(Modifier.width(6.dp)); Text("Copy")
                }
                FilledTonalButton(enabled = blocked == null, onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, line)
                    context.startActivity(Intent.createChooser(send, null))
                }) {
                    Icon(painterResource(R.drawable.ic_share), null, Modifier.height(18.dp))
                    Spacer(Modifier.width(6.dp)); Text("Share")
                }
                // Second tap within 3 s makes a new pair; you must then re-paste the line on the server.
                OutlinedButton(onClick = {
                    if (confirm) { confirm = false; onRegenerate() } else confirm = true
                }) { Text(if (confirm) "Tap again" else "New key") }
            }
            if (confirm) {
                LaunchedEffect(Unit) { kotlinx.coroutines.delay(3000); confirm = false }
            }
        }
    }
}
