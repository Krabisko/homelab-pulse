package app.pulse.homelab

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import app.pulse.homelab.data.Server

/**
 * "Open terminal" hands the login to another app, so Pulse needs no interactive key of its own
 * (its keys stay limited to one command each). Termux first, then any app that opens ssh:// links.
 */
object Terminal {
    private val USER = Regex("^[A-Za-z0-9_][A-Za-z0-9._-]{0,31}$")
    private const val TERMUX = "com.termux"

    /** A leading "-" would be read by ssh as an option, so the user name is checked. */
    fun validUser(s: String) = USER.matches(s)

    /** Returns a message to show when nothing could be opened, or null when a terminal app took over. */
    fun open(context: Context, s: Server): String? {
        if (!validUser(s.termUser)) return "Set a valid terminal user first"
        val target = "${s.termUser}@${s.host}"
        if (installed(context, TERMUX)) {
            val denied = context.checkSelfPermission("com.termux.permission.RUN_COMMAND") != PackageManager.PERMISSION_GRANTED
            if (!denied) {
                val i = Intent("com.termux.RUN_COMMAND").setClassName(TERMUX, "com.termux.app.RunCommandService")
                    .putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/ssh")
                    .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-p", s.sshPort.toString(), target))
                    .putExtra("com.termux.RUN_COMMAND_BACKGROUND", false)
                    .putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
                val ok = runCatching { context.startService(i) }.isSuccess
                if (ok) return null
            }
            // fall through to ssh:// if another SSH app exists, else explain Termux's two switches
            if (!viaLink(context, s)) return "In Termux set allow-external-apps = true in ~/.termux/termux.properties, and allow \"Run commands in Termux environment\" for Pulse in Android's app permissions."
            return null
        }
        return if (viaLink(context, s)) null else "Install Termux (F-Droid or GitHub build) or an SSH app such as ConnectBot."
    }

    private fun viaLink(context: Context, s: Server): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("ssh://${s.termUser}@${s.host}:${s.sshPort}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) { false }

    private fun installed(context: Context, pkg: String) = runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess
}
