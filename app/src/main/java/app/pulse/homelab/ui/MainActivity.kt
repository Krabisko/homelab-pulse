package app.pulse.homelab.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.BackEventCompat
import android.view.animation.PathInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.fadeIn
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
                    // Predictive back (edge swipe): the page follows the finger away from the edge it
                    // came from and fades; the previous page fades in from the opposite side.
                    predictivePopEnterTransition = { edge ->
                        val dir = if (edge == BackEventCompat.EDGE_RIGHT) 1 else -1
                        slideInHorizontally(spatial) { dir * it / 4 } + fadeIn(fade)
                    },
                    predictivePopExitTransition = { edge ->
                        val dir = if (edge == BackEventCompat.EDGE_RIGHT) -1 else 1
                        slideOutHorizontally(spatial) { dir * it / 4 } + fadeOut(fade)
                    },
                ) {
                    composable("dashboard") {
                        val vm = viewModel { DashboardViewModel(c) }
                        DashboardScreen(
                            vm = vm,
                            needsLocalNetwork = !granted,
                            onGrantLocalNetwork = { ask.launch(LOCAL_NETWORK) },
                            onAddServer = { nav.navigate("edit/-1") },
                            onEditServer = { nav.navigate("edit/$it") },
                            onOpenSettings = { nav.navigate("settings") },
                            onOpenHelp = { nav.navigate("help") },
                        )
                    }
                    composable("edit/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        val id = entry.arguments?.getLong("id")?.takeIf { it >= 0 }
                        ServerEditScreen(id, c, onDone = { nav.popBackStack() })
                    }
                    composable("settings") {
                        SettingsScreen(c, onBack = { nav.popBackStack() })
                    }
                    composable("help") {
                        HelpScreen(c, onBack = { nav.popBackStack() })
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
