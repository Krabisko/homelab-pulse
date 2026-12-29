@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package app.pulse.homelab.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.foundation.clickable
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.Alignment
import app.pulse.homelab.data.Backup
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import androidx.glance.appwidget.updateAll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.pulse.homelab.AppContainer
import app.pulse.homelab.R
import app.pulse.homelab.data.AppSettings
import app.pulse.homelab.data.DashboardLayout
import app.pulse.homelab.data.Server
import app.pulse.homelab.data.ThemeMode
import app.pulse.homelab.data.WakeMethod
import app.pulse.homelab.resetHostKey
import app.pulse.homelab.setup.SetupScripts
import app.pulse.homelab.ui.PulseTextField
import app.pulse.homelab.ui.Segmented
import app.pulse.homelab.ui.icon
import app.pulse.homelab.ui.theme.pageBackdrop
import app.pulse.homelab.widget.StatusWidget
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    c: AppContainer, onOpenHelp: () -> Unit,
    page: SettingsPage = SettingsPage.HOME, onOpenPage: (SettingsPage) -> Unit = {}, onBack: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val view = androidx.compose.ui.platform.LocalView.current
    var s by remember { mutableStateOf<AppSettings?>(null) }
    var wakeable by remember { mutableStateOf(emptyList<Server>()) }

    LaunchedEffect(Unit) {
        s = c.settings.current()
        wakeable = c.labServers().filter { it.canWake }
    }
    // Home only shows summaries, so it follows the saved settings; a group page edits its own copy.
    val live by c.settings.settings.collectAsStateWithLifecycle(null)
    val cur = if (page == SettingsPage.HOME) live else s
    val exportFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val msg = runCatching {
                val text = Backup.export(c.db.servers(), c.db.labs(), c.settings)
                context.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
                "Backup saved"
            }.getOrElse { "Export failed: ${it.message}" }
            snackbar.showSnackbar(msg)
        }
    }
    var pending by remember { mutableStateOf<app.pulse.homelab.data.BackupFile?>(null) }
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                pending = Backup.parse(context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() })
            }.onFailure { snackbar.showSnackbar("Import failed: ${it.message}") }
        }
    }
    // The NIC is written into the relay script, so it must be a plain interface name.
    val nicValid = cur == null || SetupScripts.validNic(cur.relayNic)

    fun save(back: Boolean, quiet: Boolean = false) = scope.launch {
        cur?.let { c.settings.save(it.copy(title = it.title.trim().ifBlank { "Homelab" })) }
        runCatching { StatusWidget().updateAll(context) } // the widget shows the title
        if (!quiet) snackbar.showSnackbar("Saved")
    }

    // Leaving by the back gesture saves too, like system settings (the arrow already did).
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        val toSave = s.takeIf { page != SettingsPage.HOME }
        if (toSave != null && SetupScripts.validNic(toSave.relayNic)) {
            c.appScope.launch { // outlives the closing screen, so the save finishes
                c.settings.save(toSave.copy(title = toSave.title.trim().ifBlank { "Homelab" }))
                runCatching { StatusWidget().updateAll(context) }
            }
        }
    }

    pending?.let { f ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Restore ${f.servers.size} machines?") },
            text = { Text("Machines with the same id are overwritten and your settings are replaced. Service tokens and history of machines that now point somewhere else are removed; enter the tokens again.") },
            confirmButton = {
                androidx.compose.material3.TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = {
                    pending = null
                    scope.launch {
                        val msg = runCatching {
                            Backup.import(f, c.db.servers(), c.db.labs(), c.db.checks(), c.secrets, c.settings)
                            s = c.settings.current()
                            runCatching { StatusWidget().updateAll(context) }
                            "Restored ${f.servers.size} machines"
                        }.getOrElse { "Import failed: ${it.message}" }
                        snackbar.showSnackbar(msg)
                    }
                }) { Text("Restore") }
            },
            dismissButton = { androidx.compose.material3.TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { pending = null }) { Text("Cancel") } },
        )
    }

    val bar = androidx.compose.material3.TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(bar.nestedScrollConnection),
        containerColor = MaterialTheme.pageBackdrop,
        topBar = {
            LargeFlexibleTopAppBar(
                scrollBehavior = bar,
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.pageBackdrop, scrolledContainerColor = MaterialTheme.pageBackdrop),
                title = { Text(page.title) },
                navigationIcon = {
                    if (page != SettingsPage.HOME) IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), "Back") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (cur == null) return@Scaffold
        fun update(f: AppSettings.() -> AppSettings) { s = cur.f() }
        // Look changes apply at once, so you see the result while choosing.
        fun updateNow(f: AppSettings.() -> AppSettings) { val n = cur.f(); s = n; c.appScope.launch { c.settings.save(n) } }

        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(if (page == SettingsPage.HOME) 2.dp else 12.dp),
        ) {
          androidx.compose.material3.Surface(
            shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
            color = if (page == SettingsPage.HOME) androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
          ) {
            Column(Modifier.padding(if (page == SettingsPage.HOME) 0.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(if (page == SettingsPage.HOME) 2.dp else 12.dp)) {
            when (page) {
                SettingsPage.HOME -> {
                    GroupRow(R.drawable.ic_dashboard, "Dashboard", "Title, layout and refresh: ${cur.layout.label}, every ${cur.refreshSeconds} s", true, false) { onOpenPage(SettingsPage.DASHBOARD) }
                    GroupRow(R.drawable.ic_palette, "Appearance", "Theme: ${cur.themeMode.label}${if (cur.oled && cur.themeMode != ThemeMode.LIGHT) " · OLED black" else ""}", false, false) { onOpenPage(SettingsPage.APPEARANCE) }
                    GroupRow(R.drawable.ic_power_settings_new, "Wake and relay", "Method, relay and Quick Settings tile: ${cur.wakeMethod.label}", false, false) { onOpenPage(SettingsPage.WAKE) }
                    GroupRow(R.drawable.ic_shield, "Security", "App lock: ${if (cur.appLock) "on" else "off"}", false, false) { onOpenPage(SettingsPage.SECURITY) }
                    GroupRow(R.drawable.ic_share, "Backup and restore", "Export or import machines and settings", false, false) { onOpenPage(SettingsPage.BACKUP) }
                    GroupRow(R.drawable.ic_settings, "Advanced", "Extra options", false, false) { onOpenPage(SettingsPage.ADVANCED) }
                    GroupRow(R.drawable.ic_help, "Setup and help", "Scripts for your machines, troubleshooting", false, true, onOpenHelp)
                }
                SettingsPage.DASHBOARD -> {
            Field("Title", cur.title, help = "Shown on the dashboard and the widget") {
                update { copy(title = it.take(30)) }
            }
            Segmented(DashboardLayout.entries, cur.layout, { it.label }) { update { copy(layout = it) } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Show hardware line", style = MaterialTheme.typography.bodyLarge)
                    Hint("The CPU, threads and disk summary under each machine's name.")
                }
                Switch(checked = cur.showSpecs, onCheckedChange = { update { copy(showSpecs = it) } })
            }
            Hint(
                when (cur.layout) {
                    DashboardLayout.TILES -> "Servers, VMs and network gear in separate groups of tiles."
                    DashboardLayout.TREE -> "Each machine under the host it runs on. Set it with Runs on when you edit a machine."
                },
            )
            NumField("Refresh every (seconds)", cur.refreshSeconds, Modifier.fillMaxWidth()) {
                update { copy(refreshSeconds = it.coerceIn(5, 3600)) }
            }

                }
                SettingsPage.APPEARANCE -> {
            Section("Theme")
            Segmented(ThemeMode.entries, cur.themeMode, { it.label }) { updateNow { copy(themeMode = it) } }
            Hint("Auto follows the system setting.")
            if (cur.themeMode != ThemeMode.LIGHT) {
                Section("Dark style")
                Segmented(listOf(false, true), cur.oled, { if (it) "OLED black" else "Standard" }) { updateNow { copy(oled = it) } }
                Hint(if (cur.oled) "Deep black backgrounds. Saves power on OLED screens." else "Dark grey surfaces tinted by your wallpaper colours.")
            }
            Section("Feel")
            val systemTouchFeedback = remember { android.provider.Settings.System.getInt(context.contentResolver, android.provider.Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0 }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Haptic feedback", style = MaterialTheme.typography.bodyLarge)
                    Hint(
                        if (systemTouchFeedback) "Short vibrations when you hold or move things, and when an action finishes. Their strength follows Android's touch feedback setting."
                        else "Android's touch feedback is switched off, so there is nothing to feel. Turn it on in Android's Sound & vibration settings.",
                    )
                }
                Switch(checked = cur.haptics, onCheckedChange = { on ->
                    updateNow { copy(haptics = on) }
                    // A sample, so you feel what it is like.
                    if (on) view.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                })
            }

                }
                SettingsPage.WAKE -> {
            Section("Wake method")
            Segmented(WakeMethod.entries, cur.wakeMethod, { it.label.substringBefore(" ").replace("Via", "Relay") }) {
                update { copy(wakeMethod = it) }
            }
            Hint(
                when (cur.wakeMethod) {
                    WakeMethod.AUTO -> "On home Wi-Fi the phone broadcasts the magic packet itself. On VPN or mobile data it asks the relay to send it."
                    WakeMethod.DIRECT -> "Always broadcast from the phone. Only works on the same network."
                    WakeMethod.PROXMOX_SSH -> "Always ask the relay over SSH."
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Field("Broadcast address", cur.wolBroadcast, Modifier.weight(1f), placeholder = "auto",
                    keyboard = KeyboardType.Uri) { update { copy(wolBroadcast = it.trim()) } }
                NumField("WOL port", cur.wolPort, Modifier.weight(0.6f)) { update { copy(wolPort = it) } }
            }

            Section("Wake relay")
            Hint("An always-on Linux box (usually Proxmox) that wakes your PCs when you're away. See Setup and help.")
            Field("Relay IP", cur.relayHost, placeholder = "192.168.1.2", keyboard = KeyboardType.Uri) {
                update { copy(relayHost = it.trim()) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Field("SSH user", cur.relaySshUser, Modifier.weight(1f)) { update { copy(relaySshUser = it.trim()) } }
                NumField("SSH port", cur.relaySshPort, Modifier.weight(0.6f)) { update { copy(relaySshPort = it) } }
            }
            Field("Network interface on the relay", cur.relayNic, error = !nicValid,
                help = if (nicValid) "The interface etherwake sends on, usually vmbr0" else "Letters, digits, . _ - only") {
                update { copy(relayNic = it.trim()) }
            }
            OutlinedButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), 
                onClick = {
                    c.resetHostKey(cur.relayHost, cur.relaySshPort)
                    scope.launch { snackbar.showSnackbar("Relay host key forgotten. The next connection pins the new one.") }
                },
                enabled = cur.relayHost.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Reset relay host key") }

            Section("Quick Settings tile")
            if (wakeable.isEmpty()) {
                Hint("Add a machine with a MAC address to wake it from the tile.")
            } else {
                Hint("The tile wakes this machine.")
                val selected = wakeable.firstOrNull { it.id == cur.tileServerId } ?: wakeable.first()
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    wakeable.forEach { m ->
                        FilterChip(
                            selected = m.id == selected.id,
                            onClick = { update { copy(tileServerId = m.id) } },
                            label = { Text(m.name) },
                            leadingIcon = { Icon(painterResource(m.type.icon), null, Modifier.size(18.dp)) },
                        )
                    }
                }
            }

                }
                SettingsPage.SECURITY -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Lock the app", style = MaterialTheme.typography.bodyLarge)
                    Hint("Fingerprint or screen lock to open it. The widget and Quick Settings tile are not locked.")
                }
                Switch(checked = cur.appLock, onCheckedChange = { want ->
                    // Turning the lock on or off asks for your fingerprint or screen lock first.
                    app.pulse.homelab.ui.authenticate(context, if (want) "Turn on app lock" else "Turn off app lock") { ok ->
                        if (ok) updateNow { copy(appLock = want) } else scope.launch { snackbar.showSnackbar("App lock not changed") }
                    }
                })
            }

                }
                SettingsPage.ADVANCED -> {
            val labs by c.db.labs().observeAll().collectAsStateWithLifecycle(emptyList())
            var newLab by remember { mutableStateOf<String?>(null) }
            var deleteLab by remember { mutableStateOf<app.pulse.homelab.data.Lab?>(null) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Ask before running actions", style = MaterialTheme.typography.bodyLarge)
                    Hint("Off: a tap on an action runs it as root at once, and holding it shows what it does.")
                }
                Switch(checked = cur.confirmActions, onCheckedChange = { updateNow { copy(confirmActions = it) } })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Multiple homelabs", style = MaterialTheme.typography.bodyLarge)
                    Hint("For more than one network, each with its own machines, wake relay and title. A switch button appears on the dashboard once you have two.")
                }
                Switch(checked = cur.multiLab, onCheckedChange = { updateNow { copy(multiLab = it) } })
            }
            if (androidx.compose.ui.res.booleanResource(app.pulse.homelab.R.bool.phone_backup)) Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Phone backup", style = MaterialTheme.typography.bodyLarge)
                    Hint("Adds a Backup tab that copies this phone's files to your PC over USB. Needs Pulse Desktop and USB debugging.")
                }
                Switch(checked = cur.phoneBackup, onCheckedChange = { updateNow { copy(phoneBackup = it) } })
            }
            if (cur.multiLab) {
                Hint("Title and Wake and relay edit the homelab marked active. Tap a homelab to make it active.")
                Column(Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())) { labs.forEach { lab ->
                    Row(Modifier.fillMaxWidth().clickable {
                        scope.launch { c.settings.setActiveLab(lab.id); s = c.settings.current() }
                    }, verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(selected = lab.id == cur.activeLabId, onClick = null)
                        Text(lab.name, Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                        if (labs.size > 1) TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { deleteLab = lab }) { Text("Delete") }
                    }
                } }
                OutlinedButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { newLab = "" }, modifier = Modifier.fillMaxWidth()) { Text("Add homelab") }
            }
            newLab?.let { name ->
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { newLab = null },
                    title = { Text("New homelab") },
                    text = { PulseTextField(value = name, onValueChange = { newLab = it.take(30) }, singleLine = true, label = { Text("Name") }) },
                    confirmButton = { TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), enabled = name.isNotBlank(), onClick = {
                        newLab = null
                        scope.launch { val id = c.addLab(name); c.settings.setActiveLab(id); s = c.settings.current() }
                    }) { Text("Add and switch") } },
                    dismissButton = { TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { newLab = null }) { Text("Cancel") } },
                )
            }
            deleteLab?.let { lab ->
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { deleteLab = null },
                    title = { Text("Delete ${lab.name}?") },
                    text = { Text("Its machines, their tokens and their history are removed too. This cannot be undone.") },
                    confirmButton = { TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = {
                        deleteLab = null
                        scope.launch { c.deleteLab(lab.id); s = c.settings.current() }
                    }) { Text("Delete") } },
                    dismissButton = { TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { deleteLab = null }) { Text("Cancel") } },
                )
            }

                }
                SettingsPage.BACKUP -> {
            Hint("Machines and settings as a JSON file. SSH keys and pinned host keys stay on this phone, so after a restore on a new phone, re-run the setup scripts.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { exportFile.launch("homelab-pulse-backup.json") }, modifier = Modifier.weight(1f)) { Text("Export") }
                OutlinedButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { importFile.launch(arrayOf("application/json", "text/plain")) }, modifier = Modifier.weight(1f)) { Text("Import") }
            }

                }
            }
            }
          }
            Spacer(Modifier.height(24.dp))
        }
    }
}

enum class SettingsPage(val title: String) {
    HOME("Settings"), DASHBOARD("Dashboard"), APPEARANCE("Appearance"), WAKE("Wake and relay"), SECURITY("Security"), BACKUP("Backup and restore"), ADVANCED("Advanced"),
}

@Composable
private fun GroupRow(icon: Int, title: String, summary: String, first: Boolean, last: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.Card(
        onClick = onClick,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = if (first) 28.dp else 6.dp, topEnd = if (first) 28.dp else 6.dp, bottomStart = if (last) 28.dp else 6.dp, bottomEnd = if (last) 28.dp else 6.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(painterResource(icon), null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(painterResource(R.drawable.ic_chevron_right), null)
        }
    }
}

@Composable
private fun Hint(text: String) {
    AnimatedContent(text, label = "hint") {
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    PulseTextField(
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
    PulseTextField(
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
