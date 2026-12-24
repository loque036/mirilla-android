package io.github.loque036.mirilla

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CoreTest {
    @Test
    fun addresses() {
        fun of(s: String) = addressesFor(s).map { it.toString() }
        assertEquals(listOf("https://cams.example.com/", "http://cams.example.com/"), of(" cams.example.com/ "))
        assertEquals(listOf("https://192.0.2.1:8080/", "http://192.0.2.1:8080/"), of("192.0.2.1:8080"))
        assertEquals(listOf("http://192.0.2.1:8080/"), of("http://me:secret@192.0.2.1:8080/#live"))
        for (bad in listOf("", "a b", "ftp://192.0.2.1", "://")) assertTrue(bad, of(bad).isEmpty())
    }

    @Test
    fun requestsStayAtHome() {
        val r = Server(addressesFor("http://192.0.2.1:8080").single(), "secret").request("clips?day=2026-12-24&zone=Europe%2FSofia").build()
        assertEquals("http://192.0.2.1:8080/api/clips?day=2026-12-24&zone=Europe%2FSofia", r.url.toString())
        assertEquals("mirilla_session=secret", r.header("Cookie"))
    }

    @Test
    fun rings() {
        val ring = RingService.parseRing("""data: {"type":"ring","camera":"cam_1","name":"Door","at":5,"more":1}""")
        assertEquals(Ring("ring", "cam_1", "Door", 5), ring)
        for (other in listOf("", ": still here", "data: {", """data: {"type":"news","camera":"a","name":"b","at":1}""")) assertNull(RingService.parseRing(other))
    }

    @Test
    fun cameras() {
        val h = json.decodeFromString<Home>("""{"now":1,"admin":true,"cameras":[{"id":"a","name":"A","info":{"width":640,"height":480,"silent":true},"shape":"16:9","fit":"crop","mask":"00"}],"users":[]}""")
        assertEquals(4f / 3, h.cameras[0].ownShape)
        assertEquals(16f / 9, h.cameras[0].shownShape)
    }

    @Test
    fun soundSurvives() {
        fun back(b: Byte): Int {
            val a = b.toInt() and 0xFF xor 0x55
            val e = a shr 4 and 7
            val m = (a and 15 shl 4) + 8
            val v = if (e == 0) m else (m + 256) shl (e - 1)
            return if (a and 0x80 != 0) v else -v
        }
        assertEquals(0xD5.toByte(), alaw(0))
        for (v in -32768..32767 step 7) assertTrue("$v", abs(back(alaw(v)) - v) <= abs(v) / 20 + 200)
    }
}
