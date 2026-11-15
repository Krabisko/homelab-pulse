@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.pulse.homelab.ui.dashboard

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumExtendedFloatingActionButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.pulse.homelab.R
import app.pulse.homelab.data.Server
import app.pulse.homelab.net.Reach
import app.pulse.homelab.ui.icon
import app.pulse.homelab.ui.theme.statusColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun DashboardScreen(
    vm: DashboardViewModel,
    needsLocalNetwork: Boolean,
    onGrantLocalNetwork: () -> Unit,
    onAddServer: () -> Unit,
    onEditServer: (Long) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmSuspend by remember { mutableStateOf(false) }

    // Poll only while the screen is visible: no background work at all.
    LaunchedEffect(lifecycle, state.settings.refreshSeconds) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                vm.refresh()
                delay(state.settings.refreshSeconds.coerceAtLeast(5) * 1000L)
            }
        }
    }
    LaunchedEffect(Unit) { vm.messages.collect { scope.launch { snackbar.showSnackbar(it.message) } } }

    // Ticks the "checked 12 s ago" subtitle.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Homelab") },
                subtitle = { Text(subtitle(state, now)) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings")
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            MediumExtendedFloatingActionButton(
                onClick = onAddServer,
                icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                text = { Text("Server") },
                expanded = scrollBehavior.state.collapsedFraction < 0.5f,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { vm.pullRefresh() },
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (needsLocalNetwork) {
                    item(key = "perm") { PermissionCard(onGrantLocalNetwork) }
                }
                item(key = "pc") {
                    PcCard(
                        state = state,
                        onWake = vm::wake,
                        onSuspend = { confirmSuspend = true },
                        onSetup = onOpenSettings,
                    )
                }
                item(key = "hdr") {
                    Text(
                        "Servers",
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 8.dp, top = 20.dp, bottom = 6.dp),
                    )
                }
                if (state.servers.isEmpty()) {
                    item(key = "empty") { EmptyServers(onAddServer) }
                }
                itemsIndexed(state.servers, key = { _, s -> s.id }) { i, server ->
                    ServerRow(
                        server = server,
                        reach = state.results[server.id],
                        index = i,
                        count = state.servers.size,
                        onOpen = {
                            if (server.webUrl.isNotBlank()) {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(server.webUrl)))
                                }
                            } else onEditServer(server.id)
                        },
                        onEdit = { onEditServer(server.id) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }

    if (confirmSuspend) {
        AlertDialog(
            onDismissRequest = { confirmSuspend = false },
            icon = { Icon(painterResource(R.drawable.ic_bedtime), contentDescription = null) },
            title = { Text("Suspend ${state.settings.pcName}?") },
            text = { Text("Unsaved work stays in memory. You can wake it again from here.") },
            confirmButton = {
                Button(onClick = { confirmSuspend = false; vm.suspendPc() }) { Text("Suspend") }
            },
            dismissButton = { TextButton(onClick = { confirmSuspend = false }) { Text("Cancel") } },
        )
    }
}

private fun subtitle(state: DashboardState, now: Long): String {
    if (state.servers.isEmpty()) return "No servers yet"
    val up = "${state.upCount} of ${state.servers.size} up"
    if (state.checkedAtMillis == 0L) return "$up · checking…"
    val s = ((now - state.checkedAtMillis) / 1000).coerceAtLeast(0)
    return "$up · checked ${if (s < 2) "just now" else "${s}s ago"}"
}

@Composable
private fun PermissionCard(onGrant: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_lan), contentDescription = null)
                Spacer(Modifier.width(12.dp))
                Text("Local network access", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Android 17 asks before apps talk to devices on your network. Pulse needs it to ping your servers and send the wake packet.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = onGrant) { Text("Allow") }
        }
    }
}

