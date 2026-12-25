package io.github.pichu124.gnavigator.safety

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FixMixerTest {
    private val m = FixMixer(0)
    private fun gps(ms: Long, acc: Double = 5.0, now: Long = ms) = m.accept(Fix(21.0, 105.8, ms, 10.0, 90.0, acc), fromGps = true, nowMs = now)
    private fun other(ms: Long, acc: Double = 20.0) = m.accept(Fix(21.0, 105.8, ms, null, null, acc), fromGps = false, nowMs = ms)

    @Test fun `co GPS thi bo qua nguon khac`() {
        for (s in 1L..60L) {
            assertTrue(gps(s * 1000))
            assertFalse(other(s * 1000 + 300))
        }
        assertEquals("GPS 60 lần, nguồn khác 0 lần, lâu nhất 1 giây không có vị trí, đến trễ nhất 0 giây", m.summary(60_000))
    }

    @Test fun `GPS im thi dung nguon khac, co lai thi quay ve GPS`() {
        assertTrue(gps(1_000))
        assertFalse(other(2_900))
        assertTrue(other(3_000))
        assertTrue(other(4_000))
        // Vị trí GPS tới muộn, cũ hơn vị trí đang có: không lùi lại, nhưng từ đây lại theo GPS.
        assertFalse(gps(3_900))
        assertFalse(other(5_000))
        assertTrue(gps(4_900))
        assertEquals(2, m.gps)
        assertEquals(2, m.other)
    }

    /** Nguồn khác thường tính từ chính vị trí GPS nên mang cùng thời điểm, có khi sớm hơn một chút. */
    @Test fun `GPS kem keo dai thi nguon tot van duoc dung du cung thoi diem`() {
        for (late in listOf(0L, -100L, 300L)) {
            val m = FixMixer(0)
            fun gps(s: Long, acc: Double) = m.accept(Fix(21.0, 105.8, s * 1000, 10.0, 90.0, acc), fromGps = true, nowMs = s * 1000)
            fun other(s: Long) = m.accept(Fix(21.0, 105.8, s * 1000 + late, 10.0, 90.0, 20.0), fromGps = false, nowMs = s * 1000 + 300)
            for (s in 1L..3L) assertTrue(gps(s, 10.0))
            for (s in 4L..60L) {
                val a = gps(s, 45.0)
                val b = other(s)
                if (s > 6) assertTrue("giây $s, lệch $late ms", b && !a)
            }
            assertTrue("GPS tốt lại", gps(61, 10.0))
        }
    }

    @Test fun `sai so GPS len xuong quanh nguong thi khong co quang im dai`() {
        val acc = listOf(30.0, 40.0, 40.0, 40.0, 40.0)
        for (s in 1L..60L) { // chỉ có GPS: dùng hết
            assertTrue(gps(s * 1000, acc[((s - 1) % 5).toInt()]))
        }
        val m = FixMixer(0)
        for (s in 1L..60L) {
            m.accept(Fix(21.0, 105.8, s * 1000, 10.0, 90.0, acc[((s - 1) % 5).toInt()]), fromGps = true, nowMs = s * 1000)
            m.accept(Fix(21.0, 105.8, s * 1000 + 300, 10.0, 90.0, 20.0), fromGps = false, nowMs = s * 1000 + 300)
        }
        assertTrue("im lâu nhất ${m.silence(60_300)} ms", m.silence(60_300) <= 1_300)
    }

    @Test fun `ca hai deu kem thi theo mot nguon, khong nhay qua lai`() {
        var switches = 0
        var last = true
        for (s in 1L..60L) {
            if (gps(s * 1000, acc = 60.0 + s)) { if (!last) switches++; last = true }
            if (other(s * 1000 + 300, acc = 45.0)) { if (last) switches++; last = false }
        }
        assertEquals("chuyển một lần sang nguồn chính xác hơn", 1, switches)
        assertEquals(60, m.other)
    }

    @Test fun `vi tri tho theo Wi-Fi chi dung khi chua biet dang o dau`() {
        assertTrue(other(1_000, acc = 800.0))
        assertFalse(other(20_000, acc = 800.0))
        assertTrue(other(21_000, acc = 45.0))
    }

    @Test fun `mot vi tri den hai lan chi tinh mot`() {
        assertTrue(gps(1_000))
        assertFalse(gps(1_000))
        assertFalse(gps(500))
    }

    @Test fun `quang khong co vi tri tinh ca luc dau va luc cuoi`() {
        assertEquals(20_000, m.silence(20_000))
        assertTrue(gps(30_000))
        assertEquals(30_000, m.silence(31_000))
        assertEquals(60_000, m.silence(90_000))
    }

    @Test fun `may cho app ngu roi tra don mot luot thi van thay la da im lau`() {
        assertTrue(gps(1_000))
        for (s in 2L..420L) assertTrue(gps(s * 1000, now = 420_000 + s))
        assertEquals("GPS 420 lần, nguồn khác 0 lần, lâu nhất 419 giây không có vị trí, đến trễ nhất 418 giây", m.summary(420_500))
    }
}
