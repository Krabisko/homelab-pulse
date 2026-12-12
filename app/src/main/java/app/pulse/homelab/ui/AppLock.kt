package app.pulse.homelab.ui

import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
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
        val prompt = BiometricPrompt.Builder(context).setTitle("Unlock Homelab Pulse")
            .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL).build()
        prompt.authenticate(CancellationSignal(), context.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                LockState.lastActive = SystemClock.elapsedRealtime(); open = true
            }
            override fun onAuthenticationError(code: Int, msg: CharSequence) {
                // No screen lock or sensor set up on the phone: do not lock the owner out of their own app.
                if (code in NO_LOCK_AVAILABLE) { LockState.lastActive = SystemClock.elapsedRealtime(); open = true } else failed = true
            }
        })
    }
    Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text("Locked")
        if (failed) Button(onClick = { attempt++ }, modifier = Modifier.padding(top = 16.dp)) { Text("Unlock") }
    }
}

private val NO_LOCK_AVAILABLE = setOf(
    BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS, BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT,
    BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE, BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL,
)
