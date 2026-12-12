package app.pulse.homelab

import android.app.Application
import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
        CheckWorker.schedule(this)
    }
}

/** Hand-wired dependencies shared by the activity, widget and tile. */
class AppContainer(context: Context) {
    /** For work that must finish after a screen closes (saving settings on the way out). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db: AppDb = Room.databaseBuilder(context, AppDb::class.java, "pulse.db").build()
    val settings = SettingsRepository(context)
    val secrets = SecretStore(context)
    val network = NetworkInfo(context)
    val pins: HostKeyPins = PrefsHostKeyPins(context)
    val keys = KeyManager(context, secrets)
    val pc = PcController(settings, keys, pins, network)
    val actions = app.pulse.homelab.net.Actions(keys, pins)
    val status = StatusChecker(context, db.servers(), settings, keys, pins)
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
