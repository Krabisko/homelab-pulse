package app.pulse.homelab.tile

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import app.pulse.homelab.R
import app.pulse.homelab.container
import app.pulse.homelab.data.Server
import app.pulse.homelab.net.Reach
import app.pulse.homelab.net.Reachability
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Quick Settings tile: shows whether the PC is on, and wakes it on tap. Long-press opens the app. */
class WakeTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onStartListening() {
        scope.launch { refreshState() }
    }

    override fun onClick() {
        val tile = qsTile ?: return
        if (tile.state == Tile.STATE_ACTIVE) {
            Toast.makeText(this, "Already on", Toast.LENGTH_SHORT).show()
            return
        }
        tile.subtitle = "Waking…"
        tile.updateTile()
        scope.launch {
            val target = target() ?: return@launch
            val r = container.pc.wake(target)
            Toast.makeText(this@WakeTileService, r.message, Toast.LENGTH_SHORT).show()
            qsTile?.apply { subtitle = if (r.ok) "Sent" else "Failed"; updateTile() }
        }
    }

    /** The machine picked in Settings, or the first one with a MAC. */
    private suspend fun target(): Server? {
        val wakeable = container.db.servers().getAll().filter { it.canWake }
        val id = container.settings.current().tileServerId
        return wakeable.firstOrNull { it.id == id } ?: wakeable.firstOrNull()
    }

    private suspend fun refreshState() {
        val tile = qsTile ?: return
        tile.icon = Icon.createWithResource(this, R.drawable.ic_power_settings_new)
        val pc = target()
        if (pc == null) {
            tile.label = getString(R.string.tile_label)
            tile.state = Tile.STATE_UNAVAILABLE
            tile.subtitle = "Not set up"
            tile.updateTile()
            return
        }
        tile.label = pc.name
        val up = Reachability.check(pc.host, pc.checkPort, 1200) is Reach.Up
        tile.state = if (up) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = if (up) "On" else "Tap to wake"
        tile.updateTile()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
