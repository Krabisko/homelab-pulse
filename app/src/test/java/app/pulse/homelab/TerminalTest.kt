package app.pulse.homelab

import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalTest {
    @Test fun userNameCannotBeReadAsAnSshOption() {
        assertEquals(true, Terminal.validUser("michal"))
        assertEquals(true, Terminal.validUser("a.b-c_1"))
        assertEquals(false, Terminal.validUser("-oProxyCommand=x"))
        assertEquals(false, Terminal.validUser("a b"))
        assertEquals(false, Terminal.validUser(""))
    }
}
