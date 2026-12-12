package app.pulse.homelab

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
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
    private const val RUN_COMMAND = "com.termux.permission.RUN_COMMAND"

    /** A leading "-" would be read by ssh as an option, so the user name is checked. */
    fun validUser(s: String) = USER.matches(s)

    /**
     * Opens a session as far as the phone allows and returns a message for the user, or null when
     * a terminal app took over. Order: Termux one-tap (needs its F-Droid or GitHub build), any app that
     * opens ssh:// links, then Termux with the command copied to paste (works with the Play build).
     */
    fun open(context: Context, s: Server): String? {
        if (!validUser(s.termUser)) return "Set a valid terminal user first"
        val command = "ssh -p ${s.sshPort} ${s.termUser}@${s.host}"
        val termux = installed(context, TERMUX)
        val declared = runCatching { context.packageManager.getPermissionInfo(RUN_COMMAND, 0) }.isSuccess
        val granted = context.checkSelfPermission(RUN_COMMAND) == PackageManager.PERMISSION_GRANTED
        if (termux && declared && granted) {
            val i = Intent("com.termux.RUN_COMMAND").setClassName(TERMUX, "com.termux.app.RunCommandService")
                .putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/ssh")
                .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-p", s.sshPort.toString(), "${s.termUser}@${s.host}"))
                .putExtra("com.termux.RUN_COMMAND_BACKGROUND", false)
                .putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
            if (runCatching { context.startService(i) }.isSuccess) return null
        }
        if (viaLink(context, s)) return null
        if (termux) {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ssh", command))
            context.packageManager.getLaunchIntentForPackage(TERMUX)?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return "Command copied: paste it in Termux." + if (declared) " For one tap, set allow-external-apps = true in ~/.termux/termux.properties and allow \"Run commands in Termux environment\" for Pulse." else ""
        }
        return "Install Termux or an SSH app such as ConnectBot."
    }

    private fun viaLink(context: Context, s: Server): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("ssh://${s.termUser}@${s.host}:${s.sshPort}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) { false }

    private fun installed(context: Context, pkg: String) = runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess
}
