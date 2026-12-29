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
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.height
import androidx.compose.animation.scaleIn
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Spring
import androidx.compose.animation.AnimatedContent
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
import app.pulse.homelab.ui.phone.PhoneBackupScreen
import app.pulse.homelab.ui.settings.SettingsScreen
import kotlinx.coroutines.delay

private enum class Tab(val label: String, val icon: Int) {
    DASHBOARD("Dashboard", R.drawable.ic_dashboard),
    ALERTS("Alerts", R.drawable.ic_notifications),
    ANALYTICS("Analytics", R.drawable.ic_monitoring),
    PHONE("Backup", R.drawable.ic_phone_backup),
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
    val showPhone = state.settings.phoneBackup && androidx.compose.ui.res.booleanResource(R.bool.phone_backup)
    val tabs = Tab.entries.filter { it != Tab.PHONE || showPhone }
    val current = if (tab == Tab.PHONE.ordinal && !showPhone) 0 else tab
    // Back from another tab returns to the dashboard instead of leaving the app.
    androidx.activity.compose.BackHandler(current != 0) { tab = 0 }
    val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    // In landscape the pill sits at the left edge, after any cutout or system bar there.
    val startInset = WindowInsets.safeDrawing.asPaddingValues().calculateLeftPadding(androidx.compose.ui.platform.LocalLayoutDirection.current)
    val sideSpace = PILL_SPACE + startInset
    // Motion tokens are read here: the transition lambda below is not composable.
    val fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val growSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AnimatedContent(
            targetState = current,
            // Material "fade through" for top-level destinations: the old page fades out fast, then the new one
            // fades in while growing slightly from 92%. No slide, so nothing implies an order between tabs.
            transitionSpec = {
                (fadeIn(fadeInSpec) + scaleIn(growSpec, initialScale = 0.92f)) togetherWith fadeOut(fadeOutSpec) using SizeTransform(clip = false)
            },
            label = "tab",
        ) { t ->
            // Content leaves room for the floating pill: on the left in landscape, and at the bottom on every tab but the dashboard (its list scrolls under the pill).
            val start = if (landscape) sideSpace else 0.dp
            val bottom = if (landscape || t == 0) 0.dp else PILL_SPACE
            Box(
                Modifier.fillMaxSize()
                    .background(if (t == Tab.SETTINGS.ordinal) MaterialTheme.pageBackdrop else MaterialTheme.colorScheme.background)
                    .padding(start = start, bottom = bottom)
                    .consumeWindowInsets(PaddingValues(start = start, bottom = bottom)),
            ) {
                when (Tab.entries[t]) {
                    Tab.DASHBOARD -> DashboardScreen(
                        vm = vm, needsLocalNetwork = needsLocalNetwork, onGrantLocalNetwork = onGrantLocalNetwork,
                        onAddServer = onAddServer, onEditServer = onEditServer, onOpenHelp = onOpenHelp,
                        onOpenAlerts = { tab = Tab.ALERTS.ordinal },
                    )
                    Tab.ALERTS -> AlertsScreen(c, state, onEditServer)
                    Tab.ANALYTICS -> AnalyticsScreen(c, state, onEditServer)
                    Tab.PHONE -> PhoneBackupScreen(c)
                    Tab.SETTINGS -> SettingsScreen(c, onOpenHelp, onOpenPage = { ctx.startActivity(SettingsPageActivity.intent(ctx, it)) })
                }
            }
        }
        if (landscape) VerticalFloatingToolbar(
            expanded = true,
            modifier = Modifier.align(Alignment.CenterStart).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical)).padding(start = 12.dp),
            colors = FloatingToolbarDefaults.standardFloatingToolbarColors(toolbarContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            tabs.forEach { t -> PillItem(current == t.ordinal, t.label, t.icon, showLabel = false) { tab = t.ordinal } }
        } else HorizontalFloatingToolbar(
            expanded = true,
            modifier = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(bottom = 12.dp),
            colors = FloatingToolbarDefaults.standardFloatingToolbarColors(toolbarContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            // The selected tab shows its name; the highlight and the label grow and fade as the selection moves.
            tabs.forEach { t -> PillItem(current == t.ordinal, t.label, t.icon, showLabel = true) { tab = t.ordinal } }
        }
    }
}

/** One tab in the pill: a single composable per tab, so selecting animates colour and width instead of swapping widgets. */
@Composable
private fun PillItem(selected: Boolean, label: String, icon: Int, showLabel: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Color>()
    val bg by animateColorAsState(if (selected) colors.secondaryContainer else Color.Transparent, fade, label = "pillBg")
    val fg by animateColorAsState(if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant, fade, label = "pillFg")
    Row(
        Modifier.height(48.dp).clip(CircleShape).background(bg)
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp)
            .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = label, tint = fg)
        AnimatedVisibility(
            showLabel && selected,
            enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) + expandHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec()),
            exit = fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec()) + shrinkHorizontally(MaterialTheme.motionScheme.defaultSpatialSpec()),
        ) { Text(label, Modifier.padding(start = 8.dp), color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
    }
}

private val PILL_SPACE = 88.dp

private val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
