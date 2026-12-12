@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package app.pulse.homelab.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.material3.VerticalFloatingToolbar
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.pulse.homelab.AppContainer
import app.pulse.homelab.R
import app.pulse.homelab.ui.theme.pageBackdrop
import app.pulse.homelab.ui.dashboard.DashboardScreen
import app.pulse.homelab.ui.dashboard.DashboardViewModel
import app.pulse.homelab.ui.insights.AlertsScreen
import app.pulse.homelab.ui.insights.AnalyticsScreen
import app.pulse.homelab.ui.settings.SettingsScreen
import kotlinx.coroutines.delay

private enum class Tab(val label: String, val icon: Int) {
    DASHBOARD("Dashboard", R.drawable.ic_dashboard),
    ALERTS("Alerts", R.drawable.ic_notifications),
    ANALYTICS("Analytics", R.drawable.ic_monitoring),
    SETTINGS("Settings", R.drawable.ic_settings),
}

/** Bottom-tab host. Polling lives here so every tab sees fresh status, not only the dashboard. */
@Composable
fun MainScreen(
    c: AppContainer,
    vm: DashboardViewModel,
    needsLocalNetwork: Boolean,
    onGrantLocalNetwork: () -> Unit,
    onAddServer: () -> Unit,
    onEditServer: (Long) -> Unit,
    onOpenHelp: () -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val state by vm.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, state.settings.refreshSeconds) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                vm.refresh()
                delay(state.settings.refreshSeconds.coerceAtLeast(5) * 1000L)
            }
        }
    }
    // Back from another tab returns to the dashboard instead of leaving the app.
    androidx.activity.compose.BackHandler(tab != 0) { tab = 0 }
    val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    // In landscape the pill sits at the left edge, after any cutout or system bar there.
    val startInset = WindowInsets.safeDrawing.asPaddingValues().calculateLeftPadding(androidx.compose.ui.platform.LocalLayoutDirection.current)
    val sideSpace = PILL_SPACE + startInset
    Box(Modifier.fillMaxSize().background(if (tab == Tab.SETTINGS.ordinal) MaterialTheme.pageBackdrop else MaterialTheme.colorScheme.background)) {
        // Content leaves room for the floating pill: on the left in landscape, and at the bottom on every tab but the dashboard (its list scrolls under the pill).
        Box(
            Modifier.fillMaxSize()
                .padding(start = if (landscape) sideSpace else 0.dp, bottom = if (landscape || tab == 0) 0.dp else PILL_SPACE)
                .consumeWindowInsets(PaddingValues(start = if (landscape) sideSpace else 0.dp, bottom = if (landscape || tab == 0) 0.dp else PILL_SPACE)),
        ) {
            when (Tab.entries[tab]) {
                Tab.DASHBOARD -> DashboardScreen(
                    vm = vm, needsLocalNetwork = needsLocalNetwork, onGrantLocalNetwork = onGrantLocalNetwork,
                    onAddServer = onAddServer, onEditServer = onEditServer, onOpenHelp = onOpenHelp,
                    onOpenAlerts = { tab = Tab.ALERTS.ordinal },
                )
                Tab.ALERTS -> AlertsScreen(c, state, onEditServer)
                Tab.ANALYTICS -> AnalyticsScreen(c, state, onEditServer)
                Tab.SETTINGS -> SettingsScreen(c, onOpenHelp, onOpenPage = { ctx.startActivity(SettingsPageActivity.intent(ctx, it)) })
            }
        }
        if (landscape) VerticalFloatingToolbar(
            expanded = true,
            modifier = Modifier.align(Alignment.CenterStart).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical)).padding(start = 12.dp),
            colors = FloatingToolbarDefaults.standardFloatingToolbarColors(toolbarContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            Tab.entries.forEachIndexed { i, t ->
                if (tab == i) FilledTonalIconButton(onClick = {}) { Icon(painterResource(t.icon), t.label) }
                else IconButton(onClick = { tab = i }) { Icon(painterResource(t.icon), t.label) }
            }
        } else HorizontalFloatingToolbar(
            expanded = true,
            modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(bottom = 12.dp),
            colors = FloatingToolbarDefaults.standardFloatingToolbarColors(toolbarContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            // The current tab shows its name; the others are icons.
            Tab.entries.forEachIndexed { i, t ->
                if (tab == i) FilledTonalButton(onClick = {}) { Icon(painterResource(t.icon), null); Spacer(Modifier.width(8.dp)); Text(t.label) }
                else IconButton(onClick = { tab = i }) { Icon(painterResource(t.icon), t.label) }
            }
        }
    }
}

private val PILL_SPACE = 88.dp
