package app.pulse.homelab.tile

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import app.pulse.homelab.R
import app.pulse.homelab.container
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Quick Settings tile: pauses ad blocking on every Pi-hole for 5 minutes. */
class PiholeTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onStartListening() {
        qsTile?.apply { icon = Icon.createWithResource(this@PiholeTileService, R.drawable.ic_power_settings_new); state = Tile.STATE_INACTIVE; subtitle = "5 min"; updateTile() }
    }

    override fun onClick() {
        scope.launch {
            val r = container.pausePihole(300)
            Toast.makeText(this@PiholeTileService, if (r == "ok") "Blocking paused for 5 min" else r, Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
