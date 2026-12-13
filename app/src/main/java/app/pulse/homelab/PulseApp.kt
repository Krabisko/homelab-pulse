package app.pulse.homelab

import android.app.Application
import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.SupervisorJob
import app.pulse.homelab.data.AppDb
import app.pulse.homelab.data.SecretStore
import app.pulse.homelab.data.SettingsRepository
import app.pulse.homelab.net.HostKeyPins
import app.pulse.homelab.net.NetworkInfo

class PulseApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        app.pulse.homelab.net.TlsPins.init(this)
        CheckWorker.schedule(this)
    }
}

/** Hand-wired dependencies shared by the activity, widget and tile. */
class AppContainer(context: Context) {
    /** For work that must finish after a screen closes (saving settings on the way out). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db: AppDb = Room.databaseBuilder(context, AppDb::class.java, "pulse.db").addMigrations(app.pulse.homelab.data.MIGRATION_8_9).build()
    val settings = SettingsRepository(context, db.labs())
    val secrets = SecretStore(context)
    val network = NetworkInfo(context)
    val pins: HostKeyPins = PrefsHostKeyPins(context)
    val keys = KeyManager(context, secrets)
    val pc = PcController(settings, keys, pins, network)
    val actions = app.pulse.homelab.net.Actions(keys, pins)
    val status = StatusChecker(context, db.servers(), settings, keys, pins)

    /** The machines of the lab being shown and checked; the others are on networks this phone may not be on. */
    suspend fun labServers() = db.servers().getLab(settings.current().activeLabId)

    suspend fun addLab(name: String): Long = db.labs().upsert(app.pulse.homelab.data.Lab(name = name.trim().ifBlank { "Homelab" }.take(30)))

    /** Removes a lab with its machines, their tokens and history. The last lab cannot go; if the active one goes, another becomes active. */
    suspend fun deleteLab(id: Long) {
        val all = db.labs().getAll()
        if (all.size < 2) return
        if (settings.current().activeLabId == id) settings.setActiveLab(all.first { it.id != id }.id)
        db.servers().getLab(id).forEach { s -> secrets.delete("svc_${s.id}"); db.checks().deleteFor(s.id); db.servers().delete(s) }
        db.labs().delete(id)
    }

    /** Pause blocking on every Pi-hole machine at once for [seconds], or resume when null. Returns "ok" or the errors. */
    suspend fun pausePihole(seconds: Int?): String = kotlinx.coroutines.withContext(Dispatchers.IO) {
        kotlinx.coroutines.coroutineScope {
            labServers().filter { it.connector == app.pulse.homelab.data.Connector.PIHOLE.name }.map { s ->
                async { app.pulse.homelab.net.Services.piholePause(s, runCatching { secrets.get("svc_${s.id}")?.decodeToString() }.getOrNull().orEmpty(), seconds) }
            }.awaitAll().filter { it != "ok" }.joinToString("\n").ifBlank { "ok" }
        }
    }
}

val Context.container: AppContainer get() = (applicationContext as PulseApp).container

private class PrefsHostKeyPins(context: Context) : HostKeyPins {
    private val prefs = context.getSharedPreferences("host_pins", Context.MODE_PRIVATE)
    override fun get(hostPort: String): String? = prefs.getString(hostPort, null)
    override fun put(hostPort: String, keyBase64: String) {
        prefs.edit().putString(hostPort, keyBase64).apply()
    }
    fun clear(hostPort: String) = prefs.edit().remove(hostPort).apply()
}

fun AppContainer.resetHostKey(host: String, port: Int) {
    (pins as PrefsHostKeyPins).clear("$host:$port")
}
