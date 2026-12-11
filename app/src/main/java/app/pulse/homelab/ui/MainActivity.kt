package app.pulse.homelab.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.animation.PathInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.BackEventCompat
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.pulse.homelab.container
import app.pulse.homelab.ui.dashboard.DashboardScreen
import app.pulse.homelab.ui.dashboard.DashboardViewModel
import app.pulse.homelab.ui.edit.ServerEditScreen
import app.pulse.homelab.ui.help.HelpScreen
import app.pulse.homelab.ui.settings.SettingsScreen
import app.pulse.homelab.ui.theme.PulseTheme

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Splash hands off with M3 emphasized-decelerate: the icon grows and fades into the dashboard.
        splashScreen.setOnExitAnimationListener { view ->
            view.animate().alpha(0f).scaleX(1.15f).scaleY(1.15f).setDuration(300L)
                .setInterpolator(PathInterpolator(0.05f, 0.7f, 0.1f, 1f))
                .withEndAction { view.remove() }
                .start()
        }
        val c = container
        setContent {
            PulseTheme {
                val nav = rememberNavController()
                var granted by remember { mutableStateOf(hasLocalNetwork()) }
                val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
                LaunchedEffect(Unit) { if (!granted) ask.launch(LOCAL_NETWORK) }

                // Material shared-axis X: forward slides in from the right, back reverses it.
                // Whole screens use the standard (non-bouncy) spring; the expressive overshoot reads as wobble at this size.
                val spatial = MotionScheme.standard().defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
                val fade = MotionScheme.standard().defaultEffectsSpec<Float>()
                NavHost(
                    nav,
                    startDestination = "dashboard",
                    enterTransition = { slideInHorizontally(spatial) { it / 4 } + fadeIn(fade) },
                    exitTransition = { slideOutHorizontally(spatial) { -it / 4 } + fadeOut(fade) },
                    popEnterTransition = { slideInHorizontally(spatial) { -it / 4 } + fadeIn(fade) },
                    popExitTransition = { slideOutHorizontally(spatial) { it / 4 } + fadeOut(fade) },
                    // Predictive back, matched to system Settings: the page you leave shrinks into a card
                    // (rounded corners in BackCard) and stays opaque on top; the page behind waits dimmed
                    // and shifted left. Tweens, not springs, so it tracks the finger while the gesture seeks it.
                    predictivePopEnterTransition = { slideInHorizontally(tween(BACK_MS, easing = LinearOutSlowInEasing)) { -it / 10 } },
                    predictivePopExitTransition = { edge ->
                        scaleOut(tween(BACK_MS, easing = LinearOutSlowInEasing), targetScale = 0.85f) +
                            // From the left edge the card drifts right a little; from the right it stays centred.
                            slideOutHorizontally(tween(BACK_MS, easing = LinearOutSlowInEasing)) {
                                if (edge == BackEventCompat.EDGE_LEFT) it / 40 else 0
                            } +
                            // Opaque while dragging; fades only once the gesture is committed.
                            fadeOut(keyframes { durationMillis = BACK_MS; 1f at BACK_MS * 9 / 10 })
                    },
                ) {
                    composable("dashboard") {
                        val vm = viewModel { DashboardViewModel(c) }
                        BackCard { DashboardScreen(
                            vm = vm,
                            needsLocalNetwork = !granted,
                            onGrantLocalNetwork = { ask.launch(LOCAL_NETWORK) },
                            onAddServer = { nav.navigate("edit/-1") },
                            onEditServer = { nav.navigate("edit/$it") },
                            onOpenSettings = { nav.navigate("settings") },
                            onOpenHelp = { nav.navigate("help") },
                        ) }
                    }
                    composable("edit/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        val id = entry.arguments?.getLong("id")?.takeIf { it >= 0 }
                        BackCard { ServerEditScreen(id, c, onDone = { nav.popBackStack() }) }
                    }
                    composable("settings") {
                        BackCard { SettingsScreen(c, onBack = { nav.popBackStack() }) }
                    }
                    composable("help") {
                        BackCard { HelpScreen(c, onBack = { nav.popBackStack() }) }
                    }
                }
            }
        }
    }

    private fun hasLocalNetwork() = checkSelfPermission(LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    private companion object {
        const val LOCAL_NETWORK = Manifest.permission.ACCESS_LOCAL_NETWORK
    }
}

private const val BACK_MS = 400

/** Rounds a page's corners as it leaves, and dims it while it waits behind a leaving page. */
@Composable
private fun AnimatedContentScope.BackCard(content: @Composable () -> Unit) {
    val corner by transition.animateDp({ tween(BACK_MS) }, label = "corner") {
        if (it == EnterExitState.PostExit) 32.dp else 0.dp
    }
    val scrim by transition.animateFloat({ tween(BACK_MS) }, label = "scrim") {
        if (it == EnterExitState.PreEnter) 0.6f else 0f
    }
    Box(
        Modifier.clip(RoundedCornerShape(corner)).drawWithContent {
            drawContent()
            if (scrim > 0f) drawRect(Color.Black, alpha = scrim)
        },
    ) { content() }
}
