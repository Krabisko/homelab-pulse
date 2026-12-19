@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.pulse.homelab.ui.dashboard

import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.widthIn
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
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
import androidx.compose.material3.MediumFloatingActionButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.combinedClickable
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
    // Derived lists are remembered so a clock tick does not rebuild every card's inputs.
    val ordered = rawState.servers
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
    var confirmLogout by remember { mutableStateOf<Server?>(null) }
    // Edit mode: machines are highlighted and a tap opens the editor instead of the web UI.
    var editing by rememberSaveable { mutableStateOf(false) }

    // Items composed in the first moments play the entrance; later ones (scrolling, edits) just appear.
    var entering by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) { delay(900); entering = false }

    val haptics = app.pulse.homelab.ui.rememberHaptics(rawState.settings.haptics)
    // Wake and suspend answer with a short confirm or reject buzz as well as the message.
    LaunchedEffect(Unit) { vm.messages.collect { if (it.ok) haptics.confirm() else haptics.reject(); scope.launch { snackbar.showSnackbar(it.message) } } }

    // Ticks the "checked 12 s ago" subtitle. Only the composables that show it read the value, so the rest of the screen stays still.
    val nowState = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { nowState.longValue = System.currentTimeMillis(); delay(1000) } }

    val open: (Server) -> Unit = { server ->
        if (editing) onEditServer(server.id)
        else if (server.webUrl.isNotBlank()) runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(server.webUrl))) }
        else onEditServer(server.id)
    }
    // Edit mode also shows arrow buttons: they move a machine one place among its neighbours.
    val mover: ((Server, List<Server>) -> Mover)? = if (!editing) null else { s, siblings ->
        val i = siblings.indexOfFirst { it.id == s.id }
        Mover(
            earlier = if (i > 0) ({ vm.move(s, siblings, -1) }) else null,
            later = if (i in 0 until siblings.lastIndex) ({ vm.move(s, siblings, +1) }) else null,
        )
    }

    // Machines glide to their new place when an arrow moves them: the expressive spatial spring.
    val place = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
    val gridState = rememberLazyGridState()
    val scrolled by remember { derivedStateOf { gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0 } }
    app.pulse.homelab.ui.ProvideHaptics(haptics) {
    androidx.compose.runtime.CompositionLocalProvider(LocalShowSpecs provides state.settings.showSpecs) {
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            val actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
                // Only people who turned on multiple homelabs and made a second one ever see this.
                if (state.settings.multiLab && state.labs.size >= 2) LabSwitcher(state.labs, state.settings.activeLabId, vm::switchLab)
                if (rawState.servers.size > 4) {
                    TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { searching = !searching; if (!searching) query = "" }) { Text(if (searching) "Close" else "Search") }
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
            // Nothing above the machines is editable, so in portrait the button only shows once you start scrolling
            // (landscape has the machines in their own pane, always in view). It grows in by scale: fading a shadowed surface looks jagged.
            AnimatedVisibility(
                visible = rawState.servers.isNotEmpty() && (landscape || editing || scrolled),
                enter = scaleIn(MaterialTheme.motionScheme.fastSpatialSpec()),
                exit = scaleOut(MaterialTheme.motionScheme.fastSpatialSpec()),
                // Portrait: the floating pill sits at the bottom, so the button rides above it.
                modifier = Modifier.padding(bottom = if (landscape) 0.dp else 72.dp),
            ) {
                MediumFloatingActionButton(onClick = { editing = !editing }) {
                    Icon(painterResource(if (editing) R.drawable.ic_check_circle_fill else R.drawable.ic_edit), contentDescription = if (editing) "Done editing" else "Edit machines")
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val summary: @Composable () -> Unit = { SummaryBlock(state, nowState, onOpenAlerts, editing, { editing = true }, vm, { m -> scope.launch { snackbar.showSnackbar(m) } }, Modifier.entrance(0, entering)) }
        val showSummary = query.isBlank() && rawState.servers.isNotEmpty()
        PullToRefreshBox(
            isRefreshing = state.refreshing,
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
                            run {
                                PcCard(
                                    server = pc, reach = state.results[pc.id], metrics = state.metrics[pc.id], service = state.services[pc.id],
                                    busy = state.busy[pc.id], onWake = { vm.wake(pc) }, onSuspend = { confirmSuspend = pc },
                                    onLock = { vm.lockPc(pc) }, onLogout = { confirmLogout = pc },
                                    onEdit = { onEditServer(pc.id) }, editing = editing,
                                    mover = mover?.invoke(pc, computers),
                                    modifier = Modifier.entrance(ord, entering).animateItem(placementSpec = place),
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
                                    run {
                                        ServerTile(
                                            server = srv, reach = state.results[srv.id], metrics = state.metrics[srv.id], service = state.services[srv.id],
                                            onOpen = { open(srv) }, onEdit = { onEditServer(srv.id) }, editing = editing,
                                            mover = mover?.invoke(srv, list),
                                            modifier = Modifier.entrance(ord, entering).animateItem(placementSpec = place),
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
                                    run {
                                        HostCard(
                                            node = node, state = state, onOpen = open, onEdit = onEditServer, editing = editing,
                                            hostMover = mover?.invoke(node.host, tree.map { it.host }),
                                            childMover = mover?.let { m -> { child -> m(child, node.children) } },
                                            modifier = Modifier.entrance(ord, entering).animateItem(placementSpec = place),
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

    } // LocalShowSpecs
    } // haptics

    confirmLogout?.let { pc ->
        AlertDialog(
            onDismissRequest = { confirmLogout = null },
            title = { Text("Log out of ${pc.name}?") },
            text = { Text("Every desktop session on it is closed. Unsaved work is lost.") },
            confirmButton = {
                Button(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { confirmLogout = null; vm.logoutPc(pc) }) { Text("Log out") }
            },
            dismissButton = { TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { confirmLogout = null }) { Text("Cancel") } },
        )
    }
    confirmSuspend?.let { pc ->
        AlertDialog(
            onDismissRequest = { confirmSuspend = null },
            icon = { Icon(painterResource(R.drawable.ic_bedtime), contentDescription = null) },
            title = { Text("Suspend ${pc.name}?") },
            text = { Text("Unsaved work stays in memory. You can wake it again from here.") },
            confirmButton = {
                Button(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { confirmSuspend = null; vm.suspendPc(pc) }) { Text("Suspend") }
            },
            dismissButton = { TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { confirmSuspend = null }) { Text("Cancel") } },
        )
    }
}

/** Whether cards show the hardware line (Settings → Dashboard). */
private val LocalShowSpecs = androidx.compose.runtime.compositionLocalOf { true }

/** Health ring, totals and services. Reads the clock itself so only this block redraws each second. */
@Composable
private fun SummaryBlock(state: DashboardState, now: androidx.compose.runtime.State<Long>, onOpenAlerts: () -> Unit, editing: Boolean, onEdit: () -> Unit, vm: DashboardViewModel, onMessage: (String) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SummaryHero(state, subtitle(state, now.value), onOpenAlerts)
        if (state.metrics.isNotEmpty() || state.results.isNotEmpty()) StatGrid(state, editing, onEdit, vm::moveMetric, vm::hideMetric, vm::showMetric)
        if (state.services.isNotEmpty()) ServicesCard(state, onMessage)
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

/** Guests (Proxmox) and Actions as icon-only tonal pills. They morph their corners while pressed. */
@Composable
private fun ActionPills(server: Server, up: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val guests = up && server.connector == app.pulse.homelab.data.Connector.PROXMOX.name
    val actions = server.actions && server.sshUser.isNotBlank() && up
    if (!guests && !actions) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (guests) PillIcon(R.drawable.ic_stacks, "Guests") { context.startActivity(app.pulse.homelab.ui.GuestsActivity.intent(context, server.id)) }
        if (actions) PillIcon(R.drawable.ic_bolt, "Actions") { context.startActivity(app.pulse.homelab.ui.ActionsActivity.intent(context, server.id)) }
    }
}

/**
 * Icon-only pill. Hold it and it grows to show its name (with a haptic tap); let go and it stays 1.5 s, then shrinks back without opening anything.
 * A normal tap opens the screen.
 */
@Composable
private fun PillIcon(icon: Int, description: String, onClick: () -> Unit) {
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val haptics = app.pulse.homelab.ui.LocalHaptics.current
    var open by remember { mutableStateOf(false) }
    var peeked by remember { mutableStateOf(false) }
    LaunchedEffect(pressed) {
        if (pressed) { peeked = false; delay(350); peeked = true; open = true; haptics.hold() }
        // After letting go the name stays a moment, so a big finger that covered it can lift and still read it.
        else if (open) { delay(1500); open = false }
    }
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntSize>()
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    androidx.compose.material3.FilledTonalButton(
        // Releasing after the label showed must not also open the screen.
        onClick = { if (!peeked) onClick(); peeked = false },
        interactionSource = source, shapes = androidx.compose.material3.ButtonDefaults.shapes(),
        modifier = Modifier.height(40.dp).widthIn(min = 56.dp).animateContentSize(spatial), contentPadding = PaddingValues(horizontal = 16.dp),
    ) {
        Icon(painterResource(icon), if (open) null else description, Modifier.size(20.dp))
        AnimatedVisibility(open, enter = fadeIn(fade) + expandHorizontally(spatial), exit = fadeOut(fade) + shrinkHorizontally(spatial)) {
            Text(description, Modifier.padding(start = 8.dp), maxLines = 1)
        }
    }
}

/** The facts under a machine's name (address, hardware, metrics, service) in their own rounded patch, apart from the card itself. Not tappable. */
@Composable
private fun InfoPill(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.surfaceContainerHighest, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp), color = color, contentColor = LocalContentColor.current, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), content = content)
    }
}

@Composable
private fun ServiceLine(text: String?) {
    if (text != null) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun MetricsLine(metrics: Metrics?, short: Boolean = false) {
    app.pulse.homelab.ui.ExpressiveVisibility(metrics != null) {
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
    onLock: () -> Unit,
    onLogout: () -> Unit,
    onEdit: () -> Unit,
    editing: Boolean,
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
    val shape = RoundedCornerShape(32.dp)
    Card(
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
        modifier = modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
            .editable(editing, shape).pressable(shape, { if (editing) onEdit() }, onEdit),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MachineBadge(server, up, 56, content.copy(alpha = 0.12f), content)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(server.name, style = MaterialTheme.typography.headlineSmallEmphasized)
                }
                if (mover != null) ArrangeButtons(mover, server.name, horizontal = false)
            }
            Spacer(Modifier.height(12.dp))
            InfoPill(color = content.copy(alpha = 0.10f)) {
                    Text(
                        when {
                            busy == PcBusy.WAKING -> "Waking…"
                            busy == PcBusy.SUSPENDING -> "Suspending…"
                            busy == PcBusy.LOCKING -> "Locking…"
                            busy == PcBusy.LOGGING_OUT -> "Logging out…"
                            !known -> "Checking…"
                            up -> "On · ${(reach as Reach.Up).latencyMs} ms"
                            else -> "Asleep or off"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (LocalShowSpecs.current && server.specs.isNotBlank()) Text(
                        server.specs, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    MetricsLine(metrics.takeIf { up })
                    ServiceLine(service.takeIf { up })
            }
            // Actions sit above Wake, on the left.
            if (server.actions && server.sshUser.isNotBlank() && up) { Spacer(Modifier.height(12.dp)); ActionPills(server, up) }
            Spacer(Modifier.height(16.dp))
            if (!server.canWake) {
                FilledTonalButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = onEdit) { Text("Add its MAC to wake it") }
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
            if (server.canControlSession) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("Lock" to onLock, "Log out" to onLogout).forEach { (label, action) ->
                        OutlinedButton(
                            onClick = action,
                            enabled = busy == null && up,
                            shapes = ButtonDefaults.shapes(),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = content),
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) { Text(label) }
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
            FilledTonalButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = onSetup) { Text("Set up wake and suspend") }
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
            val haptics = app.pulse.homelab.ui.LocalHaptics.current
            FilledTonalIconButton(onClick = { haptics.tick(); move?.invoke() }, enabled = move != null) {
                Icon(painterResource(R.drawable.ic_arrow_back), "Move $name $word", Modifier.rotate(turn))
            }
        }
    }
}

/** Tap opens; hold edits. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.pressable(shape: Shape, onClick: () -> Unit, onEdit: () -> Unit) =
    clip(shape).combinedClickable(onClick = onClick, onLongClick = onEdit, onLongClickLabel = "Edit")

@Composable
private fun ServerTile(
    server: Server,
    reach: Reach?,
    metrics: Metrics?,
    service: String?,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    editing: Boolean,
    mover: Mover?,
    modifier: Modifier = Modifier,
) {
    val status = MaterialTheme.statusColors
    val shape = RoundedCornerShape(28.dp)
    Card(
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = modifier.fillMaxWidth().editable(editing, shape).pressable(shape, onOpen, onEdit)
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
            Spacer(Modifier.height(8.dp))
            InfoPill {
            Text(
                if (reach is Reach.Up) "${reach.latencyMs} ms ${reach.method.label}" else server.host,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (LocalShowSpecs.current && server.specs.isNotBlank()) Text(
                server.specs, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            MetricsLine(metrics.takeIf { reach is Reach.Up }, short = true)
            ServiceLine(service.takeIf { reach is Reach.Up })
            }
            ActionPills(server, reach is Reach.Up, Modifier.padding(top = 12.dp))
        }
    }
}

@Composable
private fun HostCard(
    node: HostNode,
    state: DashboardState,
    onOpen: (Server) -> Unit,
    onEdit: (Long) -> Unit,
    editing: Boolean,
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
        modifier = modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()).editable(editing, shape),
    ) {
        Column(Modifier.pressable(shape, { onOpen(host) }, { onEdit(host.id) }).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MachineBadge(
                host, reach is Reach.Up, 48,
                MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(host.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (hostMover != null) ArrangeButtons(hostMover, host.name, horizontal = false)
            else StatusPill(reach, status.upContainer, status.onUpContainer, status.downContainer, status.onDownContainer)
        }
        Spacer(Modifier.height(12.dp))
        InfoPill {
                Text(
                    buildString {
                        append(host.host)
                        if (reach is Reach.Up) append(" · ${reach.latencyMs} ms")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                if (LocalShowSpecs.current && host.specs.isNotBlank()) Text(
                    host.specs, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                MetricsLine(state.metrics[host.id].takeIf { reach is Reach.Up })
                ServiceLine(state.services[host.id].takeIf { reach is Reach.Up })
        }
        }
        if (node.children.isNotEmpty()) {
            Column(Modifier.padding(start = 40.dp, end = 12.dp, bottom = 12.dp)) {
                node.children.forEach { child ->
                    val r = state.results[child.id]
                    val rowShape = RoundedCornerShape(16.dp)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().editable(editing, rowShape).pressable(rowShape, { onOpen(child) }, { onEdit(child.id) })
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(painterResource(child.type.icon), contentDescription = null, Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(child.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            MetricsLine(state.metrics[child.id].takeIf { r is Reach.Up }, short = true)
                            ServiceLine(state.services[child.id].takeIf { r is Reach.Up })
                            ActionPills(child, r is Reach.Up, Modifier.padding(top = 8.dp))
                        }
                        if (childMover != null) ArrangeButtons(childMover(child), child.name, horizontal = false)
                        else StatusPill(r, status.upContainer, status.onUpContainer, status.downContainer, status.onDownContainer)
                    }
                }
            }
        }
        // Guests and Actions of the host itself: bottom left of its card.
        ActionPills(host, reach is Reach.Up, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp))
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
            Button(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = onGrant) { Text("Allow") }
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
            FilledTonalButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = onAdd) { Text("Add server") }
        }
    }
}


private fun Server.matches(q: String) = listOf(name, host, type.label, specs).any { it.contains(q.trim(), ignoreCase = true) }

/** Switch button for the dashboard: lists the homelabs and moves to the one tapped. */
@Composable
private fun LabSwitcher(labs: List<app.pulse.homelab.data.Lab>, active: Long, onSwitch: (Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(shapes = androidx.compose.material3.ButtonDefaults.shapes(), onClick = { open = true }) { Text("Switch") }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            labs.forEach { lab ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(lab.name) },
                    leadingIcon = { androidx.compose.material3.RadioButton(selected = lab.id == active, onClick = null) },
                    onClick = { open = false; if (lab.id != active) onSwitch(lab.id) },
                )
            }
        }
    }
}
