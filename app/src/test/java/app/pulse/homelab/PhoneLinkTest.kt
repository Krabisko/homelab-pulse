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

    @Test
    fun signsLikeTheDesktopAndReadsChooserRows() {
        assertEquals("22a0227d4502650bd93d1d1cef8a53712c2ca36aaf9efcda3b06a5f45fa35e00", PhoneLink.sign("token", "nonce", "{}"))
        val s = PhoneLink.parse("""{"state":"done","listing":"delete","rows":[{"name":"DCIM","path":"DCIM/","dir":true,"files":3,"bytes":9,"picked":1}]}""")
        assertEquals("DCIM/" to 1L, s.rows!!.single().let { it.path to it.picked })
    }

    @Test
    fun onlyRepliesSignedForThisRequestAreRead() {
        val reply = """{"mac":"3723a7e5079210daf1e485da38146466133c67b4c459ece73af1b599a5697c09","body":"{}"}"""
        assertEquals(PhoneLink.Status(), PhoneLink.open("token", "nonce", reply))
        assertEquals(null, PhoneLink.open("token", "other", reply))
    }
}
