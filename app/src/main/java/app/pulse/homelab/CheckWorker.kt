package app.pulse.homelab

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
        val entries = ctx.container.settings.lastStatus.first().entries
        val alerting = ctx.container.db.servers().getAll().filter { it.alert }.map { it.id }.toSet()
        val prefs = ctx.getSharedPreferences("alerts", Context.MODE_PRIVATE)
        val fails = entries.associate { it.id to prefs.getInt("fail_${it.id}", 0) }.toMutableMap()
        val sent = entries.map { it.id }.filter { prefs.getBoolean("sent_$it", false) }.toMutableSet()
        // Not on Wi-Fi/Ethernet/VPN, or nothing at all answers: the path is broken, not the machines.
        val pathOk = NetworkInfo.hasPath(ctx) && entries.any { it.up }
        val toNotify = decideAlerts(entries, alerting, pathOk, fails, sent)
        prefs.edit().apply {
            entries.forEach { putInt("fail_${it.id}", fails[it.id] ?: 0); putBoolean("sent_${it.id}", it.id in sent) }
        }.apply()
        toNotify.forEach { notify(it.id.toInt(), it.name) }
        return Result.success()
    }

    private fun notify(id: Int, name: String) {
        if (ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Machine down", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(id, Notification.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_power_settings_new)
            .setContentTitle("$name is down").setContentText("No answer on $FAILS_BEFORE_ALERT checks in a row.")
            .setContentIntent(open).setAutoCancel(true).build())
    }

    companion object {
        private const val CHANNEL = "down"

        fun schedule(ctx: Context) = WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "check", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<CheckWorker>(15, TimeUnit.MINUTES).build(),
        )
    }
}
