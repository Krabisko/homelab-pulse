@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.pulse.homelab.ui.phone

import android.os.SystemClock
import android.text.format.Formatter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.pulse.homelab.AppContainer
import app.pulse.homelab.net.PhoneLink
import app.pulse.homelab.net.SpeedMeter
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun savedToken(c: AppContainer) = runCatching { c.secrets.get(PhoneLink.SECRET)?.decodeToString() }.getOrNull()

/** A button and the progress. The PC does the copying, so it carries on if this screen closes. */
@Composable
fun PhoneBackupScreen(c: AppContainer) {
    var token by remember { mutableStateOf(savedToken(c)) }
    var status by remember { mutableStateOf<PhoneLink.Status?>(null) }
    var speed by remember { mutableStateOf(0L) }
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            token = savedToken(c) // the PC may have just paired
            val t = token ?: return@repeatOnLifecycle
            val meter = SpeedMeter()
            while (true) {
                val next = PhoneLink.send(t, "status")
                status = next
                speed = if (next?.state == "copying") meter.add(SystemClock.elapsedRealtime(), next.bytes_done) else 0
                delay(1000)
            }
        }
    }
    val s = status
    val running = s?.state == "scanning" || s?.state == "copying"
    val text = when {
        token == null || s?.error?.isNotEmpty() == true -> "Press Open on phone once in Pulse on your PC."
        s == null -> "Plug into your PC and check that Pulse Desktop's service is running."
        s.state == "scanning" -> "Looking for new and changed files…"
        s.state == "copying" -> "%,d of %,d files".format(s.files_done, s.files_total)
        s.message.isNotEmpty() -> s.message
        else -> "Ready"
    }
    Surface(Modifier.fillMaxSize(), color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground) {
        Column(
            Modifier.safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Phone backup", style = MaterialTheme.typography.headlineMedium)
            if (running) Box(contentAlignment = Alignment.Center) {
                if (s?.state == "copying" && s.bytes_total > 0) {
                    val progress by animateFloatAsState(
                        (s.bytes_done.toFloat() / s.bytes_total).coerceIn(0f, 1f),
                        WavyProgressIndicatorDefaults.ProgressAnimationSpec, label = "backup",
                    )
                    // Always wavy: the default flattens the line below 10 % and above 95 %.
                    CircularWavyProgressIndicator(progress = { progress }, modifier = Modifier.size(200.dp), amplitude = { 1f })
                } else CircularWavyProgressIndicator(Modifier.size(200.dp))
                LoadingIndicator(Modifier.size(120.dp))
            }
            Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            if (s?.state == "copying") Text("${Formatter.formatShortFileSize(LocalContext.current, speed)}/s", style = MaterialTheme.typography.titleMedium)
            val t = token
            if (t != null && s != null && s.error.isEmpty()) {
                if (running) OutlinedButton(shapes = ButtonDefaults.shapes(), onClick = { scope.launch { status = PhoneLink.send(t, "stop") } }) { Text("Stop") }
                else Button(shapes = ButtonDefaults.shapes(), onClick = { scope.launch { status = PhoneLink.send(t, "start") } }) { Text("Back up now") }
            }
        }
    }
}
