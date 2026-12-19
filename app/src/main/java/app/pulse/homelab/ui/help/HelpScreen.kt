@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.pulse.homelab.ui.help

import app.pulse.homelab.ui.SubPage
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.pulse.homelab.AppContainer
import app.pulse.homelab.KeyRole
import app.pulse.homelab.R
import app.pulse.homelab.setup.SetupScripts
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val FEEDBACK = "krabiskogit@gmail.com"
private const val PC_USER = "pulsesleep"

@Composable
fun HelpScreen(c: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pcScript by remember { mutableStateOf<String?>(null) }
    var relayScript by remember { mutableStateOf<String?>(null) }
    var actionsScript by remember { mutableStateOf<String?>(null) }
    var actionsRelayScript by remember { mutableStateOf<String?>(null) }
    var relayProblem by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }

    LaunchedEffect(reload) {
        val read = { name: String -> context.assets.open(name).bufferedReader().use { it.readText() } }
        val s = c.settings.current()
        val stats = c.keys.publicKey(KeyRole.STATS)
        pcScript = SetupScripts.pc(read, PC_USER, c.keys.publicKey(KeyRole.SUSPEND), stats, c.keys.publicKey(KeyRole.SESSION))
        relayScript = SetupScripts.relay(read, s.relaySshUser, s.relayNic, c.keys.publicKey(KeyRole.WAKE), stats)
        val runKey = c.keys.publicKey(KeyRole.RUN)
        actionsScript = SetupScripts.actions(read, PC_USER, runKey)
        actionsRelayScript = SetupScripts.actions(read, s.relaySshUser, runKey)
        relayProblem = if (relayScript == null) "Check the relay's SSH user and network interface in Settings." else null
    }

    SubPage(title = "Setup and help", onBack = onBack) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Step(1, "Allow local network access") {
                Body("Android asks the first time you open the app. Without it the app can't reach anything at home. If you said no, tap Allow on the dashboard.")
            }
            Step(2, "Add your machines") {
                Body("Tap + Machine. Pick a type: Desktop or Laptop for PCs you want to wake, then Proxmox, VMs, network gear and the rest. Each one needs a name and its IP address. VMs can say which host they run on.")
            }
            Step(3, "Set up each PC") {
                Body("This one script covers suspend, lock, log out, stats and Wake-on-LAN. On the PC, open a terminal running bash, paste the whole script and press Enter. It asks for your password once.")
                Body("At the end it prints the PC's IP and MAC address. Put them on that machine's edit screen, with SSH user $PC_USER. Then turn on Wake on LAN (sometimes called Power on by PCI-E) in the PC's BIOS.")
                Body("Run the same script on any other Linux machine whose stats you want to see.")
                pcScript?.let { ScriptCard("PC setup script", it) }
            }
            Step(4, "Wake from anywhere (optional)") {
                Body("At home the phone wakes PCs by itself. Away from home, over your VPN, an always-on Linux box (usually Proxmox) sends the wake for you.")
                Body("In the Proxmox web page, open your node, then Shell. Paste the script and press Enter. Put the IP it prints into Settings > Wake and relay. To see Proxmox's own stats, set its SSH user to pulsewake on its edit screen.")
                relayScript?.let { ScriptCard("Relay setup script", it) }
                relayProblem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
            Step(5, "One-tap actions (optional)") {
                Body("Run your own commands on a machine from the Actions button, for example restart a service or reboot. You write each action as an executable file in /etc/homelab-pulse/actions on the machine. The phone can only pick one of those files by name, so a lost phone cannot run anything else.")
                Body("Paste this script on the machine as user $PC_USER (use the second one on the Proxmox relay). Then turn on One-tap actions on its edit screen and set its SSH user to the same user.")
                actionsScript?.let { ScriptCard("Actions script", it) }
                actionsRelayScript?.let { ScriptCard("Actions script for the relay user", it) }
            }
            Step(6, "Try it") {
                Body("Tap Wake on a PC card. To check the relay from home, use Test wake through relay on the PC's edit screen.")
            }

            Step(7, "Service status (optional)") {
                Body("Machines can show one line from their own service, for example guests running on Proxmox. On the machine's edit screen pick the service and paste a read-only token.")
                Body("Proxmox: user@pve!name=secret, with the PVEAuditor role on both the user and the token. OPNsense: key:secret from a user with System: Gateways. TrueNAS: an API key from a user with the Readonly Admin role; it needs a TrueNAS version that has the /api/current WebSocket API.")
            }

            Header("Good to know")
            Problem("Change the tiles at the top") {
                Body("Hold a tile, or tap the pencil button, to edit. Each tile gets arrows to move it and a Hide button. Add metric brings a hidden one back.")
            }
            Problem("Actions: ask first or run at once") {
                Body("Settings > Advanced > Ask before running actions. With it off, a tap runs the action as root at once; hold an action to see what it does.")
            }
            Problem("App lock") {
                Body("Settings > Security. Turning the lock on or off asks for your fingerprint or screen lock first. The widget and the Quick Settings tile are not locked.")
            }
            Problem("More than one homelab") {
                Body("Settings > Advanced > Multiple homelabs. Each homelab has its own machines, title and wake relay, and only the active one is checked. A Switch button appears on the dashboard once you have two.")
            }

            Header("If something doesn't work")
            Problem("“Key rejected”") {
                Body("The script hasn't run on that machine yet, or the keys were replaced. Run the script again.")
            }
            Problem("“The relay is outdated”") {
                Body("The relay was set up by an older version of the app. Run the relay script again.")
            }
            Problem("“Host key changed”") {
                Body("The machine's SSH identity changed, for example after a reinstall. If you expected that, tap Reset host key on its edit screen (for the relay, in Settings).")
            }
            Problem("Wake does nothing") {
                Body("Check Wake on LAN in the BIOS, that the PC is plugged in with a network cable, and that its MAC is right. At home the phone has to be on the same network.")
            }
            Problem("Wake-on-LAN without NetworkManager") {
                Body("Run sudo ethtool -s <interface> wol g, and make it permanent with your network tool: for systemd-networkd, a .link file with WakeOnLan=magic.")
            }
            Problem("No stats on a card") {
                Body("Fill in the machine's SSH user, and run its setup script again if it was set up by an older version.")
            }
            Problem("Replace the phone's keys") {
                Body("Makes new keys, for example if the phone was lost and found. Afterwards run the scripts on every machine again.")
                var confirm by remember { mutableStateOf(false) }
                LaunchedEffect(confirm) { if (confirm) { delay(3000); confirm = false } }
                OutlinedButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = {
                    if (!confirm) confirm = true
                    else scope.launch {
                        confirm = false
                        KeyRole.entries.forEach { c.keys.regenerate(it) }
                        reload++
                    }
                }) { Text(if (confirm) "Tap again to replace" else "Make new keys") }
            }

            Header("Feedback")
            Body("Found a bug or have an idea? Write to $FEEDBACK.")
            Button(
                onClick = {
                    val mail = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$FEEDBACK"))
                        .putExtra(Intent.EXTRA_SUBJECT, "Homelab Pulse $version feedback")
                    runCatching { context.startActivity(mail) }
                },
                shapes = ButtonDefaults.shapes(),
            ) { Text("Send feedback") }
            Header("Legal")
            // Texts live in docs/legal and are packaged as assets, so the app and the repo share one copy.
            listOf("Privacy Policy" to "PRIVACY.md", "Terms of Service" to "TERMS.md", "Open-source notices" to "NOTICES.md")
                .forEach { (title, file) ->
                    Problem(title) {
                        Body(remember(file) { context.assets.open(file).bufferedReader().use { it.readText() } })
                    }
                }
            Text(
                "Homelab Pulse $version",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Step(n: Int, title: String, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = MaterialShapes.Cookie6Sided.toShape(),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) { Text("$n", style = MaterialTheme.typography.titleMedium) }
                }
                Spacer(Modifier.width(12.dp))
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}

@Composable
private fun Problem(title: String, content: @Composable () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "chevron")
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            // The back arrow turned to point down, flipping up when open.
            Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = if (open) "Collapse" else "Expand",
                modifier = Modifier.rotate(-90f + turn))
        }
        app.pulse.homelab.ui.ExpressiveVisibility(open) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun ScriptCard(title: String, script: String) {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var shown by remember { mutableStateOf(false) }
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_key), contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleSmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = {
                    scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(title, script))) }
                }) {
                    Icon(painterResource(R.drawable.ic_content_copy), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp)); Text("Copy")
                }
                FilledTonalButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, script)
                    context.startActivity(Intent.createChooser(send, title))
                }) {
                    Icon(painterResource(R.drawable.ic_share), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp)); Text("Share")
                }
                OutlinedButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { shown = !shown }) { Text(if (shown) "Hide" else "Show") }
            }
            app.pulse.homelab.ui.ExpressiveVisibility(shown) {
                SelectionContainer {
                    Text(script, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMediumEmphasized,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp),
    )
}

@Composable
private fun Body(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium)
}
