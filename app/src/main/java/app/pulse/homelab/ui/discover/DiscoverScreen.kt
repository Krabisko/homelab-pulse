@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.pulse.homelab.ui.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.pulse.homelab.AppContainer
import app.pulse.homelab.R
import app.pulse.homelab.net.Discovery
import app.pulse.homelab.net.Found

@Composable
fun DiscoverScreen(c: AppContainer, onBack: () -> Unit, onAdd: (Found) -> Unit) {
    val context = LocalContext.current
    var scanning by remember { mutableStateOf(true) }
    var offline by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf(emptyList<Found>()) }
    val allowed = context.checkSelfPermission(android.Manifest.permission.ACCESS_LOCAL_NETWORK) == android.content.pm.PackageManager.PERMISSION_GRANTED
    LaunchedEffect(Unit) {
        if (!allowed) { scanning = false; return@LaunchedEffect }
        val labServers = c.labServers()
        val known = labServers.map { it.host }.toSet()
        // A router with an OPNsense connector knows names for hosts that have no reverse DNS.
        val router = labServers.firstOrNull { it.connector == app.pulse.homelab.data.Connector.OPNSENSE.name }
        val names = router?.let { s ->
            val t = runCatching { c.secrets.get("svc_${s.id}")?.decodeToString() }.getOrNull().orEmpty()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.pulse.homelab.net.Services.arpNames(s, t) }
        }.orEmpty()
        val r = Discovery.scan(context, names)
        offline = r == null
        found = r.orEmpty().filter { it.ip !in known && it.hostname !in known }
        scanning = false
    }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Scan network") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), "Back") } },
        )
    }) { padding ->
        LazyColumn(Modifier.padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(
                    when {
                        !allowed -> "Allow Nearby devices for Pulse in Android settings (App info → Permissions), then scan again."
                        scanning -> "Scanning your Wi-Fi subnet for SSH, web UI, Proxmox, Home Assistant and Jellyfin ports…"
                        offline -> "Connect to your home Wi-Fi (not the VPN) to scan."
                        found.isEmpty() -> "Nothing new found. Machines you already added are hidden."
                        else -> "Found ${found.size}. Tap Add to fill in a new machine."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            items(found) { f ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${f.ip} · ports ${f.ports.joinToString(", ")} · looks like ${f.type.label}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilledTonalButton(onClick = { onAdd(f) }) { Text("Add") }
                }
            }
        }
    }
}
