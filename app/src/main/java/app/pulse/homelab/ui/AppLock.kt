package app.pulse.homelab.ui

import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import app.pulse.homelab.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.pulse.homelab.AppContainer
import app.pulse.homelab.data.AppSettings

/** Shared by every screen, so moving between them does not ask again. */
private object LockState {
    var lastActive = 0L // elapsedRealtime of the last time a screen was visible; 0 = locked
    const val GRACE_MS = 30_000L
    fun unlocked() = lastActive != 0L && SystemClock.elapsedRealtime() - lastActive < GRACE_MS
}

/** Shows [content] only after fingerprint or screen lock, when the setting is on. Locks again after 30 s away. */
@Composable
fun AppLock(c: AppContainer, content: @Composable () -> Unit) {
    val context = LocalContext.current
    var settings by remember { mutableStateOf<AppSettings?>(null) }
    var open by remember { mutableStateOf(LockState.unlocked()) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }

    LaunchedEffect(Unit) { settings = c.settings.current() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (open) LockState.lastActive = SystemClock.elapsedRealtime() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { if (!LockState.unlocked()) open = false }

    val lockOn = settings?.appLock
    // Recents would otherwise keep a screenshot of the dashboard while the lock is on.
    val window = androidx.activity.compose.LocalActivity.current?.window
    LaunchedEffect(lockOn) {
        if (lockOn == true) window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }
    if (lockOn == null) return // settings not read yet: draw nothing rather than flash the content
    if (!lockOn || open) { content(); return }

    LaunchedEffect(attempt) {
        failed = false
        authenticate(context, "Unlock Homelab Pulse") { ok ->
            if (ok) { LockState.lastActive = SystemClock.elapsedRealtime(); open = true } else failed = true
        }
    }
    LockScreen(failed) { attempt++ }
}

/**
 * Fingerprint or screen lock, then [onResult]. A phone with no screen lock or sensor counts as success:
 * nobody should be locked out of their own app, or stopped from changing its lock.
 */
fun authenticate(context: android.content.Context, title: String, onResult: (Boolean) -> Unit) {
    val prompt = BiometricPrompt.Builder(context).setTitle(title)
        .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL).build()
    prompt.authenticate(CancellationSignal(), context.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult(true)
        override fun onAuthenticationError(code: Int, msg: CharSequence) = onResult(code in NO_LOCK_AVAILABLE)
    })
}

/** What shows while the app is locked: the app's mark, what to do, and an Unlock button that asks again. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LockScreen(failed: Boolean, onUnlock: () -> Unit) {
    // A slow turn keeps the screen from looking frozen while the system prompt is up.
    val turn by androidx.compose.animation.core.rememberInfiniteTransition(label = "lock").animateFloat(
        0f, 360f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(24_000, easing = androidx.compose.animation.core.LinearEasing)), label = "turn",
    )
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            androidx.compose.foundation.layout.Box(Modifier.size(136.dp), contentAlignment = Alignment.Center) {
                Surface(
                    shape = MaterialShapes.Cookie9Sided.toShape(),
                    color = if (failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxSize().rotate(turn),
                ) {}
                Icon(
                    painterResource(R.drawable.ic_shield), null, Modifier.size(56.dp),
                    tint = if (failed) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Spacer(Modifier.height(32.dp))
            Text("Homelab Pulse", style = MaterialTheme.typography.headlineMedium)
            Text("Locked", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                if (failed) "That did not work. Try again." else "Use your fingerprint or screen lock to open it.",
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
            Button(onClick = onUnlock, shapes = ButtonDefaults.shapes(), modifier = Modifier.padding(top = 32.dp).height(56.dp)) {
                Icon(painterResource(R.drawable.ic_key), null, Modifier.size(20.dp))
                Text("Unlock", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

private val NO_LOCK_AVAILABLE = setOf(
    BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS, BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT,
    BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE, BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL,
)
