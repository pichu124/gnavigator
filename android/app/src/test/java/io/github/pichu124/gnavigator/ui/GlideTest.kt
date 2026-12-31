package io.github.pichu124.gnavigator.ui

import io.github.pichu124.gnavigator.route.Route
import io.github.pichu124.gnavigator.route.RouteGuide.Spot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Mũi tên trên bản đồ, giữa hai lần GPS báo. */
class GlideTest {
    /** Đi 300 m về đông rồi rẽ trái, 300 m lên bắc. Trục y hướng xuống nam. */
    private fun corner(): Track {
        val pts = listOf(0.0 to 0.0, 300.0 to 0.0, 300.0 to -300.0)
        return Track(Route(DoubleArray(3) { Flat.lat(pts[it].second) }, DoubleArray(3) { Flat.lon(pts[it].first) }, IntArray(2), DoubleArray(3), emptyList(), "Đích"))
    }

    private fun offLine(g: Glide) = minOf(if (g.x <= 300.5) abs(g.y) else 1e9, if (g.y <= 0.5) abs(g.x - 300) else 1e9)

    @Test fun placesAndHeadingsAlongARoute() {
        val t = corner()
        assertEquals(600.0, t.lengthM, 3.0)
        assertEquals(100.0, t.at(100.0).first, 1.0)
        assertEquals(-t.at(400.0).second, 100.0, 1.5)
        assertEquals(90.0, t.heading(100.0), 0.5)
        assertEquals(0.0, t.heading(450.0), 0.5)
        val mid = t.heading(t.metersAt[1])
        assertTrue("giữa góc thì quay được nửa: $mid", mid in 30.0..60.0)
        assertEquals("đầu tuyến", 90.0, t.heading(0.0), 0.5)
        assertEquals("cuối tuyến", 0.0, t.heading(t.lengthM), 0.5)
    }

    @Test fun staysOnTheRouteRoundTheCorner() {
        val t = corner()
        val g = Glide()
        // GPS lệch 12 m sang bên, đi 15 m mỗi giây
        for (s in 0..30) {
            val m = 100.0 + s * 15
            val (px, py) = t.at(m)
            g.aim(px + 8, py + 9, 90.0, 15.0, t, Spot(m, 12.0), s * 1000L)
            for (f in 0..15) {
                g.step(s * 1000L + f * 60)
                if (s > 0) assertTrue("giây $s: lệch ${offLine(g)} m", offLine(g) < 0.6)
            }
        }
        assertEquals("quay theo tuyến, không theo GPS", 0.0, g.heading, 1.0)
    }

    @Test fun showsWhereTheCarIsNowNotASecondAgo() {
        val t = corner()
        val g = Glide()
        for (s in 0..5) g.aim(0.0, 0.0, null, 10.0, t, Spot(100.0 + s * 10, 3.0), s * 1000L)
        g.step(5_990)
        assertTrue("lúc này xe ở mét 160: ${g.cutM}", g.cutM in 156.0..161.0)
    }

    @Test fun smallStepsBackAreIgnoredButBigOnesAreNot() {
        val t = corner()
        val g = Glide()
        g.aim(0.0, 0.0, null, 0.0, t, Spot(200.0, 3.0), 0)
        g.aim(0.0, 0.0, null, 0.0, t, Spot(192.0, 3.0), 1000)
        g.step(1900)
        assertEquals(200.0, g.cutM, 0.01)
        g.aim(0.0, 0.0, null, 0.0, t, Spot(150.0, 3.0), 2000)
        g.step(4000)
        assertEquals(150.0, g.cutM, 0.01)
    }

    @Test fun leavesTheRouteWhenTheCarDoes() {
        val t = corner()
        val g = Glide()
        g.aim(0.0, 0.0, null, 0.0, t, Spot(200.0, 3.0), 0)
        g.aim(230.0, 60.0, 180.0, 10.0, t, null, 1000)
        assertTrue("trượt sang chứ không nhảy", g.step(1500) && g.y in 10.0..50.0)
        assertFalse(g.step(3500))
        assertEquals(230.0, g.x, 0.01)
        assertEquals(60.0, g.y, 0.01)
        assertEquals("phần đã đi vẫn giữ", 200.0, g.cutM, 0.01)
    }

    /** Thời gian trượt theo đúng nhịp GPS, nên báo thưa hơn một giây cũng không đi rồi khựng. */
    @Test fun keepsMovingWhenFixesComeSlowly() {
        val g = Glide()
        for (s in 0..4) g.aim(s * 20.0, 0.0, 90.0, 12.0, null, null, s * 1600L)
        assertTrue(g.step(4 * 1600L + 1500))
    }

    @Test fun farJumpIsNotAnimated() {
        val g = Glide()
        g.aim(0.0, 0.0, 0.0, 0.0, null, null, 0)
        g.aim(5000.0, 0.0, 0.0, 0.0, null, null, 1000)
        assertFalse(g.step(1001))
        assertEquals(5000.0, g.x, 0.0)
    }

    @Test fun newRouteStartsUncut() {
        val g = Glide()
        g.aim(0.0, 0.0, null, 0.0, corner(), Spot(200.0, 3.0), 0)
        g.aim(0.0, 40.0, null, 0.0, corner(), null, 1000)
        assertEquals(0.0, g.cutM, 0.0)
    }
}
