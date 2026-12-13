package app.pulse.homelab.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class ThemeMode(val label: String) { AUTO("Auto"), LIGHT("Light"), DARK("Dark") }

/** A tile in the dashboard's top block. Order and hidden ones are in [AppSettings]. */
enum class MetricId(val label: String) { CPU("CPU"), MEMORY("Memory"), HOTTEST("Hottest"), RESPONSE("Response"), DOWNLOAD("Download"), UPLOAD("Upload") }

enum class DashboardLayout(val label: String) { TILES("Tiles"), TREE("Host tree") }

enum class WakeMethod(val label: String) {
    AUTO("Auto"),
    DIRECT("Direct broadcast"),
    PROXMOX_SSH("Via Proxmox SSH"),
}

@Serializable
data class AppSettings(
    /** Dashboard and widget title. */
    val title: String = "Homelab",
    val refreshSeconds: Int = 30,
    // Wake-on-LAN broadcast, shared by every machine
    val wolBroadcast: String = "",
    val wolPort: Int = 9,
    // Proxmox wake relay
    val relayHost: String = "",
    val relaySshUser: String = "pulsewake",
    val relaySshPort: Int = 22,
    val relayNic: String = "vmbr0",
    val wakeMethod: WakeMethod = WakeMethod.AUTO,
    /** Machine the Quick Settings tile wakes; 0 means the first wakeable one. */
    val tileServerId: Long = 0,
    val layout: DashboardLayout = DashboardLayout.TILES,
    /** Ask for fingerprint or screen lock when the app opens. */
    val appLock: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.AUTO,
    /** Deep black backgrounds in dark mode, for OLED screens. */
    val oled: Boolean = false,
    /** Hardware summary line on the dashboard cards. */
    val showSpecs: Boolean = true,
    /** Metric tiles at the top of the dashboard, in order, minus [metricHidden]. */
    val metricOrder: List<MetricId> = MetricId.entries,
    val metricHidden: Set<MetricId> = emptySet(),
) {
    val relayConfigured get() = relayHost.isNotBlank() && relaySshUser.isNotBlank()
}

private val Context.dataStore by preferencesDataStore("settings")

private object K {
    val refresh = intPreferencesKey("refresh_s")
    val title = stringPreferencesKey("title")
    val wolBroadcast = stringPreferencesKey("pc_bcast")
    val wolPort = intPreferencesKey("pc_wol_port")
    val tileServer = longPreferencesKey("tile_server")
    val layout = stringPreferencesKey("layout")
    val relayHost = stringPreferencesKey("relay_host")
    val relaySshUser = stringPreferencesKey("relay_user")
    val relaySshPort = intPreferencesKey("relay_port")
    val relayNic = stringPreferencesKey("relay_nic")
    val wakeMethod = stringPreferencesKey("wake_method")
    val lastStatus = stringPreferencesKey("last_status")
    val appLock = booleanPreferencesKey("app_lock")
    val themeMode = stringPreferencesKey("theme_mode")
    val oled = booleanPreferencesKey("oled")
    val showSpecs = booleanPreferencesKey("show_specs")
    val metricOrder = stringPreferencesKey("metric_order")
    val metricHidden = stringPreferencesKey("metric_hidden")
}

/** Last check result per server, kept so the widget can draw without running checks itself. */
@Serializable
data class StatusSnapshot(
    val checkedAtMillis: Long = 0,
    val entries: List<Entry> = emptyList(),
) {
    @Serializable
    data class Entry(
        val name: String,
        val up: Boolean,
        val latencyMs: Long? = null,
        val id: Long = 0,
        val canWake: Boolean = false,
        val canSuspend: Boolean = false,
    )
}

class SettingsRepository(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }

    val settings: Flow<AppSettings> = context.dataStore.data.map { it.toSettings() }
    suspend fun current(): AppSettings = settings.first()

    val lastStatus: Flow<StatusSnapshot> = context.dataStore.data.map { p ->
        p[K.lastStatus]?.let { runCatching { json.decodeFromString<StatusSnapshot>(it) }.getOrNull() }
            ?: StatusSnapshot()
    }

    suspend fun saveStatus(snapshot: StatusSnapshot) {
        context.dataStore.edit { it[K.lastStatus] = json.encodeToString(snapshot) }
    }

    suspend fun save(s: AppSettings) {
        context.dataStore.edit { p ->
            p[K.refresh] = s.refreshSeconds
            p[K.title] = s.title
            p[K.wolBroadcast] = s.wolBroadcast
            p[K.wolPort] = s.wolPort
            p[K.tileServer] = s.tileServerId
            p[K.layout] = s.layout.name
            p[K.relayHost] = s.relayHost
            p[K.relaySshUser] = s.relaySshUser
            p[K.relaySshPort] = s.relaySshPort
            p[K.relayNic] = s.relayNic
            p[K.wakeMethod] = s.wakeMethod.name
            p[K.appLock] = s.appLock
            p[K.themeMode] = s.themeMode.name
            p[K.oled] = s.oled
            p[K.showSpecs] = s.showSpecs
            p[K.metricOrder] = s.metricOrder.joinToString(",") { it.name }
            p[K.metricHidden] = s.metricHidden.joinToString(",") { it.name }
        }
    }

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            title = this[K.title]?.takeIf { it.isNotBlank() } ?: d.title,
            refreshSeconds = this[K.refresh] ?: d.refreshSeconds,
            wolBroadcast = this[K.wolBroadcast] ?: d.wolBroadcast,
            wolPort = this[K.wolPort] ?: d.wolPort,
            tileServerId = this[K.tileServer] ?: d.tileServerId,
            layout = this[K.layout]?.let { n -> DashboardLayout.entries.firstOrNull { it.name == n } } ?: d.layout,
            relayHost = this[K.relayHost] ?: d.relayHost,
            relaySshUser = this[K.relaySshUser] ?: d.relaySshUser,
            relaySshPort = this[K.relaySshPort] ?: d.relaySshPort,
            relayNic = this[K.relayNic] ?: d.relayNic,
            wakeMethod = this[K.wakeMethod]?.let { n -> WakeMethod.entries.firstOrNull { it.name == n } }
                ?: d.wakeMethod,
            appLock = this[K.appLock] ?: d.appLock,
            themeMode = this[K.themeMode]?.let { n -> ThemeMode.entries.firstOrNull { it.name == n } } ?: d.themeMode,
            oled = this[K.oled] ?: d.oled,
            showSpecs = this[K.showSpecs] ?: d.showSpecs,
            metricOrder = this[K.metricOrder]?.let(::metricList) ?: d.metricOrder,
            metricHidden = this[K.metricHidden]?.let(::metricList)?.toSet() ?: d.metricHidden,
        )
    }
}

/** Unknown names are dropped, so an id removed in a later version cannot break loading. */
private fun metricList(s: String) = s.split(',').mapNotNull { n -> MetricId.entries.firstOrNull { it.name == n } }
