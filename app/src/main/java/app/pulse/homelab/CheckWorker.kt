package app.pulse.homelab

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import app.pulse.homelab.data.StatusSnapshot
import kotlinx.coroutines.delay
import android.app.PendingIntent
import android.app.Notification
import kotlinx.coroutines.flow.first
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.pulse.homelab.net.NetworkInfo
import app.pulse.homelab.ui.MainActivity
import java.util.concurrent.TimeUnit

/** Every 15 min: refresh status for the widget, and warn when a machine marked "alert me" stays down. */
class CheckWorker(private val ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { ctx.container.status.checkAll() }.getOrNull() ?: return Result.retry()
        val alerting = ctx.container.db.servers().getAll().filter { it.alert }.map { it.id }.toSet()
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var entries = ctx.container.settings.lastStatus.first().entries
        val fails = entries.associate { it.id to prefs.getInt("fail_${it.id}", 0) }.toMutableMap()
        val sent = entries.map { it.id }.filter { prefs.getBoolean("sent_$it", false) }.toMutableSet()
        val toNotify = mutableListOf<StatusSnapshot.Entry>()
        // Recheck inside this run instead of waiting for the next 15 min round: an outage confirms in about a minute.
        for (round in 0 until RETRIES + 1) {
            // Not on Wi-Fi/Ethernet/VPN, or nothing at all answers: the path is broken, not the machines.
            val pathOk = NetworkInfo.hasPath(ctx) && entries.any { it.up }
            toNotify += decideAlerts(entries, alerting, pathOk, fails, sent, silenced = isSilenced(prefs))
            val pending = entries.any { it.id in alerting && !it.up && it.id !in sent }
            if (round == RETRIES || !pending || !pathOk) break
            delay(RETRY_GAP_MS)
            if (runCatching { ctx.container.status.checkAll() }.isFailure) break
            entries = ctx.container.settings.lastStatus.first().entries
        }
        prefs.edit().apply {
            entries.forEach { putInt("fail_${it.id}", fails[it.id] ?: 0); putBoolean("sent_${it.id}", it.id in sent) }
        }.apply()
        notify(toNotify)
        return Result.success()
    }

    /** One notification per machine, or a single summary when several fail together (an upstream outage). */
    private fun notify(down: List<StatusSnapshot.Entry>) {
        if (down.isEmpty() || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        // setBypassDnd only takes effect once the user allows it for this channel in system settings.
        // Android keeps a channel's importance from its first creation, so the old "down" channel (normal importance) is replaced.
        nm.deleteNotificationChannel("down")
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Machine down", NotificationManager.IMPORTANCE_HIGH).apply { setBypassDnd(true) })
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun post(id: Int, title: String, text: String) = nm.notify(id, Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_power_settings_new).setContentTitle(title).setContentText(text)
            .setContentIntent(open).setAutoCancel(true).build())
        if (down.size == 1) post(down[0].id.toInt(), "${down[0].name} is down", "No answer on $FAILS_BEFORE_ALERT checks in a row.")
        else post(0, "${down.size} machines are down", down.joinToString { it.name })
    }

    companion object {
        private const val CHANNEL = "down_alert"
        private const val PREFS = "alerts"
        private const val RETRIES = 2
        private const val RETRY_GAP_MS = 30_000L
        private const val SILENCE_KEY = "silence_until"

        fun isSilenced(prefs: SharedPreferences) = prefs.getLong(SILENCE_KEY, 0) > System.currentTimeMillis()
        fun silenceUntil(ctx: Context): Long = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(SILENCE_KEY, 0)
        fun silenceFor(ctx: Context, hours: Int) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(SILENCE_KEY, if (hours == 0) 0 else System.currentTimeMillis() + hours * 3_600_000L).apply()

        fun schedule(ctx: Context) = WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "check", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<CheckWorker>(15, TimeUnit.MINUTES).build(),
        )
    }
}
