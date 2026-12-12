package app.pulse.homelab

import app.pulse.homelab.data.StatusSnapshot

const val FAILS_BEFORE_ALERT = 2

/**
 * One round of the "machine down" rule. Updates [fails] and [sent] and returns the machines to notify now.
 * A machine alerts after [FAILS_BEFORE_ALERT] failed rounds in a row, once per outage. When the phone has
 * no path to the network ([pathOk] false) nothing counts, so being away from home never raises an alert.
 * While [silenced] failures still count but nothing is marked sent, so a machine still down when the
 * silence ends alerts on the next round.
 */
fun decideAlerts(
    entries: List<StatusSnapshot.Entry>, alerting: Set<Long>, pathOk: Boolean,
    fails: MutableMap<Long, Int>, sent: MutableSet<Long>, silenced: Boolean = false,
): List<StatusSnapshot.Entry> {
    val notify = mutableListOf<StatusSnapshot.Entry>()
    for (e in entries) {
        if (e.id !in alerting) continue
        if (e.up) { fails[e.id] = 0; sent.remove(e.id); continue }
        if (!pathOk) continue
        val n = (fails[e.id] ?: 0) + 1
        fails[e.id] = n
        if (n >= FAILS_BEFORE_ALERT && !silenced && sent.add(e.id)) notify += e
    }
    return notify
}
