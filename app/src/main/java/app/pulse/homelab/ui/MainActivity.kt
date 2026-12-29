package app.pulse.homelab.ui

import android.Manifest
import android.content.Intent
import app.pulse.homelab.hasLocalNetwork
import android.os.Bundle
import android.view.animation.PathInterpolator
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
import app.pulse.homelab.container
import app.pulse.homelab.ui.dashboard.DashboardViewModel
import app.pulse.homelab.ui.edit.ServerEditScreen
import app.pulse.homelab.ui.help.HelpScreen
import app.pulse.homelab.ui.actions.ActionsScreen
import app.pulse.homelab.ui.discover.DiscoverScreen
import app.pulse.homelab.ui.edit.Prefill
import app.pulse.homelab.ui.history.HistoryScreen
import app.pulse.homelab.net.Found
import app.pulse.homelab.data.ServerType
import app.pulse.homelab.ui.settings.SettingsPage
import app.pulse.homelab.ui.settings.SettingsScreen
import app.pulse.homelab.ui.theme.PulseTheme

/**
 * The dashboard. Every other screen is its own activity, like system Settings, so Android draws
 * its own transitions between them, including the predictive back gesture (shrink to a card,
 * fade out, previous screen comes forward).
 */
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
            PulseTheme { AppLock(c) {
                var granted by remember { mutableStateOf(hasLocalNetwork()) }
                val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
                LaunchedEffect(Unit) { if (!granted) ask.launch(LOCAL_NETWORK) }
                MainScreen(
                    c = c,
                    vm = viewModel { DashboardViewModel(c) },
                    needsLocalNetwork = !granted,
                    onGrantLocalNetwork = { ask.launch(LOCAL_NETWORK) },
                    onAddServer = { startActivity(EditActivity.intent(this, null)) },
                    onEditServer = { startActivity(EditActivity.intent(this, it)) },
                    onOpenHelp = { startActivity(Intent(this, HelpActivity::class.java)) },
                )
            } }
        }
    }

    private companion object {
        const val LOCAL_NETWORK = Manifest.permission.ACCESS_LOCAL_NETWORK
    }
}

class SettingsPageActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val page = SettingsPage.valueOf(intent.getStringExtra(PAGE) ?: SettingsPage.DASHBOARD.name)
        setContent {
            PulseTheme { AppLock(container) { SettingsScreen(container, onOpenHelp = {}, page = page, onBack = ::finish) } }
        }
    }

    companion object {
        private const val PAGE = "page"
        fun intent(from: android.content.Context, page: SettingsPage) =
            Intent(from, SettingsPageActivity::class.java).putExtra(PAGE, page.name)
    }
}

class HelpActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { PulseTheme { HelpScreen(container, onBack = ::finish) } }
    }
}

class EditActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val id = intent.getLongExtra(ID, -1).takeIf { it >= 0 }
        val prefill = intent.getStringExtra(HOST)?.let {
            Prefill(it, intent.getStringExtra(NAME).orEmpty(), ServerType.valueOf(intent.getStringExtra(TYPE) ?: "OTHER"), intent.getIntExtra(PORT, 0))
        }
        setContent {
            PulseTheme {
                AppLock(container) {
                    ServerEditScreen(id, container, onDone = ::finish, prefill = prefill,
                        onScan = { startActivity(Intent(this, DiscoverActivity::class.java)); finish() })
                }
            }
        }
    }

    companion object {
        private const val ID = "id"
        private const val HOST = "host"
        private const val NAME = "name"
        private const val TYPE = "type"
        private const val PORT = "port"
        fun intent(from: ComponentActivity, id: Long?) =
            Intent(from, EditActivity::class.java).putExtra(ID, id ?: -1)

        fun intent(from: android.content.Context, f: Found) = Intent(from, EditActivity::class.java)
            .putExtra(HOST, f.ip).putExtra(NAME, f.name).putExtra(TYPE, f.type.name)
            .putExtra(PORT, listOf(443, 8006, 8123, 8096, 80, 22).first { it in f.ports })
    }
}

class HistoryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val id = intent.getLongExtra(ID, -1)
        setContent { PulseTheme { AppLock(container) { HistoryScreen(id, container, onBack = ::finish) } } }
    }

    companion object {
        private const val ID = "id"
        fun intent(from: android.content.Context, id: Long) = Intent(from, HistoryActivity::class.java).putExtra(ID, id)
    }
}

class DiscoverActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            PulseTheme {
                AppLock(container) {
                    DiscoverScreen(container, onBack = ::finish, onAdd = { startActivity(EditActivity.intent(this, it)); finish() })
                }
            }
        }
    }
}

class GuestsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val id = intent.getLongExtra("id", -1)
        setContent { PulseTheme { AppLock(container) { app.pulse.homelab.ui.actions.GuestsScreen(id, container, onBack = ::finish) } } }
    }

    companion object {
        fun intent(from: android.content.Context, id: Long) = Intent(from, GuestsActivity::class.java).putExtra("id", id)
    }
}

class ActionsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val id = intent.getLongExtra(ID, -1)
        setContent { PulseTheme { AppLock(container) { ActionsScreen(id, container, onBack = ::finish) } } }
    }

    companion object {
        private const val ID = "id"
        fun intent(from: android.content.Context, id: Long) = Intent(from, ActionsActivity::class.java).putExtra(ID, id)
    }
}

/** Opened only by the PC over adb (the manifest requires DUMP), which hands over the pairing token here. */
class PhoneBackupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val token = intent.getStringExtra("token")
        if (savedInstanceState == null && token != null && token.matches(Regex("[0-9a-f]{64}"))) {
            runCatching { container.secrets.put(app.pulse.homelab.net.PhoneLink.SECRET, token.toByteArray()) }
        }
        val approval = intent.getStringExtra("code")?.let {
            app.pulse.homelab.ui.phone.Approval(it, intent.getStringExtra("count")?.toLongOrNull() ?: 0, intent.getStringExtra("bytes")?.toLongOrNull() ?: 0)
        }
        setContent { PulseTheme { AppLock(container) { app.pulse.homelab.ui.phone.PhoneBackupScreen(container, approval) } } }
    }
}
