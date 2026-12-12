package app.pulse.homelab

import app.pulse.homelab.data.StatusSnapshot.Entry
import org.junit.Assert.assertEquals
import org.junit.Test

class AlertsTest {
    private fun e(id: Long, up: Boolean) = Entry("m$id", up, null, id)
    private val fails = mutableMapOf<Long, Int>()
    private val sent = mutableSetOf<Long>()
    private fun round(vararg es: Entry, alerting: Set<Long> = setOf(1), path: Boolean = true, silenced: Boolean = false) =
        decideAlerts(es.toList(), alerting, path, fails, sent, silenced).map { it.id }

    @Test fun alertsOnSecondFailureOnceThenResetsWhenUp() {
        assertEquals(emptyList<Long>(), round(e(1, false)))
        assertEquals(listOf(1L), round(e(1, false)))
        assertEquals(emptyList<Long>(), round(e(1, false))) // same outage: no repeat
        round(e(1, true))
        assertEquals(emptyList<Long>(), round(e(1, false)))
        assertEquals(listOf(1L), round(e(1, false))) // a new outage alerts again
    }

    @Test fun noPathOrNoOptInMeansNoCount() {
        repeat(3) { assertEquals(emptyList<Long>(), round(e(1, false), path = false)) }
        repeat(3) { assertEquals(emptyList<Long>(), round(e(2, false))) } // 2 is not opted in
    }

    @Test fun silencedThenStillDownAlertsRightAfterWindow() {
        repeat(3) { assertEquals(emptyList<Long>(), round(e(1, false), silenced = true)) }
        assertEquals(listOf(1L), round(e(1, false)))
    }
}
