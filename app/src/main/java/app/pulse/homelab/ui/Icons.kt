package app.pulse.homelab.ui

import androidx.annotation.DrawableRes
import app.pulse.homelab.R
import app.pulse.homelab.data.ServerType

/** Material Symbols Rounded (vector drawables from google/material-design-icons). */
@get:DrawableRes
val ServerType.icon: Int
    get() = when (this) {
        ServerType.PROXMOX -> R.drawable.ic_deployed_code
        ServerType.OPNSENSE -> R.drawable.ic_router
        ServerType.TRUENAS -> R.drawable.ic_hard_drive
        ServerType.OTHER -> R.drawable.ic_dns
    }
