package app.pulse.homelab.ui

import androidx.annotation.DrawableRes
import app.pulse.homelab.R
import app.pulse.homelab.data.ServerType

/** Material Symbols Rounded (vector drawables from google/material-design-icons). */
@get:DrawableRes
val ServerType.icon: Int
    get() = when (this) {
        ServerType.DESKTOP -> R.drawable.ic_desktop_windows
        ServerType.LAPTOP -> R.drawable.ic_laptop
        ServerType.PROXMOX -> R.drawable.ic_deployed_code
        ServerType.TRUENAS -> R.drawable.ic_hard_drive
        ServerType.RASPBERRY_PI -> R.drawable.ic_developer_board
        ServerType.HOME_ASSISTANT -> R.drawable.ic_home
        ServerType.MEDIA -> R.drawable.ic_movie
        ServerType.VM -> R.drawable.ic_stacks
        ServerType.CONTAINER -> R.drawable.ic_package_2
        ServerType.OPNSENSE -> R.drawable.ic_router
        ServerType.DNS -> R.drawable.ic_shield
        ServerType.OTHER -> R.drawable.ic_dns
    }
