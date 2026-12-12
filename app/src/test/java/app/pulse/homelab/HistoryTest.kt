package app.pulse.homelab

import app.pulse.homelab.data.Check
import app.pulse.homelab.data.History
import app.pulse.homelab.data.Incident
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HistoryTest {
    private fun c(at: Long, up: Boolean) = Check(serverId = 1, at = at, up = up)

    @Test fun uptimeCountsSamplesInWindow() {
        val rows = listOf(c(0, false), c(10, true), c(20, true), c(30, false))
        assertEquals(50.0, History.uptimePct(rows, 0)!!, 0.0)
        assertEquals(100.0 * 2 / 3, History.uptimePct(rows, 10)!!, 1e-9)
        assertNull(History.uptimePct(rows, 100))
    }

    @Test fun incidentsRunFromFirstDownToNextUp() {
        val rows = listOf(c(0, true), c(10, false), c(20, false), c(30, true), c(40, false))
        assertEquals(listOf(Incident(10, 30), Incident(40, null)), History.incidents(rows))
        assertEquals(emptyList<Incident>(), History.incidents(listOf(c(0, true), c(5, true))))
    }
}
