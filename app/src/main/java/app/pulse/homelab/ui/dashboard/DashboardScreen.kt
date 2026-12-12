@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.pulse.homelab.ui.dashboard

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumExtendedFloatingActionButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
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
import app.pulse.homelab.data.DashboardLayout
import app.pulse.homelab.data.Server
import app.pulse.homelab.net.Metrics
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
    onOpenHelp: () -> Unit,
    onOpenAlerts: () -> Unit,
) {
    val rawState by vm.state.collectAsStateWithLifecycle()
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    // Search narrows the machines drawn; everything below reads this filtered copy.
    val state = rawState.takeIf { query.isBlank() } ?: rawState.copy(servers = rawState.servers.filter { it.matches(query) })
    val snackbar = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmSuspend by remember { mutableStateOf<Server?>(null) }
    // Arrange mode: arrow buttons replace the status pills and taps stop opening web UIs.
    var arranging by rememberSaveable { mutableStateOf(false) }
    val mover: ((Server, List<Server>) -> Mover)? = if (!arranging) null else { s, siblings ->
        val i = siblings.indexOfFirst { it.id == s.id }
        Mover(
            earlier = if (i > 0) ({ vm.move(s, siblings, -1) }) else null,
            later = if (i in 0 until siblings.lastIndex) ({ vm.move(s, siblings, +1) }) else null,
        )
    }

    // Items composed in the first moments play the entrance; later ones (scrolling, edits) just appear.
    var entering by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(900); entering = false }

    LaunchedEffect(Unit) { vm.messages.collect { scope.launch { snackbar.showSnackbar(it.message) } } }

    // Ticks the "checked 12 s ago" subtitle.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }

    val open: (Server) -> Unit = { server ->
        if (server.webUrl.isNotBlank()) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(server.webUrl))) }
        } else onEditServer(server.id)
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(state.settings.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                subtitle = { Text(subtitle(state, now)) },
                actions = {
                    if (rawState.servers.size > 4) {
                        TextButton(onClick = { searching = !searching; if (!searching) query = "" }) { Text(if (searching) "Close" else "Search") }
                    }
                    if (rawState.servers.size > 1 && query.isBlank()) {
                        TextButton(onClick = { arranging = !arranging }) { Text(if (arranging) "Done" else "Arrange") }
                    }
                    IconButton(onClick = onOpenHelp) {
                        Icon(painterResource(R.drawable.ic_help), contentDescription = "Setup and help")
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            MediumExtendedFloatingActionButton(
                onClick = onAddServer,
                icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                text = { Text("Machine") },
                expanded = scrollBehavior.state.collapsedFraction < 0.5f,
                modifier = Modifier.entrance(6, entering),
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
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                var order = 0
                if (needsLocalNetwork) {
                    item(key = "perm") { PermissionCard(onGrantLocalNetwork) }
                }
                if (searching) item(key = "search") {
                    androidx.compose.material3.OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true, label = { Text("Search name, address, type or specs") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (rawState.servers.isEmpty()) {
                    item(key = "empty") { EmptyServers(onAddServer) }
                    return@LazyColumn
                }
                if (state.servers.isEmpty()) {
                    item(key = "nomatch") { Text("No machine matches \"$query\".") }
                    return@LazyColumn
                }

                if (query.isBlank()) {
                    val o = order; order += 3
                    item(key = "hero") { SummaryHero(state, subtitle(state, now), onOpenAlerts, Modifier.animateItem().entrance(o, entering)) }
                    if (state.metrics.isNotEmpty() || state.results.isNotEmpty()) item(key = "stats") { StatGrid(state, Modifier.animateItem().entrance(o + 1, entering)) }
                    if (state.services.isNotEmpty()) item(key = "svc") { ServicesCard(state, Modifier.animateItem().entrance(o + 2, entering)) }
                }
                header("Computers", order++, entering)
                if (state.computers.isEmpty()) {
                    item(key = "pc-setup") { NoComputers(onOpenHelp, Modifier.animateItem().entrance(order, entering)) }
                }
                state.computers.forEach { pc ->
                    val o = order++
                    item(key = "pc-${pc.id}") {
                        PcCard(
                            server = pc,
                            reach = state.results[pc.id],
                            metrics = state.metrics[pc.id],
                            service = state.services[pc.id],
                            busy = state.busy[pc.id],
                            onWake = { vm.wake(pc) },
                            onSuspend = { confirmSuspend = pc },
                            onEdit = { onEditServer(pc.id) },
                            mover = mover?.invoke(pc, state.computers),
                            modifier = Modifier.animateItem().entrance(o, entering),
                        )
                    }
                }

                when (state.settings.layout) {
                    DashboardLayout.TILES -> byCategory(state.servers).forEach { (category, list) ->
                        header(category.label, order++, entering)
                        list.chunked(2).forEach { pair ->
                            val o = order++
                            item(key = "tiles-${pair.first().id}") {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.animateItem().entrance(o, entering),
                                ) {
                                    pair.forEach { s ->
                                        ServerTile(
                                            server = s, reach = state.results[s.id], metrics = state.metrics[s.id], service = state.services[s.id],
                                            onOpen = { if (!arranging) open(s) }, onEdit = { onEditServer(s.id) },
                                            mover = mover?.invoke(s, list),
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    DashboardLayout.TREE -> {
                        val tree = hostTree(state.servers)
                        if (tree.isNotEmpty()) header("Hosts", order++, entering)
                        tree.forEach { node ->
                            val o = order++
                            item(key = "host-${node.host.id}") {
                                HostCard(
                                    node = node, state = state, onOpen = { if (!arranging) open(it) }, onEdit = onEditServer,
                                    hostMover = mover?.invoke(node.host, tree.map { it.host }),
                                    childMover = mover?.let { m -> { child -> m(child, node.children) } },
                                    modifier = Modifier.animateItem().entrance(o, entering),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    confirmSuspend?.let { pc ->
        AlertDialog(
            onDismissRequest = { confirmSuspend = null },
            icon = { Icon(painterResource(R.drawable.ic_bedtime), contentDescription = null) },
            title = { Text("Suspend ${pc.name}?") },
            text = { Text("Unsaved work stays in memory. You can wake it again from here.") },
            confirmButton = {
                Button(onClick = { confirmSuspend = null; vm.suspendPc(pc) }) { Text("Suspend") }
            },
            dismissButton = { TextButton(onClick = { confirmSuspend = null }) { Text("Cancel") } },
        )
    }
}

private fun LazyListScope.header(title: String, order: Int, entering: Boolean) {
    item(key = "hdr-$title") {
        Text(
            title,
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.animateItem().entrance(order, entering)
                .padding(start = 8.dp, top = 16.dp, bottom = 2.dp),
        )
    }
}

/** Staggered rise-and-fade on first show, driven by the theme's expressive spatial spring. */
@Composable
private fun Modifier.entrance(order: Int, play: Boolean): Modifier {
    val progress = remember { Animatable(if (play) 0f else 1f) }
    val spec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(Unit) {
        if (progress.value < 1f) {
            delay(order.coerceAtMost(10) * 50L)
            progress.animateTo(1f, spec)
        }
    }
    return graphicsLayer {
        alpha = progress.value.coerceIn(0f, 1f)
        translationY = (1f - progress.value) * 40.dp.toPx()
    }
}

private fun subtitle(state: DashboardState, now: Long): String {
    if (state.servers.isEmpty()) return "Nothing added yet"
    val up = "${state.upCount} of ${state.servers.size} up"
    if (state.checkedAtMillis == 0L) return "$up · checking…"
    val s = ((now - state.checkedAtMillis) / 1000).coerceAtLeast(0)
    return "$up · checked ${if (s < 2) "just now" else "${s}s ago"}"
}

@Composable
private fun ActionsButton(server: Server, up: Boolean) {
    val context = LocalContext.current
    val guests = up && server.connector == app.pulse.homelab.data.Connector.PROXMOX.name
    val actions = server.actions && server.sshUser.isNotBlank() && up
    if (!guests && !actions) return
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (guests) TextButton(onClick = { context.startActivity(app.pulse.homelab.ui.GuestsActivity.intent(context, server.id)) }, contentPadding = PaddingValues(0.dp)) { Text("Guests") }
        if (actions) TextButton(onClick = { context.startActivity(app.pulse.homelab.ui.ActionsActivity.intent(context, server.id)) }, contentPadding = PaddingValues(0.dp)) { Text("Actions") }
    }
}

@Composable
private fun ServiceLine(text: String?) {
    if (text != null) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun MetricsLine(metrics: Metrics?, short: Boolean = false) {
    AnimatedVisibility(metrics != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        // AnimatedVisibility keeps the last value on screen while it collapses.
        var last by remember { mutableStateOf(metrics) }
        if (metrics != null) last = metrics
        last?.let {
            Text(
                if (short) it.short() else it.line(),
                style = MaterialTheme.typography.bodySmall,
                // Wraps on narrow cards and tiles instead of losing values.
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Machine icon on a shape that morphs to a cookie while the machine is up. */
@Composable
private fun MachineBadge(server: Server, up: Boolean, size: Int, color: Color, contentColor: Color) {
    AnimatedContent(
        up,
        transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.8f)) togetherWith (fadeOut() + scaleOut(targetScale = 0.8f)) },
        label = "badge",
    ) { isUp ->
        Surface(
            shape = (if (isUp) MaterialShapes.Cookie9Sided else MaterialShapes.Pill).toShape(),
            color = color,
            contentColor = contentColor,
            modifier = Modifier.size(size.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(painterResource(server.type.icon), contentDescription = null, Modifier.size((size / 2).dp))
            }
        }
    }
}

@Composable
private fun PcCard(
    server: Server,
    reach: Reach?,
    metrics: Metrics?,
    service: String?,
    busy: PcBusy?,
    onWake: () -> Unit,
    onSuspend: () -> Unit,
    onEdit: () -> Unit,
    mover: Mover?,
    modifier: Modifier = Modifier,
) {
    val up = reach is Reach.Up
    val known = reach != null
    val status = MaterialTheme.statusColors
    val container by animateColorAsState(
        when {
            !server.canWake -> MaterialTheme.colorScheme.surfaceContainerHigh
            up -> status.upContainer
            known -> MaterialTheme.colorScheme.secondaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "pcContainer",
    )
    val content by animateColorAsState(
        when {
            up -> status.onUpContainer
            known && server.canWake -> MaterialTheme.colorScheme.onSecondaryContainer
            else -> MaterialTheme.colorScheme.onSurface
        },
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "pcContent",
    )
    Card(
        shape = RoundedCornerShape(32.dp),
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
        modifier = modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MachineBadge(server, up, 56, content.copy(alpha = 0.12f), content)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(server.name, style = MaterialTheme.typography.headlineSmallEmphasized)
                    Text(
                        when {
                            busy == PcBusy.WAKING -> "Waking…"
                            busy == PcBusy.SUSPENDING -> "Suspending…"
                            !known -> "Checking…"
                            up -> "On · ${(reach as Reach.Up).latencyMs} ms"
                            else -> "Asleep or off"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (server.specs.isNotBlank()) Text(
                        server.specs, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    MetricsLine(metrics.takeIf { up })
                    ServiceLine(service.takeIf { up })
                    ActionsButton(server, up)
                }
                if (mover != null) {
                    ArrangeButtons(mover, server.name, horizontal = false)
                } else {
                    IconButton(onClick = onEdit) {
                        Icon(painterResource(R.drawable.ic_edit), contentDescription = "Edit ${server.name}")
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            if (!server.canWake) {
                FilledTonalButton(onClick = onEdit) { Text("Add its MAC to wake it") }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onWake,
                        enabled = busy == null && !up,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) {
                        BusyIcon(busy == PcBusy.WAKING, R.drawable.ic_power_settings_new)
                        Spacer(Modifier.width(8.dp))
                        Text("Wake")
                    }
                    FilledTonalButton(
                        onClick = onSuspend,
                        enabled = busy == null && up && server.canSuspend,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f).height(56.dp),
                    ) {
                        BusyIcon(busy == PcBusy.SUSPENDING, R.drawable.ic_bedtime)
                        Spacer(Modifier.width(8.dp))
                        Text("Suspend")
                    }
                }
            }
        }
    }
}

@Composable
private fun NoComputers(onSetup: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        shape = RoundedCornerShape(32.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text("Wake and suspend your PCs", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text("Add a Desktop or Laptop with its MAC address.", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(onClick = onSetup) { Text("Set up wake and suspend") }
        }
    }
}

/** Arrange-mode moves for one machine among its siblings; null where it can't go further. */
private class Mover(val earlier: (() -> Unit)?, val later: (() -> Unit)?)

/** ← → on tiles (they flow across the grid), ↑ ↓ on cards and tree rows. */
@Composable
private fun ArrangeButtons(mover: Mover, name: String, horizontal: Boolean) {
    Row {
        listOf(mover.earlier to "earlier", mover.later to "later").forEach { (move, word) ->
            // The back arrow points left; turn it to point the way this button moves.
            val turn = when {
                horizontal && word == "earlier" -> 0f
                horizontal -> 180f
                word == "earlier" -> 90f
                else -> -90f
            }
            FilledTonalIconButton(onClick = { move?.invoke() }, enabled = move != null) {
                Icon(painterResource(R.drawable.ic_arrow_back), "Move $name $word", Modifier.rotate(turn))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.pressable(shape: Shape, onOpen: () -> Unit, onEdit: () -> Unit) =
    clip(shape).combinedClickable(onClick = onOpen, onLongClick = onEdit, onLongClickLabel = "Edit")

@Composable
private fun ServerTile(
    server: Server,
    reach: Reach?,
    metrics: Metrics?,
    service: String?,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    mover: Mover?,
    modifier: Modifier = Modifier,
) {
    val status = MaterialTheme.statusColors
    val shape = RoundedCornerShape(28.dp)
    Card(
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = modifier.pressable(shape, onOpen, onEdit)
            .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MachineBadge(
                    server, reach is Reach.Up, 44,
                    MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Spacer(Modifier.weight(1f))
                if (mover != null) ArrangeButtons(mover, server.name, horizontal = true)
                else StatusPill(reach, status.upContainer, status.onUpContainer, status.downContainer, status.onDownContainer)
            }
            Spacer(Modifier.height(12.dp))
            Text(server.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (reach is Reach.Up) "${reach.latencyMs} ms ${reach.method.label}" else server.host,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (server.specs.isNotBlank()) Text(
                server.specs, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            MetricsLine(metrics.takeIf { reach is Reach.Up }, short = true)
            ServiceLine(service.takeIf { reach is Reach.Up })
            ActionsButton(server, reach is Reach.Up)
        }
    }
}

@Composable
private fun HostCard(
    node: HostNode,
    state: DashboardState,
    onOpen: (Server) -> Unit,
    onEdit: (Long) -> Unit,
    hostMover: Mover?,
    childMover: ((Server) -> Mover)?,
    modifier: Modifier = Modifier,
) {
    val status = MaterialTheme.statusColors
    val host = node.host
    val reach = state.results[host.id]
    val shape = RoundedCornerShape(28.dp)
    Card(
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.pressable(shape, { onOpen(host) }, { onEdit(host.id) }).padding(16.dp),
        ) {
            MachineBadge(
                host, reach is Reach.Up, 48,
                MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(host.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    buildString {
                        append(host.host)
                        if (reach is Reach.Up) append(" · ${reach.latencyMs} ms")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                if (host.specs.isNotBlank()) Text(
                    host.specs, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                MetricsLine(state.metrics[host.id].takeIf { reach is Reach.Up })
                ServiceLine(state.services[host.id].takeIf { reach is Reach.Up })
                ActionsButton(host, reach is Reach.Up)
            }
            if (hostMover != null) ArrangeButtons(hostMover, host.name, horizontal = false)
            else StatusPill(reach, status.upContainer, status.onUpContainer, status.downContainer, status.onDownContainer)
        }
        if (node.children.isNotEmpty()) {
            Column(Modifier.padding(start = 40.dp, end = 12.dp, bottom = 12.dp)) {
                node.children.forEach { child ->
                    val r = state.results[child.id]
                    val rowShape = RoundedCornerShape(16.dp)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().pressable(rowShape, { onOpen(child) }, { onEdit(child.id) })
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(painterResource(child.type.icon), contentDescription = null, Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(child.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            MetricsLine(state.metrics[child.id].takeIf { r is Reach.Up }, short = true)
                            ServiceLine(state.services[child.id].takeIf { r is Reach.Up })
                            ActionsButton(child, r is Reach.Up)
                        }
                        if (childMover != null) ArrangeButtons(childMover(child), child.name, horizontal = false)
                        else StatusPill(r, status.upContainer, status.onUpContainer, status.downContainer, status.onDownContainer)
                    }
                }
            }
        }
    }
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
private fun BusyIcon(busy: Boolean, icon: Int) {
    AnimatedContent(busy, label = "busy") { b ->
        if (b) LoadingIndicator(Modifier.size(24.dp), color = androidx.compose.material3.LocalContentColor.current)
        else Icon(painterResource(icon), contentDescription = null, Modifier.size(24.dp))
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
            Text("Add your PCs, Proxmox, OPNsense, VMs or anything with an IP.", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(onClick = onAdd) { Text("Add server") }
        }
    }
}


private fun Server.matches(q: String) = listOf(name, host, type.label, specs).any { it.contains(q.trim(), ignoreCase = true) }
