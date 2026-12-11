package app.pulse.homelab

import app.pulse.homelab.data.Category
import app.pulse.homelab.data.Server
import app.pulse.homelab.data.ServerType
import app.pulse.homelab.ui.dashboard.byCategory
import app.pulse.homelab.ui.dashboard.hostTree
import app.pulse.homelab.ui.dashboard.reorder
import org.junit.Assert.assertEquals
import org.junit.Test

class GroupingTest {
    private fun s(id: Long, type: ServerType, parent: Long? = null, mac: String = "") =
        Server(id = id, name = "s$id", host = "h", type = type, checkPort = 22, parentId = parent, mac = mac)

    @Test fun categoriesSkipComputersAndKeepOrder() {
        val list = listOf(s(1, ServerType.OPNSENSE), s(2, ServerType.DESKTOP), s(3, ServerType.PROXMOX),
            s(4, ServerType.OTHER, mac = "AA:BB:CC:DD:EE:FF"))
        assertEquals(listOf(Category.SERVER to listOf(3L), Category.NETWORK to listOf(1L)),
            byCategory(list).map { (c, l) -> c to l.map { it.id } })
    }

    @Test fun treeNestsOneLevel() {
        val list = listOf(s(1, ServerType.PROXMOX), s(2, ServerType.OPNSENSE, 1), s(3, ServerType.VM, 2))
        // 3 runs on 2, which is nested itself, so 3 shows at the top level.
        assertEquals(mapOf(1L to listOf(2L), 3L to emptyList<Long>()),
            hostTree(list).associate { it.host.id to it.children.map(Server::id) })
    }

    @Test fun cyclesSelfAndMissingParentsStayVisible() {
        val list = listOf(s(1, ServerType.VM, 2), s(2, ServerType.VM, 1), s(3, ServerType.VM, 3), s(4, ServerType.VM, 99),
            s(5, ServerType.VM, 6), s(6, ServerType.DESKTOP))
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), hostTree(list).map { it.host.id })
    }

    @Test fun reorderSwapsWithTheNeighbourAmongSiblings() {
        val all = listOf(s(1, ServerType.PROXMOX), s(2, ServerType.OPNSENSE), s(3, ServerType.TRUENAS), s(4, ServerType.VM))
            .mapIndexed { n, x -> x.copy(sortOrder = n) }
        // Siblings 1, 3, 4 (say the servers group): move 4 earlier, past 3 only.
        val changed = reorder(all, all[3], listOf(all[0], all[2], all[3]), -1)
        assertEquals(mapOf(4L to 2, 3L to 3), changed.associate { it.id to it.sortOrder })
        assertEquals(emptyList<Server>(), reorder(all, all[0], all, -1)) // already first
        // Ties (everything at sortOrder 0, as after the update) get numbered too.
        val ties = all.map { it.copy(sortOrder = 0) }
        // New order 2, 1, 3, 4: machine 2 keeps 0, the rest are renumbered.
        assertEquals(mapOf(1L to 1, 3L to 2, 4L to 3), reorder(ties, ties[1], ties, -1).associate { it.id to it.sortOrder })
    }
}
