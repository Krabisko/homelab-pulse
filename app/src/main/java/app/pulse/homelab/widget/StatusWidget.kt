package app.pulse.homelab.widget

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.pulse.homelab.R
import app.pulse.homelab.container
import app.pulse.homelab.data.StatusSnapshot
import app.pulse.homelab.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class StatusWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StatusWidget()
}

class StatusWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val c = context.container
        // Fresh widget: nothing has polled yet, so fill it once instead of showing an empty list.
        if (c.settings.lastStatus.first().checkedAtMillis == 0L) runCatching { c.status.checkAll() }
        provideContent {
            val snap by c.settings.lastStatus.collectAsState(StatusSnapshot())
            val title by c.settings.settings.collectAsState(null)
            GlanceTheme { Content(snap, title?.title ?: "Homelab") }
        }
    }
}

// Same greens as the app's status colours; "down" follows the theme's error colour, like in the app.
private val UP = androidx.glance.color.ColorProvider(day = Color(0xFF1B6D33), night = Color(0xFF7DDC8F))

@Composable
private fun Content(snap: StatusSnapshot, title: String) {
    val servers = snap.entries
    Column(
        GlanceModifier.fillMaxSize().background(GlanceTheme.colors.widgetBackground).cornerRadius(24.dp).padding(12.dp),
    ) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(GlanceModifier.defaultWeight().clickable(actionStartActivity<MainActivity>())) {
                Text(
                    title, maxLines = 1,
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium),
                )
                Text(
                    if (snap.checkedAtMillis == 0L) "Tap ↻ to check" else "${servers.count { it.up }} of ${servers.size} up · ${ago(snap.checkedAtMillis)}",
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
                )
            }
            Icon(R.drawable.ic_refresh, "Refresh", actionRunCallback<RefreshAction>())
        }
        Spacer(GlanceModifier.height(8.dp))
        LazyColumn(GlanceModifier.defaultWeight()) {
            items(servers) { e -> Entry(e) }
        }
    }
}

@Composable
private fun Entry(e: StatusSnapshot.Entry) {
    Row(GlanceModifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(e.up)
        Spacer(GlanceModifier.width(8.dp))
        Text(e.name, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp), modifier = GlanceModifier.defaultWeight())
        Text(
            if (e.up) "${e.latencyMs ?: 0} ms" else "down",
            style = TextStyle(color = if (e.up) GlanceTheme.colors.onSurfaceVariant else GlanceTheme.colors.error, fontSize = 12.sp),
        )
        if (e.canWake) {
            Spacer(GlanceModifier.width(8.dp))
            if (e.up && e.canSuspend) {
                Icon(R.drawable.ic_bedtime, "Suspend ${e.name}", actionRunCallback<PcAction>(actionParametersOf(PcAction.ID to e.id, PcAction.KIND to "suspend")))
            } else if (!e.up) {
                Icon(R.drawable.ic_power_settings_new, "Wake ${e.name}", actionRunCallback<PcAction>(actionParametersOf(PcAction.ID to e.id, PcAction.KIND to "wake")))
            }
        }
    }
}

@Composable
private fun Dot(up: Boolean) {
    Box(GlanceModifier.size(10.dp).cornerRadius(5.dp).background(if (up) UP else GlanceTheme.colors.error)) {}
}

@Composable
private fun Icon(res: Int, description: String, onClick: androidx.glance.action.Action) {
    Box(
        GlanceModifier.size(40.dp).cornerRadius(20.dp).background(GlanceTheme.colors.primaryContainer).clickable(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            ImageProvider(res), contentDescription = description,
            colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimaryContainer),
            modifier = GlanceModifier.size(22.dp),
        )
    }
}

private fun ago(t: Long): String {
    val m = (System.currentTimeMillis() - t) / 60_000
    return when {
        m < 1 -> "just now"
        m < 60 -> "${m}m ago"
        else -> "${m / 60}h ago"
    }
}

class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        runCatching { context.container.status.checkAll() }
    }
}

class PcAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val c = context.container
        val server = parameters[ID]?.let { c.db.servers().get(it) } ?: return
        val msg = runCatching {
            when (parameters[KIND]) {
                "suspend" -> c.pc.suspend(c.status.route(server), waitForSleep = false)
                else -> c.pc.wake(server)
            }.message
        }.getOrElse { it.message ?: "Failed" }
        withContext(Dispatchers.Main) { Toast.makeText(context, msg, Toast.LENGTH_LONG).show() }
        runCatching { c.status.checkAll() }
    }

    companion object {
        val KIND = ActionParameters.Key<String>("kind")
        val ID = ActionParameters.Key<Long>("id")
    }
}
