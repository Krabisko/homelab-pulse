package app.pulse.homelab

import app.pulse.homelab.data.AppSettings
import app.pulse.homelab.data.BackupFile
import app.pulse.homelab.data.Server
import app.pulse.homelab.data.ServerType
import app.pulse.homelab.data.toLab
import app.pulse.homelab.data.withLab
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

    @Test fun versionOneFileHasNoLabsAndItsMachinesLandInLabOne() {
        val f = json.decodeFromString<BackupFile>("""{"version":1,"settings":{"title":"X"},"servers":[{"id":3,"name":"a","host":"h","type":"OTHER","checkPort":80,"webUrl":"","sortOrder":0}]}""")
        assertEquals(emptyList<app.pulse.homelab.data.Lab>(), f.labs)
        assertEquals(1L, f.servers.single().homelabId)
    }

    @Test fun labsAndMachineLabsRoundTrip() {
        val f = BackupFile(
            settings = AppSettings(multiLab = true),
            servers = listOf(Server(id = 1, name = "a", host = "h", type = ServerType.OTHER, checkPort = 80, homelabId = 2)),
            labs = listOf(app.pulse.homelab.data.Lab(id = 1, name = "Home"), app.pulse.homelab.data.Lab(id = 2, name = "Cabin", relayHost = "10.1.0.2")),
        )
        assertEquals(f, json.decodeFromString<BackupFile>(json.encodeToString(f)))
    }

    @Test fun labValuesReplaceTheTitleAndRelayFieldsAndBack() {
        val lab = app.pulse.homelab.data.Lab(id = 2, name = "Cabin", wolBroadcast = "10.1.0.255", relayHost = "10.1.0.2", relaySshPort = 2222, wakeMethod = "PROXMOX_SSH", tileServerId = 9)
        val s = AppSettings(title = "Old", relayHost = "1.1.1.1", themeMode = app.pulse.homelab.data.ThemeMode.DARK).withLab(lab)
        assertEquals("Cabin", s.title); assertEquals("10.1.0.2", s.relayHost); assertEquals(2222, s.relaySshPort)
        assertEquals(app.pulse.homelab.data.WakeMethod.PROXMOX_SSH, s.wakeMethod); assertEquals(app.pulse.homelab.data.ThemeMode.DARK, s.themeMode)
        assertEquals(lab, s.toLab(2))
    }

    @Test fun versionOneMachinesGoToTheLabInUse() {
        val a = Server(id = 1, name = "a", host = "h", type = ServerType.OTHER, checkPort = 80)
        val v1 = BackupFile(version = 1, settings = AppSettings(), servers = listOf(a))
        assertEquals(listOf(5L), app.pulse.homelab.data.Backup.placeServers(v1, 5).map { it.homelabId })
        val v2 = BackupFile(settings = AppSettings(), servers = listOf(a.copy(homelabId = 2)), labs = listOf(app.pulse.homelab.data.Lab(id = 2, name = "B")))
        assertEquals(listOf(2L), app.pulse.homelab.data.Backup.placeServers(v2, 5).map { it.homelabId })
    }

    @Test fun tokenShapesPerService() {
        assertEquals(null, app.pulse.homelab.data.Connector.PROXMOX.tokenProblem("pulse@pve!phone=0c1d-22"))
        assertEquals(true, app.pulse.homelab.data.Connector.PROXMOX.tokenProblem("pulse@pve!phone") != null)
        assertEquals(true, app.pulse.homelab.data.Connector.PROXMOX.tokenProblem("0c1d-22") != null)
        assertEquals(null, app.pulse.homelab.data.Connector.OPNSENSE.tokenProblem("AbC+/12:xYz34"))
        assertEquals(true, app.pulse.homelab.data.Connector.OPNSENSE.tokenProblem("key=AbC\nsecret=xYz") != null)
        assertEquals(true, app.pulse.homelab.data.Connector.OPNSENSE.tokenProblem("key=AbC:secret=xYz") != null)
        assertEquals(true, app.pulse.homelab.data.Connector.OPNSENSE.tokenProblem("AbCxYz") != null)
        assertEquals(null, app.pulse.homelab.data.Connector.TRUENAS.tokenProblem("1-AbCd"))
        assertEquals(null, app.pulse.homelab.data.Connector.TRUENAS.tokenProblem("12-AbCd"))
        assertEquals(true, app.pulse.homelab.data.Connector.TRUENAS.tokenProblem("AbCd") != null)
        assertEquals(null, app.pulse.homelab.data.Connector.TRUENAS.tokenProblem(""))
        assertEquals(null, app.pulse.homelab.data.Connector.JELLYFIN.tokenProblem("anything"))
    }

    @Test fun restoreKeepsLockAndActiveLabAndAppliesTheActiveLabsOwnRelay() {
        val cur = AppSettings(appLock = true, activeLabId = 2, multiLab = false)
        val labA = app.pulse.homelab.data.Lab(id = 2, name = "Cabin", relayHost = "10.1.0.2")
        val v2 = BackupFile(settings = AppSettings(appLock = false, activeLabId = 1, relayHost = "192.168.1.2", themeMode = app.pulse.homelab.data.ThemeMode.DARK),
            servers = emptyList(), labs = listOf(app.pulse.homelab.data.Lab(id = 1, name = "Home"), labA))
        val r = app.pulse.homelab.data.Backup.restoredSettings(v2, cur.copy(phoneBackup = true), labA)
        assertEquals(true, r.phoneBackup) // a restored file never switches the add-on off or on
        assertEquals(true, r.appLock); assertEquals(2L, r.activeLabId); assertEquals(true, r.multiLab) // two labs in the file
        assertEquals("10.1.0.2", r.relayHost); assertEquals("Cabin", r.title)
        assertEquals(app.pulse.homelab.data.ThemeMode.DARK, r.themeMode)
        // A version 1 file has no labs: its relay settings land in the lab in use.
        val v1 = BackupFile(version = 1, settings = AppSettings(relayHost = "192.168.1.2", title = "Old"), servers = emptyList())
        val r1 = app.pulse.homelab.data.Backup.restoredSettings(v1, cur, labA)
        assertEquals("192.168.1.2", r1.relayHost); assertEquals("Old", r1.title); assertEquals(false, r1.multiLab)
    }
}
