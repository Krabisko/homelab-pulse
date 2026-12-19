package app.pulse.homelab

import app.pulse.homelab.data.Server
import app.pulse.homelab.data.SettingsRepository
import app.pulse.homelab.net.HostKeyPins
import app.pulse.homelab.net.NetworkInfo
import app.pulse.homelab.net.Reach
import app.pulse.homelab.net.Reachability
import app.pulse.homelab.net.Ssh
import app.pulse.homelab.net.SshOutcome
import app.pulse.homelab.net.WakeOnLan
import app.pulse.homelab.net.WakeRoute
import kotlinx.coroutines.delay

/** Result shown to the user after a wake or suspend action. */
data class ActionResult(val ok: Boolean, val message: String)

class PcController(
    private val settings: SettingsRepository,
    private val keys: KeyManager,
    private val pins: HostKeyPins,
    private val network: NetworkInfo,
) {
    /** @param only force a single route (used by the edit screen's test button). */
    suspend fun wake(server: Server, only: WakeRoute? = null): ActionResult {
        val s = settings.current()
        val mac = WakeOnLan.parseMac(server.mac) ?: return ActionResult(false, "Set ${server.name}'s MAC address first")
        val macText = WakeOnLan.formatMac(mac)
        val routes = only?.let(::listOf) ?: WakeOnLan.routes(s.wakeMethod, network.onLan(), s.relayConfigured)
        val errors = mutableListOf<String>()
        for (route in routes) {
            when (route) {
                WakeRoute.DIRECT -> {
                    val targets = buildList {
                        s.wolBroadcast.takeIf { it.isNotBlank() }?.let(::add)
                        network.subnetBroadcast()?.let(::add)
                        add("255.255.255.255")
                    }
                    val r = runCatching { WakeOnLan.sendDirect(mac, targets, s.wolPort) }
                    if (r.isSuccess) return ActionResult(true, "Magic packet sent to ${server.name}")
                    errors += "Broadcast: ${r.exceptionOrNull()?.message}"
                }
                WakeRoute.RELAY -> {
                    if (!s.relayConfigured) { errors += "Wake relay not set up"; continue }
                    when (val o = Ssh.runForced(
                        s.relayHost, s.relaySshPort, s.relaySshUser,
                        keys.privateKey(KeyRole.WAKE), pins, command = macText,
                    )) {
                        is SshOutcome.Ok -> return relayResult(o.stdout, macText, server.name)
                        is SshOutcome.Failed -> errors += "Relay: ${o.message}"
                        is SshOutcome.HostKeyChanged -> return ActionResult(
                            false, "Relay host key changed (${o.fingerprint}). Refused. Reset it in Settings if expected.",
                        )
                    }
                }
            }
        }
        return ActionResult(false, errors.joinToString("\n").ifBlank { "Wake failed" })
    }

    /** Asks the machine to suspend, then waits for it to stop answering. */
    suspend fun suspend(server: Server, waitForSleep: Boolean = true): ActionResult {
        if (!server.canSuspend) return ActionResult(false, "Set ${server.name}'s MAC and SSH user first")
        return when (val o = Ssh.runForced(
            server.host, server.sshPort, server.sshUser,
            keys.privateKey(KeyRole.SUSPEND), pins, dropAllowed = true,
        )) {
            is SshOutcome.Failed -> ActionResult(false, "Suspend failed: ${o.message}")
            is SshOutcome.HostKeyChanged -> ActionResult(
                false, "${server.name} host key changed (${o.fingerprint}). Refused. Reset it on its edit screen if expected.",
            )
            is SshOutcome.Ok -> {
                if (!waitForSleep) return ActionResult(true, "Suspend sent to ${server.name}")
                repeat(15) {
                    delay(2000)
                    if (Reachability.check(server.host, server.sshPort, 1500) is Reach.Down) {
                        return ActionResult(true, "${server.name} is suspended")
                    }
                }
                ActionResult(true, "Suspend sent, but ${server.name} still answers")
            }
        }
    }

    /** Locks the desktop, or logs it out (unsaved work is lost). [command] is "lock" or "logout". */
    suspend fun session(server: Server, command: String): ActionResult {
        if (!server.canControlSession) return ActionResult(false, "Set ${server.name}'s SSH user first")
        return when (val o = Ssh.runForced(
            server.host, server.sshPort, server.sshUser,
            keys.privateKey(KeyRole.SESSION), pins, command = command,
        )) {
            is SshOutcome.Failed -> ActionResult(false, "${server.name}: ${o.message}. If this PC was set up before, run the PC setup script again.")
            is SshOutcome.HostKeyChanged -> ActionResult(
                false, "${server.name} host key changed (${o.fingerprint}). Refused. Reset it on its edit screen if expected.",
            )
            is SshOutcome.Ok -> sessionResult(o.stdout, command, server.name)
        }
    }

    companion object {
        /** An authorized_keys line that runs something else would exit 0 too, so require the wrapper's answer. */
        fun sessionResult(stdout: String, command: String, name: String): ActionResult =
            if (stdout.lineSequence().any { it.trim() == "pulse-session ok $command" }) {
                ActionResult(true, if (command == "lock") "Locked $name" else "Logged out of $name")
            } else {
                ActionResult(false, "$name did not confirm: run the PC setup script again (Setup and help)")
            }

        /**
         * The relay wrapper prints `pulse-wake ok <MAC>`. An old fixed-MAC relay line prints
         * nothing and wakes whatever MAC it was set up with, so silence is not success.
         */
        fun relayResult(stdout: String, mac: String, name: String): ActionResult =
            if (stdout.lineSequence().any { it.trim() == "pulse-wake ok $mac" }) {
                ActionResult(true, "The relay sent the wake packet to $name")
            } else {
                ActionResult(false, "The relay is outdated: run the relay setup script again (Setup and help)")
            }
    }
}