@Composable
private fun PcCard(state: DashboardState, onWake: () -> Unit, onSuspend: () -> Unit, onSetup: () -> Unit) {
    val s = state.settings
    val up = state.pc is Reach.Up
    val known = state.pc != null
    val status = MaterialTheme.statusColors
    val container by animateColorAsState(
        when {
            !s.pcConfigured -> MaterialTheme.colorScheme.surfaceContainerHigh
            up -> status.upContainer
            known -> MaterialTheme.colorScheme.secondaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        label = "pcContainer",
    )
    val content = when {
        up -> status.onUpContainer
        known && s.pcConfigured -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    Card(
        shape = RoundedCornerShape(32.dp),
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = (if (up) MaterialShapes.Cookie9Sided else MaterialShapes.Pill).toShape(),
                    color = content.copy(alpha = 0.12f),
                    contentColor = content,
                    modifier = Modifier.size(56.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_desktop_windows), contentDescription = null, Modifier.size(28.dp))
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.pcName, style = MaterialTheme.typography.headlineSmallEmphasized)
                    Text(
                        when {
                            !s.pcConfigured -> "Not set up yet"
                            state.pcBusy == PcBusy.WAKING -> "Waking…"
                            state.pcBusy == PcBusy.SUSPENDING -> "Suspending…"
                            s.pcHost.isBlank() -> "Add its IP to see if it's on"
                            !known -> "Checking…"
                            up -> "On · ${(state.pc as Reach.Up).latencyMs} ms"
                            else -> "Asleep or off"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            if (!s.pcConfigured) {
                FilledTonalButton(onClick = onSetup) { Text("Set up wake & suspend") }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    val busy = state.pcBusy != PcBusy.NONE
                    Button(
                        onClick = onWake,
                        enabled = !busy && !up,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) {
                        BusyIcon(state.pcBusy == PcBusy.WAKING, R.drawable.ic_power_settings_new)
                        Spacer(Modifier.width(8.dp))
                        Text("Wake")
                    }
                    FilledTonalButton(
                        onClick = onSuspend,
                        enabled = !busy && up && s.canSuspend,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) {
                        BusyIcon(state.pcBusy == PcBusy.SUSPENDING, R.drawable.ic_bedtime)
                        Spacer(Modifier.width(8.dp))
                        Text("Suspend")
                    }
                }
            }
        }
    }
}

@Composable
private fun BusyIcon(busy: Boolean, icon: Int) {
    AnimatedContent(busy, label = "busy") { b ->
        if (b) LoadingIndicator(Modifier.size(24.dp), color = androidx.compose.material3.LocalContentColor.current)
        else Icon(painterResource(icon), contentDescription = null, Modifier.size(24.dp))
    }
}

@Composable
private fun ServerRow(
    server: Server,
    reach: Reach?,
    index: Int,
    count: Int,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val status = MaterialTheme.statusColors
    SegmentedListItem(
        onClick = onOpen,
        onLongClick = onEdit,
        onLongClickLabel = "Edit",
        shapes = ListItemDefaults.segmentedShapes(index, count),
        modifier = modifier,
        leadingContent = {
            Surface(
                shape = MaterialShapes.Cookie4Sided.toShape(),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(painterResource(server.type.icon), contentDescription = null)
                }
            }
        },
        supportingContent = {
            Text(
                buildString {
                    append(server.host)
                    if (reach is Reach.Up) append(" · ${reach.latencyMs} ms ${reach.method.label}")
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusPill(reach, status.upContainer, status.onUpContainer, status.downContainer, status.onDownContainer)
                IconButton(onClick = onEdit) {
                    Icon(painterResource(R.drawable.ic_edit), contentDescription = "Edit ${server.name}")
                }
            }
        },
    ) {
        Text(server.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun StatusPill(reach: Reach?, upBg: Color, upFg: Color, downBg: Color, downFg: Color) {
    val (bg, fg, label, icon) = when (reach) {
        null -> Quad(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurfaceVariant, "…", null)
        is Reach.Up -> Quad(upBg, upFg, "Up", R.drawable.ic_check_circle_fill)
        Reach.Down -> Quad(downBg, downFg, "Down", R.drawable.ic_error_fill)
    }
    val animBg by animateColorAsState(bg, label = "pillBg")
    Surface(shape = RoundedCornerShape(50), color = animBg, contentColor = fg) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            if (icon != null) {
                Icon(painterResource(icon), contentDescription = null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

private data class Quad(val bg: Color, val fg: Color, val label: String, val icon: Int?)

@Composable
private fun EmptyServers(onAdd: () -> Unit) {
    Card(
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(painterResource(R.drawable.ic_dns), contentDescription = null, Modifier.size(40.dp))
            Spacer(Modifier.height(8.dp))
            Text("Add Proxmox, OPNsense, TrueNAS or anything with an IP.", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(onClick = onAdd) { Text("Add server") }
        }
    }
}
