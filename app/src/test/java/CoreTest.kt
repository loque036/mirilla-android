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
    fun recordings() {
        val d = json.decodeFromString<Clips>("""{"from":0,"to":86400000,"clips":[
            {"camera":"a","start":900000,"length":60000,"size":5,"always":true,"moves":[[0,4000],[30000,35000]]},
            {"camera":"a","start":600000,"length":300000,"size":5,"always":true,"moves":[[290000,299000]]},
            {"camera":"b","start":700000,"length":10000,"size":5}]}""")
        val t = Track(d, "a")
        // What goes on in the next file is one movement.
        assertEquals(listOf(890_000L to 904_000L, 930_000L to 935_000L), t.moves.map { it.at to it.end })
        assertEquals("clips/a/900000/picture?at=32", t.moves[1].picture)
        assertEquals(listOf(Span(600_000, 960_000)), t.dayFilmed)
        assertEquals(listOf(Span(890_000, 935_000)), t.dayMoving)
        assertEquals(900_000L, t.clipAt(900_000)?.start)
        assertNull(t.clipAt(960_000))
        assertEquals(887_000L, t.next(0, true))
        assertEquals(927_000L, t.next(887_000, true))
        assertEquals(887_000L, t.next(927_000, false))
        assertNull(t.next(927_000, true))
        assertEquals(887_000L, t.touched(880_000, 30_000))
        assertEquals(700_000L, t.touched(700_000, 30_000))
        assertEquals(3, movements(d.clips).size)
        assertEquals(listOf(700_000L), Track(d, "b").moves.map { it.at })
        assertEquals("clips/a/600000/picture?at=10", d.clips[1].picture(612_000))
    }

    @Test
    fun videosFitTheDevice() {
        val small = Room(2_923_576L shl 10, false)
        val sizes = List(6) { 230_400L } + listOf(1_228_800L, 1_228_800L, 921_600L, 2_073_600L, 2_073_600L, 3_686_400L)
        assertTrue(sizes.sum() > small.seen)
        for (order in listOf(sizes, sizes.asReversed())) {
            val gone = excess(order, small.unseen)
            assertTrue(order.filterIndexed { i, _ -> i !in gone }.sum() <= small.unseen)
        }
        assertEquals(listOf(1, 0), excess(listOf(5L, 0L, 4L), 8))
        assertEquals(emptyList<Int>(), excess(sizes, Room(16L shl 30, false).unseen))
        assertEquals(0L, Room(16L shl 30, true).unseen)
    }

    @Test
    fun coloursAndChanges() {
        // Mirilla's own blue is hue 265 on the web page.
        assertTrue(hue(androidx.compose.ui.graphics.Color(0xFF2F55B8)) in 260..270)
        assertEquals(BuildConfig.VERSION_NAME, releases.first().version)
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
