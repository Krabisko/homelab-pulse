package app.pulse.homelab

import app.pulse.homelab.net.PhoneLink
import app.pulse.homelab.net.SpeedMeter
import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneLinkTest {
    @Test
    fun readsTheDesktopsReplies() {
        val s = PhoneLink.parse("""{"phone":"ready","state":"copying","files_done":2,"files_total":5,"bytes_done":1,"bytes_total":9,"errors":0,"message":""}""")
        assertEquals("copying" to 5L, s.state to s.files_total)
        assertEquals("unauthorized", PhoneLink.parse("""{"error":"unauthorized"}""").error)
    }

    @Test
    fun speedIsAveragedAndRestartsWithANewRun() {
        val m = SpeedMeter()
        assertEquals(0L, m.add(0, 0))
        assertEquals(1000L, m.add(1000, 1000))
        assertEquals(2000L, m.add(2000, 4000))
        assertEquals(0L, m.add(3000, 10))
    }
}
