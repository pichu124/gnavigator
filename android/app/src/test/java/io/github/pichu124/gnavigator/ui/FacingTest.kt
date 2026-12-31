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
}
