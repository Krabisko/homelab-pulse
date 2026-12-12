package app.pulse.homelab.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Machines and settings as JSON. SSH keys, API tokens and pinned host keys stay on the phone. */
@Serializable
data class BackupFile(val version: Int = 1, val settings: AppSettings, val servers: List<Server>)

object Backup {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; prettyPrint = true; encodeDefaults = true }

    suspend fun export(db: ServerDao, settings: SettingsRepository): String =
        json.encodeToString(BackupFile(settings = settings.current(), servers = db.getAll()))

    /** Machines are matched by id: same id is overwritten, others are kept. Returns the machine count. */
    suspend fun import(text: String, db: ServerDao, settings: SettingsRepository): Int {
        val f = json.decodeFromString<BackupFile>(text)
        require(f.version == 1) { "Unsupported backup version ${f.version}" }
        db.upsertAll(f.servers)
        settings.save(f.settings)
        return f.servers.size
    }
}
