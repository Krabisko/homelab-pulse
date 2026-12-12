@file:OptIn(ExperimentalMaterial3Api::class)

package app.pulse.homelab.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            NavigationBar {
                Tab.entries.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i, onClick = { tab = i },
                        icon = { Icon(painterResource(t.icon), null) }, label = { Text(t.label) },
                    )
                }
            }
        },
    ) { padding ->
        // Inner screens are Scaffolds too: hand them the bar's height and mark its insets as used.
        Box(Modifier.padding(bottom = padding.calculateBottomPadding()).consumeWindowInsets(PaddingValues(bottom = padding.calculateBottomPadding()))) {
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
    }
}
