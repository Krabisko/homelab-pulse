package app.pulse.homelab.net

import app.pulse.homelab.KeyManager
import app.pulse.homelab.KeyRole
import app.pulse.homelab.data.Server

data class Action(val name: String, val description: String)
data class ActionResult(val output: String, val exit: Int?)

/** Runs the one-tap actions a machine's `pulse-run` offers. The phone only ever sends "list" or "run NAME". */
class Actions(private val keys: KeyManager, private val pins: HostKeyPins) {
    suspend fun list(s: Server): Result<List<Action>> = call(s, "list", 8000).map { parseList(it) }

    suspend fun run(s: Server, name: String): Result<ActionResult> {
        require(NAME.matches(name)) { "bad action name" }
        return call(s, "run $name", 70_000).map { parseRun(it) }
    }

    /** The action's file as it is on the machine, so you can read what "run" will start. */
    suspend fun show(s: Server, name: String): Result<String> {
        require(NAME.matches(name)) { "bad action name" }
        return call(s, "show $name", 8000)
    }

    private suspend fun call(s: Server, command: String, timeoutMs: Int): Result<String> =
        when (val o = Ssh.runForced(s.host, s.sshPort, s.sshUser, keys.privateKey(KeyRole.RUN), pins, command = command, timeoutMs = timeoutMs)) {
            is SshOutcome.Ok -> Result.success(o.stdout)
            is SshOutcome.Failed -> Result.failure(Exception(o.message))
            is SshOutcome.HostKeyChanged -> Result.failure(Exception("Host key changed. Reset it on the machine's edit screen if you expected that."))
        }

    companion object {
        val NAME = Regex("^[A-Za-z0-9][A-Za-z0-9._-]*$")

        /** One action per line: `name<TAB>description`; names that could not be run are skipped. */
        fun parseList(text: String): List<Action> = text.lines().mapNotNull { l ->
            val name = l.substringBefore('\t').trim()
            if (NAME.matches(name)) Action(name, l.substringAfter('\t', "").trim()) else null
        }

        /** The runner ends its output with `pulse-exit=N`; that line is cut off and read as the exit code. */
        fun parseRun(text: String): ActionResult {
            val lines = text.trimEnd().lines()
            val last = lines.lastOrNull().orEmpty()
            val code = last.removePrefix("pulse-exit=").toIntOrNull()?.takeIf { last.startsWith("pulse-exit=") }
            return ActionResult((if (code != null) lines.dropLast(1) else lines).joinToString("\n").trimEnd(), code)
        }
    }
}
