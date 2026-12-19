package app.pulse.homelab

import app.pulse.homelab.net.Metrics
import app.pulse.homelab.setup.SetupScripts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/** Renders the real templates from src/main/assets and runs them through bash/sh where it's safe. */
class SetupScriptsTest {
    private val assets = File("src/main/assets")
    private val read = { name: String -> File(assets, name).readText() }
    private val key = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOZcm5l2fE0aB1nW3l0dGFtcGVyZWRrZXlibG9iMTIz homelab-pulse-x"

    private fun run(vararg cmd: String, stdin: String? = null): Pair<Int, String> {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        stdin?.let { p.outputStream.use { o -> o.write(it.toByteArray()) } } ?: p.outputStream.close()
        val out = p.inputStream.bufferedReader().readText()
        assertTrue("timed out: ${cmd.toList()}", p.waitFor(20, TimeUnit.SECONDS))
        return p.exitValue() to out
    }

    private fun temp(text: String) = File.createTempFile("pulse", ".sh").apply { writeText(text); deleteOnExit() }

    @Test fun rejectsInjectedValues() {
        assertNull(SetupScripts.pc(read, "root; id", key, key, key))
        assertNull(SetupScripts.pc(read, "pulsesleep", "$key'; id; '", key, key))
        assertNull(SetupScripts.pc(read, "pulsesleep", key, key, "$key'; id; '"))
        assertNull(SetupScripts.relay(read, "pulsewake", "vmbr0 \$(id)", key, key))
        assertNull(SetupScripts.relay(read, "pulsewake", "vmbr0", key, "ssh-rsa AAAA x"))
        assertFalse(SetupScripts.validNic("a-name-longer-than-15"))
    }

    @Test fun renderedScriptsAreCompleteAndParse() {
        val pc = SetupScripts.pc(read, "pulsesleep", key, key, key)!!
        // In authorized_keys the variable must arrive quoted and unexpanded.
        assertTrue(pc.contains("pulse-session \\\\\\\"\\\$SSH_ORIGINAL_COMMAND\\\\\\\""))
        val relay = SetupScripts.relay(read, "pulsewake", "vmbr0", key, key)!!
        for (script in listOf(pc, relay)) {
            assertFalse(script, Regex("@[A-Z_]+@").containsMatchIn(script))
            // The paste wrapper is one heredoc: check the body bash would run.
            val body = script.lines().drop(1).dropLast(1).joinToString("\n")
            val (code, out) = run("bash", "-n", temp(body).path)
            assertEquals(out, 0, code)
        }
        assertTrue(relay.contains("/usr/sbin/etherwake -i vmbr0 \"\$mac\""))
    }

    @Test fun wakeWrapperOnlyAcceptsOneStrictMac() {
        val wrapper = temp(read("pulse-wake.sh").replace("@NIC@", "vmbr0"))
        for (bad in listOf(";id", "\$(id)", "AA:BB:CC:DD:EE:FF;id", "AA BB CC DD EE FF", "AA:BB:CC:DD:EE", "")) {
            assertEquals("input '$bad'", 2, run("sh", wrapper.path, bad).first)
        }
        assertEquals(2, run("sh", wrapper.path, "AA:BB:CC:DD:EE:FF", "extra").first)
        // A valid MAC passes the check and reaches etherwake (exit 127 where it isn't installed).
        val ok = run("sh", wrapper.path, "aa:bb:cc:dd:ee:ff")
        assertTrue(ok.second, ok.first != 2)
    }

    /** Runs the lock / log out wrapper against a fake loginctl with one desktop, one SSH and one greeter session. */
    @Test fun sessionWrapperOnlyTouchesDesktopSessions() {
        val bin = java.nio.file.Files.createTempDirectory("bin").toFile()
        val log = File(bin, "log")
        File(bin, "loginctl").apply {
            writeText(
                """#!/bin/sh
case "$1" in
    list-sessions) printf '1 a\n2 b\n3 c\n' ;;
    show-session) case "$2$4" in 1Type|3Type) echo wayland ;; 2Type) echo tty ;; 1Class|2Class) echo user ;; 3Class) echo greeter ;; esac ;;
    *) echo "$@" >>'${log.path}' ;;
esac
""",
            )
            setExecutable(true)
        }
        fun wrapper(vararg args: String): Pair<Int, String> {
            val pb = ProcessBuilder(listOf("sh", File(assets, "pulse-session.sh").path) + args).redirectErrorStream(true)
            pb.environment()["PATH"] = bin.path + ":" + System.getenv("PATH")
            val p = pb.start(); p.outputStream.close()
            val out = p.inputStream.bufferedReader().readText()
            assertTrue(p.waitFor(20, TimeUnit.SECONDS))
            return p.exitValue() to out
        }
        assertEquals(0 to "pulse-session ok lock\n", wrapper("lock"))
        assertEquals(0 to "pulse-session ok logout\n", wrapper("logout"))
        assertEquals("lock-session 1\nterminate-session 1\n", log.readText())
        for (bad in listOf("", "lock;id", "poweroff", "lock logout")) assertEquals("input '$bad'", 2, wrapper(bad).first)
        assertEquals(2, wrapper("lock", "extra").first)
        assertEquals("nothing else ran", "lock-session 1\nterminate-session 1\n", log.readText())
        assertTrue(PcController.sessionResult("pulse-session ok lock\n", "lock", "PC").ok)
        assertFalse(PcController.sessionResult("", "lock", "PC").ok)
    }

