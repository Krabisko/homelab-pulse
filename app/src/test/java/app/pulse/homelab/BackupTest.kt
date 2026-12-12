package app.pulse.homelab

import app.pulse.homelab.data.AppSettings
import app.pulse.homelab.data.BackupFile
import app.pulse.homelab.data.Server
import app.pulse.homelab.data.ServerType
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class BackupTest {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true }

    @Test fun roundTripKeepsMachinesAndSettings() {
        val f = BackupFile(
            settings = AppSettings(title = "Lab", appLock = true),
            servers = listOf(Server(id = 7, name = "Pve", host = "192.168.1.2", type = ServerType.PROXMOX, checkPort = 8006, alert = true, specs = "i9")),
        )
        assertEquals(f, json.decodeFromString<BackupFile>(json.encodeToString(f)))
    }

    @Test fun unknownKeysAndNewerFieldsAreIgnored() {
        val text = """{"version":1,"future":1,"settings":{"title":"X","zzz":2},"servers":[]}"""
        assertEquals("X", json.decodeFromString<BackupFile>(text).settings.title)
    }

    @Test fun tokenAndHistoryStayOnlyWhileTheMachineTargetIsUnchanged() {
        val a = Server(id = 1, name = "a", host = "10.0.0.4", type = ServerType.OTHER, checkPort = 80, connector = "JELLYFIN", connectorUrl = "http://10.0.0.4:8096")
        assertEquals(true, app.pulse.homelab.data.Backup.sameTarget(a, a.copy(name = "renamed")))
        assertEquals(false, app.pulse.homelab.data.Backup.sameTarget(a, a.copy(host = "10.9.9.9")))
        assertEquals(false, app.pulse.homelab.data.Backup.sameTarget(a, a.copy(connectorUrl = "http://evil:1")))
        assertEquals(false, app.pulse.homelab.data.Backup.sameTarget(a, a.copy(altHost = "10.9.9.9"))) // the away address gets the token too
        assertEquals(false, app.pulse.homelab.data.Backup.sameTarget(null, a))
    }
}
