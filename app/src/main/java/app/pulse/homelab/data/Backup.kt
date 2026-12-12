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

    /** True when [new] still points at the same hosts (home and away address) and service as [old], so its token and history still belong to it. */
    fun sameTarget(old: Server?, new: Server) = old != null && old.host == new.host && old.altHost == new.altHost && old.connector == new.connector && old.connectorUrl == new.connectorUrl

    fun parse(text: String): BackupFile = json.decodeFromString<BackupFile>(text).also { require(it.version == 1) { "Unsupported backup version ${it.version}" } }

    /**
     * Machines are matched by id: same id is overwritten, others are kept. Tokens and history belong to an id, so
     * where the row now points somewhere else (another host or service) they are dropped, not handed to a different machine.
     */
    suspend fun import(f: BackupFile, db: ServerDao, checks: CheckDao, secrets: SecretStore, settings: SettingsRepository): Int {
        for (s in f.servers) {
            val old = db.get(s.id)
            if (!sameTarget(old, s)) { secrets.delete("svc_${s.id}"); checks.deleteFor(s.id) }
        }
        db.upsertAll(f.servers)
        // A restore must not switch the app lock on or off.
        settings.save(f.settings.copy(appLock = settings.current().appLock))
        return f.servers.size
    }
}