    @Test fun statsScriptOutputParses() {
        val (code, out) = run("sh", File(assets, "pulse-stats.sh").path)
        assertEquals(out, 0, code)
        val m = Metrics.parse(out)
        assertNotNull(out, m)
        m!!
        assertTrue(m.memTotalKb > 0 && m.cpuPct in 0.0..100.0)
        assertTrue(out, m.specs?.contains("threads") == true)
    }

    @Test fun metricsParseAndFormat() {
        val m = Metrics.parse("cpu=12.3 mem_used=9542000 mem_total=65610408 temp=54 rx=1200000 tx=80000 extra=1")!!
        assertEquals("CPU 12% · RAM 9.1/63 GB · 54 °C · ↓1.2 MB/s · ↑80 kB/s", m.line().replace(',', '.').replace('\u00A0', ' '))
        assertTrue("no break inside a value", '\u00A0' in m.line())
        assertEquals("CPU 12% · RAM 9.1/63 GB · 54 °C", m.short().replace(',', '.').replace('\u00A0', ' '))
        assertNull(Metrics.parse("cpu=1 mem_used=1 mem_total=2 rx=1")) // no tx
        assertNull(Metrics.parse("garbage"))
        assertNull(Metrics.parse("cpu=x mem_used=1 mem_total=2 rx=1 tx=1"))
        assertNull(Metrics.parse("cpu=1 mem_used=1 mem_total=2 rx=1 tx=1")!!.tempC)
    }
}

class ActionsRunnerTest {
    private val assets = File("src/main/assets")
    private val key = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOZcm5l2fE0aB1nW3l0dGFtcGVyZWRrZXlibG9iMTIz homelab-pulse-run"

    private fun runner(dir: File, arg: String): Pair<Int, String> {
        val pb = ProcessBuilder("sh", File(assets, "pulse-run.sh").path, arg).redirectErrorStream(true)
        pb.environment()["PULSE_ACTIONS_DIR"] = dir.path
        val p = pb.start(); p.outputStream.close()
        val out = p.inputStream.bufferedReader().readText()
        assertTrue(p.waitFor(20, TimeUnit.SECONDS))
        return p.exitValue() to out
    }

    private fun dirWith(vararg files: Triple<String, String, Boolean>) = java.nio.file.Files.createTempDirectory("actions").toFile().also { d ->
        files.forEach { (n, body, exec) -> File(d, n).apply { writeText(body); setExecutable(exec) } }
    }

    @Test fun listsOnlyExecutableFilesWithTheirDescription() {
        val d = dirWith(Triple("restart-web", "#!/bin/sh\n# Restart the web server\ntrue\n", true), Triple("notes", "x", false))
        val (code, out) = runner(d, "list")
        assertEquals(0, code)
        assertEquals("restart-web\tRestart the web server\n", out)
    }

    @Test fun runReturnsOutputAndExitCode() {
        val d = dirWith(Triple("hi", "#!/bin/sh\n# d\necho hello\nexit 3\n", true))
        val (code, out) = runner(d, "run hi")
        assertEquals(0, code)
        assertEquals("hello\n\npulse-exit=3\n", out)
        val r = app.pulse.homelab.net.Actions.parseRun(out)
        assertEquals(3, r.exit); assertEquals("hello", r.output)
    }

    @Test fun showPrintsTheActionFileAndRefusesBadNames() {
        val d = dirWith(Triple("hi", "#!/bin/sh\n# d\necho hello\n", true), Triple("plain", "x", false))
        assertEquals("#!/bin/sh\n# d\necho hello\n", runner(d, "show hi").second)
        for (bad in listOf("show ../etc/passwd", "show .x", "show plain", "show missing", "show")) assertEquals("input '$bad'", 2, runner(d, bad).first)
    }

    @Test fun badNamesAndMissingActionsAreRefused() {
        val d = dirWith(Triple("ok", "#!/bin/sh\n# d\ntrue\n", true))
        for (bad in listOf("run ../etc/passwd", "run .hidden", "run a;id", "run \$(id)", "run", "run missing", "rm -rf /", "")) {
            assertEquals("input '$bad'", 2, runner(d, bad).first)
        }
    }

    @Test fun setupScriptRendersAndParses() {
        val read = { n: String -> File(assets, n).readText() }
        assertNull(SetupScripts.actions(read, "root; id", key))
        assertNull(SetupScripts.actions(read, "pulsesleep", "ssh-rsa AAAA x"))
        val script = SetupScripts.actions(read, "pulsesleep", key)!!
        assertFalse(script, Regex("@[A-Z_]+@").containsMatchIn(script))
        val body = script.lines().drop(1).dropLast(1).joinToString("\n")
        val f = File.createTempFile("pulse", ".sh").apply { writeText(body); deleteOnExit() }
        val p = ProcessBuilder("bash", "-n", f.path).redirectErrorStream(true).start()
        assertEquals(p.inputStream.bufferedReader().readText(), 0, p.waitFor())
    }

    @Test fun parseListSkipsLinesThatCouldNotBeRun() {
        val l = app.pulse.homelab.net.Actions.parseList("good\tdesc\n../bad\tx\n\n-n\ty\nok2\t\n")
        assertEquals(listOf("good" to "desc", "ok2" to ""), l.map { it.name to it.description })
    }
}
