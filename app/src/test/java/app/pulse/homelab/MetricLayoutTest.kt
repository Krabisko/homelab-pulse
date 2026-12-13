package app.pulse.homelab

import app.pulse.homelab.data.MetricId
import app.pulse.homelab.data.MetricId.*
import app.pulse.homelab.ui.dashboard.cpuArcs
import app.pulse.homelab.ui.dashboard.memoryArcs
import app.pulse.homelab.ui.dashboard.moveMetric
import app.pulse.homelab.ui.dashboard.normalizedOrder
import app.pulse.homelab.ui.dashboard.visibleMetrics
import org.junit.Assert.assertEquals
import org.junit.Test

class MetricLayoutTest {
    @Test fun missingMetricsAreAppendedAndDuplicatesDropped() {
        assertEquals(listOf(UPLOAD, CPU, MEMORY, HOTTEST, RESPONSE, DOWNLOAD), normalizedOrder(listOf(UPLOAD, CPU, UPLOAD)))
    }

    @Test fun hiddenMetricsAreNotVisible() {
        assertEquals(listOf(CPU, HOTTEST, RESPONSE, DOWNLOAD, UPLOAD), visibleMetrics(MetricId.entries, setOf(MEMORY)))
    }

    @Test fun moveSwapsWithTheVisibleNeighbourAndHiddenKeepTheirSlot() {
        val order = listOf(CPU, MEMORY, HOTTEST, RESPONSE, DOWNLOAD, UPLOAD)
        // MEMORY hidden: moving HOTTEST earlier swaps it with CPU, MEMORY stays between them in the saved order.
        assertEquals(listOf(HOTTEST, MEMORY, CPU, RESPONSE, DOWNLOAD, UPLOAD), moveMetric(order, setOf(MEMORY), HOTTEST, -1))
        assertEquals(order, moveMetric(order, emptySet(), CPU, -1))
        assertEquals(order, moveMetric(order, emptySet(), UPLOAD, +1))
    }

    @Test fun memoryArcsRunOnAndScaleToTheCombinedTotal() {
        val a = memoryArcs(listOf(25L, 15L), 100L)
        assertEquals(0f, a[0].start, 1e-6f); assertEquals(0.25f, a[0].sweep, 1e-6f)
        assertEquals(0.25f, a[1].start, 1e-6f); assertEquals(0.15f, a[1].sweep, 1e-6f)
        assertEquals(0f, memoryArcs(listOf(5L), 0L)[0].sweep, 0f)
    }

    @Test fun cpuSlotsFillByPercent() {
        val a = cpuArcs(listOf(100.0, 50.0), gap = 0f)
        assertEquals(0.5f, a[0].sweep, 1e-6f)
        assertEquals(0.5f, a[1].start, 1e-6f); assertEquals(0.25f, a[1].sweep, 1e-6f)
    }
}
