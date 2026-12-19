package app.pulse.homelab.setup

/**
 * Builds the paste-in setup scripts from the templates in assets/. Every value written into
 * a script is checked first: the script runs as root, so nothing free-form may reach it.
 */
object SetupScripts {
    private val USER = Regex("^[a-z_][a-z0-9_-]{0,31}$")
    private val NIC = Regex("^[A-Za-z0-9._-]{1,15}$")
    private val KEY = Regex("^ssh-ed25519 [A-Za-z0-9+/=]+ [a-z-]+$")

    fun validUser(s: String) = USER.matches(s)
    fun validNic(s: String) = NIC.matches(s)
    fun validKey(s: String) = KEY.matches(s)

    /** @param read loads an asset by name. Null when a value fails its check. */
    fun pc(read: (String) -> String, user: String, suspendKey: String, statsKey: String, sessionKey: String): String? {
        if (!validUser(user) || !validKey(suspendKey) || !validKey(statsKey) || !validKey(sessionKey)) return null
        return read("setup-pc.sh")
            .replace("@SESSION_SCRIPT@", read("pulse-session.sh").trimEnd())
            .replace("@SESSION_KEY@", sessionKey)
            .replace("@STATS_SCRIPT@", read("pulse-stats.sh").trimEnd())
            .replace("@USER@", user)
            .replace("@SUSPEND_KEY@", suspendKey)
            .replace("@STATS_KEY@", statsKey)
    }

    fun relay(read: (String) -> String, user: String, nic: String, wakeKey: String, statsKey: String): String? {
        if (!validUser(user) || !validNic(nic) || !validKey(wakeKey) || !validKey(statsKey)) return null
        return read("setup-relay.sh")
            .replace("@WAKE_SCRIPT@", read("pulse-wake.sh").trimEnd().replace("@NIC@", nic))
            .replace("@STATS_SCRIPT@", read("pulse-stats.sh").trimEnd())
            .replace("@USER@", user)
            .replace("@WAKE_KEY@", wakeKey)
            .replace("@STATS_KEY@", statsKey)
    }

    fun actions(read: (String) -> String, user: String, runKey: String): String? {
        if (!validUser(user) || !validKey(runKey)) return null
        return read("setup-actions.sh")
            .replace("@RUN_SCRIPT@", read("pulse-run.sh").trimEnd())
            .replace("@USER@", user)
            .replace("@RUN_KEY@", runKey)
    }
}
