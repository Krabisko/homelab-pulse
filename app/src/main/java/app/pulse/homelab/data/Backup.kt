package app.pulse.homelab.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Machines and settings as JSON. SSH keys, API tokens and pinned host keys stay on the phone. */
@Serializable
/** Version 1 has no labs: all its machines belong to lab 1. */
data class BackupFile(val version: Int = 2, val settings: AppSettings, val servers: List<Server>, val labs: List<Lab> = emptyList())

object Backup {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; prettyPrint = true; encodeDefaults = true }

    suspend fun export(db: ServerDao, labs: LabDao, settings: SettingsRepository): String =
        json.encodeToString(BackupFile(settings = settings.current(), servers = db.getAll(), labs = labs.getAll()))

    /**
     * What the settings become after a restore. App lock and the active lab stay as they are. A version 2 file carries its own
     * labs, so its settings copy (which holds the relay of the lab that was active when it was made) must not overwrite this lab's.
     */
    fun restoredSettings(f: BackupFile, cur: AppSettings, activeLab: Lab?): AppSettings {
        val restored = f.settings.copy(appLock = cur.appLock, phoneBackup = cur.phoneBackup, activeLabId = cur.activeLabId, multiLab = cur.multiLab || f.settings.multiLab || f.labs.size > 1)
        return if (f.version >= 2 && activeLab != null) restored.withLab(activeLab) else restored
    }

    /** A file without labs (version 1) has no say about them: its machines go to the lab in use, which may no longer be lab 1. */
    fun placeServers(f: BackupFile, activeLabId: Long): List<Server> =
        if (f.labs.isEmpty()) f.servers.map { it.copy(homelabId = activeLabId) } else f.servers

    /** True when [new] still points at the same hosts (home and away address) and service as [old], so its token and history still belong to it. */
    fun sameTarget(old: Server?, new: Server) = old != null && old.host == new.host && old.altHost == new.altHost && old.connector == new.connector && old.connectorUrl == new.connectorUrl

    fun parse(text: String): BackupFile = json.decodeFromString<BackupFile>(text).also { require(it.version in 1..2) { "Unsupported backup version ${it.version}" } }

    /**
     * Machines are matched by id: same id is overwritten, others are kept. Tokens and history belong to an id, so
     * where the row now points somewhere else (another host or service) they are dropped, not handed to a different machine.
     */
    suspend fun import(f: BackupFile, db: ServerDao, labs: LabDao, checks: CheckDao, secrets: SecretStore, settings: SettingsRepository): Int {
        for (s in f.servers) {
            val old = db.get(s.id)
            if (!sameTarget(old, s)) { secrets.delete("svc_${s.id}"); checks.deleteFor(s.id) }
        }
        labs.upsertAll(f.labs)
        val cur = settings.current()
        db.upsertAll(placeServers(f, cur.activeLabId))
        // A restore must not switch the app lock on or off, nor move you to another lab. A version 2 file's lab values
        // are in its labs; its settings copy holds the lab that was active when it was made, so it must not overwrite this one's.
        settings.save(restoredSettings(f, cur, labs.get(cur.activeLabId)))
        return f.servers.size
    }
}
