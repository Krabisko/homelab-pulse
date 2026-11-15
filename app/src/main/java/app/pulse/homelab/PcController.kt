package app.pulse.homelab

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
    /** @param only force a single route (used by the Settings test button). */
    suspend fun wake(only: WakeRoute? = null): ActionResult {
        val s = settings.current()
        val mac = WakeOnLan.parseMac(s.pcMac) ?: return ActionResult(false, "Set the PC's MAC address in Settings")
        val routes = only?.let(::listOf) ?: WakeOnLan.routes(s.wakeMethod, network.onLan(), s.relayConfigured)
        val errors = mutableListOf<String>()
        for (route in routes) {
            when (route) {
                WakeRoute.DIRECT -> {
                    val targets = buildList {
                        s.pcBroadcast.takeIf { it.isNotBlank() }?.let(::add)
                        network.subnetBroadcast()?.let(::add)
                        add("255.255.255.255")
                    }
                    val r = runCatching { WakeOnLan.sendDirect(mac, targets, s.pcWolPort) }
                    if (r.isSuccess) return ActionResult(true, "Magic packet sent to ${s.pcName}")
                    errors += "Broadcast: ${r.exceptionOrNull()?.message}"
                }
                WakeRoute.RELAY -> {
                    if (!s.relayConfigured) { errors += "Proxmox relay not set up"; continue }
                    when (val o = Ssh.runForced(
                        s.relayHost, s.relaySshPort, s.relaySshUser,
                        keys.privateKey(KeyRole.WAKE), pins,
                    )) {
                        SshOutcome.Ok -> return ActionResult(true, "Proxmox sent the wake packet to ${s.pcName}")
                        is SshOutcome.Failed -> errors += "Proxmox: ${o.message}"
                        is SshOutcome.HostKeyChanged -> return ActionResult(
                            false, "Proxmox host key changed (${o.fingerprint}). Refused. Reset it in Settings if expected.",
                        )
                    }
                }
            }
        }
        return ActionResult(false, errors.joinToString("\n").ifBlank { "Wake failed" })
    }

    /** Asks the PC to suspend, then waits for it to stop answering. */
    suspend fun suspend(waitForSleep: Boolean = true): ActionResult {
        val s = settings.current()
        if (!s.canSuspend) return ActionResult(false, "Set the PC's address and SSH user in Settings")
        return when (val o = Ssh.runForced(
            s.pcHost, s.pcSshPort, s.pcSshUser,
            keys.privateKey(KeyRole.SUSPEND), pins, dropAllowed = true,
        )) {
            is SshOutcome.Failed -> ActionResult(false, "Suspend failed: ${o.message}")
            is SshOutcome.HostKeyChanged -> ActionResult(
                false, "PC host key changed (${o.fingerprint}). Refused. Reset it in Settings if expected.",
            )
            SshOutcome.Ok -> {
                if (!waitForSleep) return ActionResult(true, "Suspend sent to ${s.pcName}")
                repeat(15) {
                    delay(2000)
                    if (Reachability.check(s.pcHost, s.pcSshPort, 1500) is Reach.Down) {
                        return ActionResult(true, "${s.pcName} is suspended")
                    }
                }
                ActionResult(true, "Suspend sent, but ${s.pcName} still answers")
            }
        }
    }
}
