package app.pulse.homelab.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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
import app.pulse.homelab.ui.settings.SettingsScreen
import app.pulse.homelab.ui.theme.PulseTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val c = container
        setContent {
            PulseTheme {
                val nav = rememberNavController()
                var granted by remember { mutableStateOf(hasLocalNetwork()) }
                val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
                LaunchedEffect(Unit) { if (!granted) ask.launch(LOCAL_NETWORK) }

                NavHost(nav, startDestination = "dashboard") {
                    composable("dashboard") {
                        val vm = viewModel { DashboardViewModel(c) }
                        DashboardScreen(
                            vm = vm,
                            needsLocalNetwork = !granted,
                            onGrantLocalNetwork = { ask.launch(LOCAL_NETWORK) },
                            onAddServer = { nav.navigate("edit/-1") },
                            onEditServer = { nav.navigate("edit/$it") },
                            onOpenSettings = { nav.navigate("settings") },
                        )
                    }
                    composable("edit/{id}", arguments = listOf(navArgument("id") { type = NavType.LongType })) { entry ->
                        val id = entry.arguments?.getLong("id")?.takeIf { it >= 0 }
                        ServerEditScreen(id, c.db.servers(), onDone = { nav.popBackStack() })
                    }
                    composable("settings") {
                        SettingsScreen(c, onBack = { nav.popBackStack() })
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
