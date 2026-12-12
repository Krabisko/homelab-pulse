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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material3.MediumFloatingActionButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.rememberUpdatedState
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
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
import app.pulse.homelab.ui.PulseTextField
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
    // Drag and drop reorders this local list at once; the database is written when the drag ends.
    var order by remember(rawState.servers) { mutableStateOf(rawState.servers.map { it.id }) }
    val orderNow by rememberUpdatedState(order)
    val byId = remember(rawState.servers) { rawState.servers.associateBy { it.id } }
    // Derived lists are remembered so a drag step or a clock tick does not rebuild every card's inputs.
    val ordered = remember(order, byId) { order.mapNotNull(byId::get) }
    // Search narrows the machines drawn; everything below reads this filtered copy.
    val shown = remember(ordered, query) { if (query.isBlank()) ordered else ordered.filter { it.matches(query) } }
    val state = remember(rawState, shown) { rawState.copy(servers = shown) }
    val computers = remember(shown) { shown.filter { it.isComputer } }
    val categories = remember(shown) { byCategory(shown) }
    val tree = remember(shown) { hostTree(shown) }
    val snackbar = remember { SnackbarHostState() }
    val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val bigBar = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val smallBar = TopAppBarDefaults.pinnedScrollBehavior()
    val scrollBehavior = if (landscape) smallBar else bigBar
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmSuspend by remember { mutableStateOf<Server?>(null) }
    // Edit mode: machines are highlighted and a tap opens the editor instead of the web UI.
    var editing by rememberSaveable { mutableStateOf(false) }

    // Items composed in the first moments play the entrance; later ones (scrolling, edits) just appear.
    var entering by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(900); entering = false }

    LaunchedEffect(Unit) { vm.messages.collect { scope.launch { snackbar.showSnackbar(it.message) } } }

    // Ticks the "checked 12 s ago" subtitle. Only the composables that show it read the value, so the rest of the screen stays still.
    val nowState = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { nowState.longValue = System.currentTimeMillis(); delay(1000) } }

    val open: (Server) -> Unit = { server ->
        if (editing) onEditServer(server.id)
        else if (server.webUrl.isNotBlank()) runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(server.webUrl))) }
        else onEditServer(server.id)
    }
    // Tree children are not grid items, so they keep arrow buttons, shown in edit mode.
    val childMover: ((Server, List<Server>) -> Mover)? = if (!editing) null else { s, siblings ->
        val i = siblings.indexOfFirst { it.id == s.id }
        Mover(
            earlier = if (i > 0) ({ vm.move(s, siblings, -1) }) else null,
            later = if (i in 0 until siblings.lastIndex) ({ vm.move(s, siblings, +1) }) else null,
        )
    }

    val gridState = rememberLazyGridState()
    // A machine only moves among its own group (computers, one tile category, or the host cards).
    fun group(key: Any?): String? {
        val k = key as? String ?: return null
        val id = k.substringAfter('-', "").toLongOrNull() ?: return null
        return when {
            k.startsWith("pc-") -> "pc"
            k.startsWith("host-") -> "host"
            k.startsWith("tile-") -> byId[id]?.type?.category?.name
            else -> null
        }
    }
    val reorder = rememberReorderableLazyGridState(gridState) { from, to ->
        val g = group(from.key)
        if (g != null && g == group(to.key)) {
            val a = (from.key as String).substringAfter('-').toLong(); val b = (to.key as String).substringAfter('-').toLong()
            order = order.toMutableList().also { it.remove(a); it.add(it.indexOf(b).let { i -> if (i < 0) it.size else i }, a) }
        }
    }
    val dragDone = { vm.saveOrder(orderNow) }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            val actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
                if (rawState.servers.size > 4) {
                    TextButton(onClick = { searching = !searching; if (!searching) query = "" }) { Text(if (searching) "Close" else "Search") }
                }
                IconButton(onClick = onAddServer) { Icon(painterResource(R.drawable.ic_add), contentDescription = "Add machine") }
                IconButton(onClick = onOpenHelp) { Icon(painterResource(R.drawable.ic_help), contentDescription = "Setup and help") }
            }
            if (landscape) TopAppBar(
                title = { Text("${state.settings.title} · ${subtitle(state, nowState.longValue)}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = actions, scrollBehavior = smallBar,
            ) else LargeFlexibleTopAppBar(
                title = { Text(state.settings.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                subtitle = { Text(subtitle(state, nowState.longValue)) },
                actions = actions, scrollBehavior = bigBar,
            )
        },
        floatingActionButton = {
            if (rawState.servers.isNotEmpty()) MediumFloatingActionButton(
                onClick = { editing = !editing },
                // Portrait: the floating pill sits at the bottom, so the button rides above it.
                modifier = Modifier.padding(bottom = if (landscape) 0.dp else 72.dp).entrance(6, entering),
            ) { Icon(painterResource(if (editing) R.drawable.ic_check_circle_fill else R.drawable.ic_edit), contentDescription = if (editing) "Done editing" else "Edit machines") }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val summary: @Composable () -> Unit = { SummaryBlock(state, nowState, onOpenAlerts, Modifier.entrance(0, entering)) }
        val showSummary = query.isBlank() && rawState.servers.isNotEmpty()
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            // A downward drag must move the card, not start a refresh.
            enabled = !reorder.isAnyItemDragging,
            onRefresh = { vm.pullRefresh() },
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            Row(Modifier.fillMaxSize()) {
                // Landscape: the summary gets its own pane on the left and the machines fill the rest.
                if (landscape && showSummary) Column(
                    Modifier.weight(0.38f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 16.dp),
                ) { summary() }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(if (landscape) 200.dp else 160.dp),
                    state = gridState,
                    contentPadding = PaddingValues(start = if (landscape && showSummary) 8.dp else 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(if (landscape && showSummary) 0.62f else 1f).fillMaxHeight(),
                ) {
                    var o = 0
                    if (needsLocalNetwork) fullSpan("perm") { PermissionCard(onGrantLocalNetwork) }
                    if (searching) fullSpan("search") {
                        PulseTextField(
                            value = query, onValueChange = { query = it }, singleLine = true, label = { Text("Search name, address, type or specs") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (rawState.servers.isEmpty()) { fullSpan("empty") { EmptyServers(onAddServer) }; return@LazyVerticalGrid }
                    if (state.servers.isEmpty()) { fullSpan("nomatch") { Text("No machine matches \"$query\".") }; return@LazyVerticalGrid }
                    if (showSummary && !landscape) fullSpan("summary") { summary() }
                    gridHeader("Computers", o++, entering)
                    if (computers.isEmpty()) fullSpan("pc-setup") { NoComputers(onOpenHelp, Modifier.entrance(o, entering)) }
                    computers.forEach { pc ->
                        val ord = o++
                        item(key = "pc-${pc.id}", span = { GridItemSpan(maxLineSpan) }) {
                            ReorderableItem(reorder, key = "pc-${pc.id}") { dragging ->
                                PcCard(
                                    server = pc, reach = state.results[pc.id], metrics = state.metrics[pc.id], service = state.services[pc.id],
                                    busy = state.busy[pc.id], onWake = { vm.wake(pc) }, onSuspend = { confirmSuspend = pc },
                                    onEdit = { onEditServer(pc.id) }, editing = editing,
                                    modifier = Modifier.entrance(ord, entering).dragLook(dragging)
                                        .longPressDraggableHandle(onDragStopped = { dragDone() }),
                                )
                            }
                        }
                    }
                    when (state.settings.layout) {
                        DashboardLayout.TILES -> categories.forEach { (category, list) ->
                            gridHeader(category.label, o++, entering)
                            list.forEach { srv ->
                                val ord = o++
                                item(key = "tile-${srv.id}") {
                                    ReorderableItem(reorder, key = "tile-${srv.id}") { dragging ->
                                        ServerTile(
                                            server = srv, reach = state.results[srv.id], metrics = state.metrics[srv.id], service = state.services[srv.id],
                                            onOpen = { open(srv) }, editing = editing,
                                            modifier = Modifier.entrance(ord, entering).dragLook(dragging)
                                                .longPressDraggableHandle(onDragStopped = { dragDone() }),
                                        )
                                    }
                                }
                            }
                        }
                        DashboardLayout.TREE -> {
                            if (tree.isNotEmpty()) gridHeader("Hosts", o++, entering)
                            tree.forEach { node ->
                                val ord = o++
                                item(key = "host-${node.host.id}", span = { GridItemSpan(maxLineSpan) }) {
                                    ReorderableItem(reorder, key = "host-${node.host.id}") { dragging ->
                                        HostCard(
                                            node = node, state = state, onOpen = open, editing = editing,
                                            childMover = childMover?.let { m -> { child -> m(child, node.children) } },
                                            modifier = Modifier.entrance(ord, entering).dragLook(dragging)
                                                .longPressDraggableHandle(onDragStopped = { dragDone() }),
                                        )
                                    }
                                }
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

/** Health ring, totals and services. Reads the clock itself so only this block redraws each second. */
@Composable
private fun SummaryBlock(state: DashboardState, now: androidx.compose.runtime.State<Long>, onOpenAlerts: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SummaryHero(state, subtitle(state, now.value), onOpenAlerts)
        if (state.metrics.isNotEmpty() || state.results.isNotEmpty()) StatGrid(state)
        if (state.services.isNotEmpty()) ServicesCard(state)
    }
}

private fun LazyGridScope.fullSpan(key: String, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

private fun LazyGridScope.gridHeader(title: String, order: Int, entering: Boolean) {
    item(key = "hdr-$title", span = { GridItemSpan(maxLineSpan) }) {
        Text(
            title,
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.entrance(order, entering).padding(start = 8.dp, top = 16.dp, bottom = 2.dp),
        )
    }
}

/** The dragged card lifts a little. */
@Composable
private fun Modifier.dragLook(dragging: Boolean): Modifier {
    val scale by animateFloatAsState(if (dragging) 1.04f else 1f, label = "dragScale")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Edit mode: a primary outline marks every machine you can tap to edit. */
@Composable
private fun Modifier.editable(editing: Boolean, shape: Shape): Modifier {
    val c by animateColorAsState(if (editing) MaterialTheme.colorScheme.primary else Color.Transparent, label = "editBorder")
    return border(2.dp, c, shape)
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
    editing: Boolean,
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
    val shape = RoundedCornerShape(32.dp)
    Card(
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
        modifier = modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
            .editable(editing, shape).then(if (editing) Modifier.clip(shape).clickable(onClick = onEdit) else Modifier),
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

private fun Modifier.pressable(shape: Shape, onClick: () -> Unit) = clip(shape).clickable(onClick = onClick)

@Composable
private fun ServerTile(
    server: Server,
    reach: Reach?,
    metrics: Metrics?,
    service: String?,
    onOpen: () -> Unit,
    editing: Boolean,
    modifier: Modifier = Modifier,
) {
    val status = MaterialTheme.statusColors
    val shape = RoundedCornerShape(28.dp)
    Card(
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = modifier.fillMaxWidth().editable(editing, shape).pressable(shape, onOpen)
            .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MachineBadge(
                    server, reach is Reach.Up, 44,
                    MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Spacer(Modifier.weight(1f))
                StatusPill(reach, status.upContainer, status.onUpContainer, status.downContainer, status.onDownContainer)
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
    editing: Boolean,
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
        modifier = modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()).editable(editing, shape),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.pressable(shape) { onOpen(host) }.padding(16.dp),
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
            StatusPill(reach, status.upContainer, status.onUpContainer, status.downContainer, status.onDownContainer)
        }
        if (node.children.isNotEmpty()) {
            Column(Modifier.padding(start = 40.dp, end = 12.dp, bottom = 12.dp)) {
                node.children.forEach { child ->
                    val r = state.results[child.id]
                    val rowShape = RoundedCornerShape(16.dp)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().editable(editing, rowShape).pressable(rowShape) { onOpen(child) }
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
