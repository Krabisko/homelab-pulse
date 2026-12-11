package app.pulse.homelab.ui.dashboard

import app.pulse.homelab.data.Category
import app.pulse.homelab.data.Server

/** Wakeable machines and anything typed as a computer get the big card with Wake/Suspend. */
val Server.isComputer get() = canWake || type.category == Category.COMPUTER

/** Tiles layout: non-computers by category, in the category's order; empty groups left out. */
fun byCategory(servers: List<Server>): List<Pair<Category, List<Server>>> =
    servers.filterNot { it.isComputer }.groupBy { it.type.category }
        .let { g -> Category.entries.mapNotNull { c -> g[c]?.let { c to it } } }

/**
 * Moves [item] one place earlier (-1) or later (+1) among [siblings], the machines shown next to
 * it. Both layouts read one global order, so this swaps the two machines' places in it and
 * renumbers everything. Returns only the rows whose sortOrder changed.
 */
fun reorder(all: List<Server>, item: Server, siblings: List<Server>, delta: Int): List<Server> {
    val i = siblings.indexOfFirst { it.id == item.id }
    val other = siblings.getOrNull(i + delta) ?: return emptyList()
    val order = all.toMutableList()
    val a = order.indexOfFirst { it.id == item.id }
    val b = order.indexOfFirst { it.id == other.id }
    if (a < 0 || b < 0) return emptyList()
    order[a] = other; order[b] = item
    return order.mapIndexedNotNull { n, s -> s.copy(sortOrder = n).takeIf { s.sortOrder != n } }
}

data class HostNode(val host: Server, val children: List<Server>)

/**
 * Tree layout, one level deep. A machine nests under its "Runs on" host only when that host
 * is itself top-level, so cycles and deeper chains fall back to the top instead of vanishing.
 */
fun hostTree(servers: List<Server>): List<HostNode> {
    val others = servers.filterNot { it.isComputer }
    val byId = others.associateBy { it.id }
    fun topLevel(s: Server) = s.parentId?.let(byId::get)?.takeIf { it.id != s.id } == null
    fun nestedUnder(s: Server): Server? =
        s.parentId?.let(byId::get)?.takeIf { it.id != s.id && topLevel(it) }
    val roots = others.filter { nestedUnder(it) == null }
    return roots.map { r -> HostNode(r, others.filter { nestedUnder(it)?.id == r.id }) }
}
