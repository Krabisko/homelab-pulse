package app.pulse.homelab.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class WakeMethod(val label: String) {
    AUTO("Auto"),
    DIRECT("Direct broadcast"),
    PROXMOX_SSH("Via Proxmox SSH"),
}

data class AppSettings(
    val refreshSeconds: Int = 30,
    // Desktop PC
    val pcName: String = "Desktop",
    val pcHost: String = "",
    val pcMac: String = "",
    val pcBroadcast: String = "",
    val pcWolPort: Int = 9,
    val pcSshUser: String = "pulsesleep",
    val pcSshPort: Int = 22,
    // Proxmox wake relay
    val relayHost: String = "",
    val relaySshUser: String = "pulsewake",
    val relaySshPort: Int = 22,
    val relayNic: String = "vmbr0",
    val wakeMethod: WakeMethod = WakeMethod.AUTO,
) {
    val pcConfigured get() = pcMac.isNotBlank()
    val canSuspend get() = pcHost.isNotBlank() && pcSshUser.isNotBlank()
    val relayConfigured get() = relayHost.isNotBlank() && relaySshUser.isNotBlank()
}

private val Context.dataStore by preferencesDataStore("settings")

private object K {
    val refresh = intPreferencesKey("refresh_s")
    val pcName = stringPreferencesKey("pc_name")
    val pcHost = stringPreferencesKey("pc_host")
    val pcMac = stringPreferencesKey("pc_mac")
    val pcBroadcast = stringPreferencesKey("pc_bcast")
    val pcWolPort = intPreferencesKey("pc_wol_port")
    val pcSshUser = stringPreferencesKey("pc_ssh_user")
    val pcSshPort = intPreferencesKey("pc_ssh_port")
    val relayHost = stringPreferencesKey("relay_host")
    val relaySshUser = stringPreferencesKey("relay_user")
    val relaySshPort = intPreferencesKey("relay_port")
    val relayNic = stringPreferencesKey("relay_nic")
    val wakeMethod = stringPreferencesKey("wake_method")
    val lastStatus = stringPreferencesKey("last_status")
}

/** Last check result per server, kept so the widget can draw without running checks itself. */
@Serializable
data class StatusSnapshot(
    val checkedAtMillis: Long = 0,
    val entries: List<Entry> = emptyList(),
) {
    @Serializable
    data class Entry(val name: String, val up: Boolean, val latencyMs: Long? = null, val isPc: Boolean = false)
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
            p[K.pcName] = s.pcName
            p[K.pcHost] = s.pcHost
            p[K.pcMac] = s.pcMac
            p[K.pcBroadcast] = s.pcBroadcast
            p[K.pcWolPort] = s.pcWolPort
            p[K.pcSshUser] = s.pcSshUser
            p[K.pcSshPort] = s.pcSshPort
            p[K.relayHost] = s.relayHost
            p[K.relaySshUser] = s.relaySshUser
            p[K.relaySshPort] = s.relaySshPort
            p[K.relayNic] = s.relayNic
            p[K.wakeMethod] = s.wakeMethod.name
        }
    }

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            refreshSeconds = this[K.refresh] ?: d.refreshSeconds,
            pcName = this[K.pcName] ?: d.pcName,
            pcHost = this[K.pcHost] ?: d.pcHost,
            pcMac = this[K.pcMac] ?: d.pcMac,
            pcBroadcast = this[K.pcBroadcast] ?: d.pcBroadcast,
            pcWolPort = this[K.pcWolPort] ?: d.pcWolPort,
            pcSshUser = this[K.pcSshUser] ?: d.pcSshUser,
            pcSshPort = this[K.pcSshPort] ?: d.pcSshPort,
            relayHost = this[K.relayHost] ?: d.relayHost,
            relaySshUser = this[K.relaySshUser] ?: d.relaySshUser,
            relaySshPort = this[K.relaySshPort] ?: d.relaySshPort,
            relayNic = this[K.relayNic] ?: d.relayNic,
            wakeMethod = this[K.wakeMethod]?.let { n -> WakeMethod.entries.firstOrNull { it.name == n } }
                ?: d.wakeMethod,
        )
    }
}
