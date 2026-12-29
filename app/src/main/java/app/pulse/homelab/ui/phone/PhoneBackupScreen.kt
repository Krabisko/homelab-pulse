@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.pulse.homelab.ui.phone

import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.SystemClock
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.state.ToggleableState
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

/** A delete the PC wants confirmed. */
data class Approval(val code: String, val count: Long, val bytes: Long)

private fun savedToken(c: AppContainer) = runCatching { c.secrets.get(PhoneLink.SECRET)?.decodeToString() }.getOrNull()

/**
 * Fingerprint or screen lock before a delete. Unlike the app lock this fails closed: no screen lock, no delete.
 */
private fun confirmDelete(context: android.content.Context, a: Approval, onResult: (Boolean) -> Unit) {
    if (context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure != true) return onResult(false)
    BiometricPrompt.Builder(context)
        .setTitle("Delete ${a.count} files from this phone?")
        .setSubtitle("${Formatter.formatShortFileSize(context, a.bytes)}. This cannot be undone. The PC copies stay.")
        .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL).build()
        .authenticate(CancellationSignal(), context.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult(true)
            override fun onAuthenticationError(code: Int, msg: CharSequence) = onResult(false)
        })
}

private fun left(secs: Long) = if (secs >= 60) "about ${(secs + 59) / 60} min left" else "about $secs s left"

