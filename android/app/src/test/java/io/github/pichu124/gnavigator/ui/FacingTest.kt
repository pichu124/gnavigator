package io.github.pichu124.gnavigator.ui

import io.github.pichu124.gnavigator.Compass
import org.junit.Assert.*
import org.junit.Test

class FacingTest {
    // Trục y của bản đồ đi xuống: lên bắc là y giảm.
    @Test fun movingUsesGpsNotCompass() {
        val h = HeadingRule()
        assertEquals(80.0, h.course(0.0, 0.0, 80.0, 8.0, 100_000)!!, 0.0)
        assertNull(h.facing(200.0, 100_500))
    }

    @Test fun standingUsesCompass() {
        val h = HeadingRule()
        assertEquals(200.0, h.facing(200.0, 100)!!, 0.0) // chưa có vị trí nào
        assertNull(h.course(0.0, 0.0, 33.0, 0.3, 1_000))
        assertEquals(200.0, h.facing(200.0, 1_100)!!, 0.0)
    }

    @Test fun redLightKeepsTheRoadForAMinute() {
        val h = HeadingRule()
        h.course(0.0, 0.0, 80.0, 8.0, 100_000)
        h.course(5.0, 0.0, null, 0.0, 110_000)
        assertNull(h.facing(200.0, 150_000))
        assertEquals(200.0, h.facing(200.0, 161_000)!!, 0.0)
    }

    /** Nhích từng chút trong dòng xe mấy phút rồi dừng: vẫn đang ngồi trên xe, la bàn cạnh máy xe không được lật mũi tên. */
    @Test fun crawlingInTrafficStillCountsAsRiding() {
        val h = HeadingRule()
        h.course(0.0, 0.0, 80.0, 8.0, 0)
        for (s in 1..180) h.course(3.0 * s, 0.0, 80.0, 3.0, s * 1000L)
        h.course(540.0, 0.0, null, 0.0, 181_000)
        assertNull(h.facing(200.0, 190_000))
        assertEquals("đứng hẳn một phút thì vẫn quay theo máy", 200.0, h.facing(200.0, 242_000)!!, 0.0)
    }

    /** Đi bộ hay chạy bộ mà chưa hề lên xe thì dừng là theo la bàn ngay. */
    @Test fun walkingNeverCountsAsRiding() {
        val h = HeadingRule()
        for (s in 1..60) h.course(2.5 * s, 0.0, 80.0, 2.5, s * 1000L)
        h.course(150.0, 0.0, null, 0.0, 61_000)
        assertEquals(200.0, h.facing(200.0, 61_500)!!, 0.0)
    }

    @Test fun missingBearingComesFromPositions() {
        val h = HeadingRule()
        assertNull(h.course(0.0, 0.0, null, 5.0, 1_000))
        assertEquals(90.0, h.course(10.0, 0.0, null, 5.0, 2_000)!!, 0.01)
        assertEquals(0.0, h.course(10.0, -10.0, null, 5.0, 3_000)!!, 0.01)
    }

    @Test fun arrowTurnsTheShortWayAndComesBack() {
        val t = Turner()
        t.step(350.0, null, 16.0)
        assertEquals(350.0, t.shown, 0.0)
        assertTrue(t.step(350.0, 20.0, 50.0))
        assertTrue(t.shown > 350 || t.shown < 20)
        repeat(100) { t.step(350.0, 20.0, 50.0) }
        assertEquals(20.0, t.shown, 0.0)
        repeat(100) { t.step(350.0, null, 50.0) }
        assertEquals(350.0, t.shown, 0.0)
    }

    @Test fun compassReadsFlatUprightAndSideways() {
        // Mỗi hàng: đông, bắc, trời; cột: trục x, y, z của máy.
        val flatEast = floatArrayOf(0f, 1f, 0f, -1f, 0f, 0f, 0f, 0f, 1f)
        assertEquals(90.0, Compass.headingOf(flatEast, 0)!!, 0.01)
        val uprightNorth = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)
        assertEquals(0.0, Compass.headingOf(uprightNorth, 0)!!, 0.01)
        // Nằm ngang mép phải lên trên, vẫn nhìn về bắc: trục x chỉ lên trời.
        val sideNorth = floatArrayOf(0f, -1f, 0f, 0f, 0f, -1f, 1f, 0f, 0f)
        assertEquals(0.0, Compass.headingOf(sideNorth, 1)!!, 0.01)
    }

    /** Vài độ hai bên hướng bắc: quay chiều ngắn, không quay cả vòng. */
    @Test fun arrowCrossesNorthTheShortWay() {
        val g = Glide()
        g.aim(0.0, 0.0, 355.0, 10.0, null, null, 0)
        g.aim(0.0, -10.0, 5.0, 10.0, null, null, 1000)
        for (t in 1000L..2100L step 50) {
            g.step(t)
            assertTrue("${g.heading}", g.heading >= 354.9 || g.heading <= 5.1)
        }
        val t = Turner()
        t.step(2.0, null, 16.0)
        repeat(60) { t.step(2.0, 358.0, 16.0); assertTrue("${t.shown}", t.shown <= 2.0 || t.shown >= 358.0) }
        assertEquals(358.0, t.shown, 0.01)
    }
}
