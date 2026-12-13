package app.pulse.homelab.ui.dashboard

import app.pulse.homelab.data.MetricId

/** The saved order with any metric it lacks appended, so a metric added in an update still shows. */
fun normalizedOrder(order: List<MetricId>): List<MetricId> = order.distinct() + MetricId.entries.filter { it !in order }

fun visibleMetrics(order: List<MetricId>, hidden: Set<MetricId>): List<MetricId> = normalizedOrder(order).filter { it !in hidden }

/** Swaps [id] with the visible neighbour [delta] places away (-1 earlier, +1 later); hidden metrics keep their slots. */
fun moveMetric(order: List<MetricId>, hidden: Set<MetricId>, id: MetricId, delta: Int): List<MetricId> {
    val full = normalizedOrder(order)
    val vis = full.filter { it !in hidden }
    val i = vis.indexOf(id); val j = i + delta
    if (i < 0 || j !in vis.indices) return full
    val a = full.indexOf(vis[i]); val b = full.indexOf(vis[j])
    return full.toMutableList().also { it[a] = vis[j]; it[b] = vis[i] }
}

/** A donut segment as fractions of a full turn, starting at the top. */
data class Arc(val start: Float, val sweep: Float)

/** One arc per machine, each as long as its share of the combined total memory; they run on from each other. */
fun memoryArcs(used: List<Long>, total: Long): List<Arc> {
    if (total <= 0) return used.map { Arc(0f, 0f) }
    var at = 0f
    return used.map { u -> Arc(at, u.toFloat() / total).also { at += it.sweep } }
}

/** The ring cut into [n] equal slots with a small gap; slot i is filled to pct[i] percent. */
fun cpuArcs(pct: List<Double>, gap: Float = 0.02f): List<Arc> {
    val n = pct.size
    return pct.mapIndexed { i, p -> Arc(i.toFloat() / n, ((1f / n) - gap) * (p.coerceIn(0.0, 100.0) / 100).toFloat()) }
}

/** The empty track behind [cpuArcs]: the same slots, full length. */
fun cpuSlots(n: Int, gap: Float = 0.02f): List<Arc> = List(n) { Arc(it.toFloat() / n, (1f / n) - gap) }
