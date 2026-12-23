package io.github.pichu124.gnavigator.gmaps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Mũi tên tự vẽ theo kiểu của Google Maps (nét 15, đầu mũi tên 45 độ, đường phụ mờ); không dùng ảnh của Google. */
class ArrowShapeTest {
    private class Stroke(val points: List<Pair<Double, Double>>, val alpha: Int)

    private class Drawing {
        val strokes = ArrayList<Stroke>()
        fun line(vararg p: Pair<Int, Int>, alpha: Int = 255) = apply { strokes.add(Stroke(p.map { it.first.toDouble() to it.second.toDouble() }, alpha)) }

        fun ring(x: Int, y: Int, r: Int, alpha: Int = 128) = apply {
            strokes.add(Stroke((0..36).map { x + r * sin(it * PI / 18) to y + r * cos(it * PI / 18) }, alpha))
        }

        /** Đầu mũi tên tại (x, y), chỉ hướng [deg] độ tính từ phía trên, theo chiều kim đồng hồ. */
        fun head(x: Int, y: Int, deg: Int) = apply {
            fun arm(side: Int) = (deg + 180 + side * 45).let { x + 34 * sin(it * PI / 180) to y - 34 * cos(it * PI / 180) }
            strokes.add(Stroke(listOf(arm(1), x.toDouble() to y.toDouble(), arm(-1)), 255))
        }

        fun shape(size: Int = 144): ArrowShape {
            val a = IntArray(size * size)
            for (py in 0 until size) for (px in 0 until size) {
                val x = (px + 0.5) * 144 / size
                val y = (py + 0.5) * 144 / size
                // Nét đậm vẽ sau, đè lên nét mờ; mép nét chuyển dần trong một điểm ảnh.
                for (s in strokes.sortedBy { it.alpha }) {
                    val d = s.points.zipWithNext().minOf { (p, q) -> distance(x, y, p, q) }
                    val v = (s.alpha * ((7.5 - d) * size / 144 + 0.5).coerceIn(0.0, 1.0)).toInt()
                    a[py * size + px] = maxOf(a[py * size + px], v)
                }
            }
            return ArrowShape(size, size) { x, y -> a[y * size + x] }
        }

        private fun distance(x: Double, y: Double, p: Pair<Double, Double>, q: Pair<Double, Double>): Double {
            val dx = q.first - p.first
            val dy = q.second - p.second
            val t = (((x - p.first) * dx + (y - p.second) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
            return hypot(x - p.first - t * dx, y - p.second - t * dy)
        }
    }

    private fun mirror(d: Drawing) = Drawing().also { m ->
        d.strokes.forEach { s -> m.strokes.add(Stroke(s.points.map { 144 - it.first to it.second }, s.alpha)) }
    }

    private fun check(right: Maneuver, d: Drawing) {
        val left = when (right) { Maneuver.RIGHT -> Maneuver.LEFT; Maneuver.LEFT -> Maneuver.RIGHT; else -> right }
        for (size in listOf(96, 144, 216)) {
            assertEquals("cỡ $size", right, d.shape(size).maneuver())
            assertEquals("lật gương, cỡ $size", left, mirror(d).shape(size).maneuver())
        }
    }

    @Test fun plainTurns() {
        check(Maneuver.STRAIGHT, Drawing().line(72 to 136, 72 to 30).head(72, 30, 0))
        check(Maneuver.RIGHT, Drawing().line(20 to 136, 20 to 57, 120 to 57).head(120, 57, 90))
        check(Maneuver.U_TURN, Drawing().line(118 to 136, 118 to 40, 100 to 20, 70 to 20, 51 to 40, 51 to 100).head(51, 100, 180))
    }

    @Test fun slightAndSharpTurns() {
        check(Maneuver.RIGHT, Drawing().line(50 to 136, 50 to 85, 105 to 30).head(105, 30, 45))
        check(Maneuver.RIGHT, Drawing().line(60 to 136, 60 to 85, 92 to 30).head(92, 30, 30))
        check(Maneuver.RIGHT, Drawing().line(30 to 136, 30 to 25, 110 to 105).head(110, 105, 135))
    }

    @Test fun sideRoadsAreDrawnFaint() {
        // Lối ra bên phải, đường chính đi thẳng.
        check(Maneuver.RIGHT, Drawing().line(50 to 136, 50 to 15, alpha = 128).line(50 to 136, 50 to 95, 110 to 35).head(110, 35, 45))
        // Đi thẳng qua một lối ra bên phải.
        check(Maneuver.STRAIGHT, Drawing().line(60 to 100, 110 to 50, alpha = 128).line(60 to 136, 60 to 30).head(60, 30, 0))
        // Chia đôi, giữ bên phải: đầu mũi tên vẫn chỉ lên.
        check(Maneuver.RIGHT, Drawing().line(72 to 110, 30 to 65, 30 to 15, alpha = 128).line(72 to 136, 72 to 110, 105 to 75, 105 to 25).head(105, 25, 0))
        // Đường khác nhập vào từ bên trái.
        check(Maneuver.MERGE, Drawing().line(25 to 100, 60 to 85, 85 to 95, alpha = 128).line(106 to 136, 106 to 115, 74 to 75, 74 to 20).head(74, 20, 0))
    }

    @Test fun roundaboutShowsTheWayOut() {
        fun ring() = Drawing().ring(60, 72, 26).line(60 to 136, 60 to 98)
        assertEquals(Maneuver.ROUNDABOUT, ring().line(60 to 98, 80 to 90, 86 to 72, 120 to 72).head(120, 72, 90).shape().maneuver())
        assertEquals(Maneuver.LEFT, mirror(ring().line(60 to 98, 80 to 90, 86 to 72, 120 to 72).head(120, 72, 90)).shape().maneuver())
        assertEquals(Maneuver.STRAIGHT, ring().line(60 to 98, 80 to 90, 86 to 72, 80 to 54, 60 to 46, 60 to 16).head(60, 16, 0).shape().maneuver())
    }

    @Test fun otherPicturesStayUnknown() {
        val blank = ArrowShape(96, 96) { _, _ -> 0 }
        val square = ArrowShape(96, 96) { _, _ -> 255 }
        val triangle = ArrowShape(144, 144) { x, y -> if (y > 10 && kotlin.math.abs(x - 72) < (y - 10) / 2) 255 else 0 }
        // Hai đầu mũi tên chỉ hai hướng: không đoán.
        val both = Drawing().line(72 to 136, 72 to 90, 25 to 45).head(25, 45, -45).line(72 to 90, 119 to 45).head(119, 45, 45).shape()
        for (s in listOf(blank, square, triangle, both)) assertEquals(Maneuver.UNKNOWN, s.maneuver())
        assertFalse(triangle.hasArrowHead())
    }

    @Test fun lastStepIsTheArrival() {
        fun update(title: String, sub: String) = NavNotification.parse(
            NotificationFields(NavNotification.MAPS_PACKAGE, "navigation", true, title, "Đường Thử", sub))!!
        assertTrue(Maneuver.isArrival(update("700 m", "3 min · 700 m · 4:52 PM ETA")))
        assertTrue(Maneuver.isArrival(update("", "0 min · 20 m · 4:52 PM ETA")))
        assertFalse(Maneuver.isArrival(update("250 m", "11 min · 4.0 km · 7:38 AM ETA")))
        assertFalse(Maneuver.isArrival(update("", "11 min · 4.0 km · 7:38 AM ETA")))
    }
}