@Composable
private fun History(runs: List<PhoneLink.Run>) {
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("History", style = MaterialTheme.typography.titleMedium)
        runs.forEach { r ->
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.padding(16.dp)) {
                    val date = DateUtils.formatDateTime(context, r.at_ms, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH)
                    Text(if (r.result == "done") date else "$date · ${r.result}", style = MaterialTheme.typography.titleSmall)
                    val failed = if (r.failed > 0) ", ${r.failed} failed" else ""
                    Text("${r.copied} files, ${Formatter.formatShortFileSize(context, r.bytes)}$failed", style = MaterialTheme.typography.bodyMedium)
                    val verified = when {
                        r.verified == null -> "Not verified"
                        r.unverified == 0L -> "Verified"
                        else -> "${r.unverified} files not verified"
                    }
                    val deleted = if (r.deleted > 0) " · ${r.deleted} deleted from phone" else ""
                    Text(verified + deleted, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Back up, check, delete or restore. The PC does the work, so it carries on if this screen closes. */
@Composable
fun PhoneBackupScreen(c: AppContainer, approval: Approval? = null) {
    val context = LocalContext.current
    var token by remember { mutableStateOf(savedToken(c)) }
    var status by remember { mutableStateOf<PhoneLink.Status?>(null) }
    var speed by remember { mutableStateOf(0L) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var folder by rememberSaveable { mutableStateOf("") }
    var rows by remember { mutableStateOf(emptyList<PhoneLink.Row>()) }
    var history by remember { mutableStateOf(emptyList<PhoneLink.Run>()) }
    var askedCode by rememberSaveable { mutableStateOf("") } // each approval is shown once
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    fun show(next: PhoneLink.Status?) {
        status = next
        next?.rows?.let { rows = it }
        next?.history?.let { history = it }
    }
    fun send(cmd: String, path: String = "", code: String = "") {
        val t = token ?: return
        scope.launch { show(PhoneLink.send(t, cmd, path, code)) }
    }

    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            token = savedToken(c) // the PC may have just paired
            val t = token ?: return@repeatOnLifecycle
            val meter = SpeedMeter()
            while (true) {
                val next = if (choosing && status?.listing?.isNotEmpty() == true) PhoneLink.send(t, "browse", folder) else PhoneLink.send(t, "status")
                show(next)
                speed = if (next?.state == "copying" || next?.state == "verifying") meter.add(SystemClock.elapsedRealtime(), next.bytes_done) else 0
                delay(1000)
            }
        }
    }
    if (approval != null && approval.code != askedCode) LaunchedEffect(approval) {
        askedCode = approval.code
        choosing = false
        confirmDelete(context, approval) { ok -> if (ok) send("approve", code = approval.code) }
    }

    val s = status
    val running = s?.running == true
    Surface(Modifier.fillMaxSize(), color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground) {
        if (choosing && !running && s != null && s.listing.isNotEmpty()) {
            val deleting = s.listing == "delete"
            val up = { folder = folder.trimEnd('/').substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }; send("browse", folder) }
            BackHandler { if (folder.isEmpty()) choosing = false else up() }
            Column(Modifier.safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(shapes = ButtonDefaults.shapes(), onClick = { if (folder.isEmpty()) choosing = false else up() }) { Text("Back") }
                    Text(folder.ifEmpty { if (deleting) "Delete from phone" else "Copy to phone" }, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                }
                LazyColumn(Modifier.weight(1f)) {
                    items(rows, key = { it.path }) { r ->
                        Row(Modifier.fillMaxWidth().clickable { if (r.dir) { folder = r.path; rows = emptyList(); send("browse", r.path) } else send("toggle", r.path) }, verticalAlignment = Alignment.CenterVertically) {
                            TriStateCheckbox(
                                state = when (r.picked) { 0L -> ToggleableState.Off; r.files -> ToggleableState.On; else -> ToggleableState.Indeterminate },
                                onClick = { send("toggle", r.path) },
                            )
                            Column(Modifier.padding(vertical = 8.dp)) {
                                Text(if (r.dir) "${r.name}/" else r.name, style = MaterialTheme.typography.bodyLarge)
                                val size = Formatter.formatShortFileSize(context, r.bytes)
                                Text(if (r.dir) "${r.files} files, $size" else size, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                Button(
                    shapes = ButtonDefaults.shapes(), enabled = s.selected_files > 0, modifier = Modifier.fillMaxWidth(),
                    colors = if (deleting) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError) else ButtonDefaults.buttonColors(),
                    onClick = { send(if (deleting) "delete" else "restore"); choosing = false },
                ) { Text("${if (deleting) "Delete" else "Copy"} ${s.selected_files} files, ${Formatter.formatShortFileSize(context, s.selected_bytes)}") }
            }
        } else Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Phone backup", style = MaterialTheme.typography.headlineMedium)
            if (s != null && running) Box(contentAlignment = Alignment.Center) {
                if (s.state != "scanning" && s.bytes_total > 0) {
                    val progress by animateFloatAsState(
                        (s.bytes_done.toFloat() / s.bytes_total).coerceIn(0f, 1f),
                        WavyProgressIndicatorDefaults.ProgressAnimationSpec, label = "backup",
                    )
                    // Always wavy: the default flattens the line below 10 % and above 95 %.
                    CircularWavyProgressIndicator(progress = { progress }, modifier = Modifier.size(200.dp), amplitude = { 1f })
                } else CircularWavyProgressIndicator(Modifier.size(200.dp))
                LoadingIndicator(Modifier.size(120.dp))
            }
            val of = if (s == null) "" else "%,d of %,d files".format(s.files_done, s.files_total)
            val text = when {
                token == null || s?.error?.isNotEmpty() == true -> "Press Open on phone once in Pulse on your PC."
                s == null -> "Plug into your PC and check that Pulse Desktop's service is running."
                s.state == "scanning" -> "Looking through the files…"
                s.state == "copying" -> "Backing up: $of"
                s.state == "verifying" -> "Checking: $of"
                s.state == "deleting" -> "Deleting: $of"
                s.state == "restoring" -> "Copying to the phone: $of"
                s.message.isNotEmpty() -> s.message
                else -> "Ready"
            }
            Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            if (running && s != null) {
                val parts = listOfNotNull(
                    if (speed > 0) "${Formatter.formatShortFileSize(context, speed)}/s" else null,
                    if (s.eta_secs > 0) left(s.eta_secs) else null,
                )
                if (parts.isNotEmpty()) Text(parts.joinToString(" · "), style = MaterialTheme.typography.titleMedium)
            }
            if (token != null && s != null && s.error.isEmpty()) {
                if (running) OutlinedButton(shapes = ButtonDefaults.shapes(), onClick = { send("stop") }) { Text("Stop") }
                else {
                    val finished = s.state == "done" && s.task == "backup"
                    if (finished) Text("Backup finished. Check that every file arrived?", textAlign = TextAlign.Center)
                    if (s.listing.isNotEmpty()) Button(shapes = ButtonDefaults.shapes(), onClick = { folder = ""; rows = emptyList(); choosing = true; send("browse") }) {
                        Text(if (s.listing == "delete") "Choose files to delete…" else "Choose files to copy…")
                    }
                    if (finished) {
                        Button(shapes = ButtonDefaults.shapes(), onClick = { send("verify") }) { Text("Verify files") }
                        // Only verified files can be deleted, so this starts with the check.
                        FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = { send("verify") }) { Text("Delete backed-up files…") }
                    }
                    FilledTonalButton(shapes = ButtonDefaults.shapes(), onClick = { send("start") }) { Text("Back up now") }
                    if (!finished) OutlinedButton(shapes = ButtonDefaults.shapes(), onClick = { send("verify") }) { Text("Verify backup") }
                    OutlinedButton(shapes = ButtonDefaults.shapes(), onClick = { send("restore_list") }) { Text("Copy from PC to phone…") }
                }
            }
            if (!running && history.isNotEmpty()) History(history)
        }
    }
}
