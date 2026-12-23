package io.github.pichu124.gnavigator.safety

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

/** Bản đồ thử dựng tay, toạ độ mét quanh một gốc; cùng định dạng với tools/gnavtools/roadsdb.py. */
class SafetyTest {
    private val lat0 = 21.0
    private val lon0 = 105.8
    private fun lat(y: Double) = lat0 + y / 111_320
    private fun lon(x: Double) = lon0 + x / (111_320 * cos(lat0 * PI / 180))

    private class W(val name: String, val flags: Int, val limit: Int, val conf: Int, vararg val pts: Pair<Double, Double>)

    private fun data(ways: List<W>, cams: List<Triple<Double, Double, Int>> = emptyList()): RoadData {
        val bytes = ByteArrayOutputStream()
        val o = DataOutputStream(bytes)
        fun str(s: String) = s.toByteArray().let { o.writeShort(it.size); o.write(it) }
        fun e6(v: Double) = (v * 1e6).roundToInt()
        o.writeBytes("GNRD"); o.writeShort(2); str("thử")
        o.writeInt(ways.size + 1); str(""); ways.forEach { str(it.name) }
        o.writeInt(ways.size)
        ways.forEachIndexed { i, w ->
            o.writeInt(i + 1); o.writeByte(w.flags); o.writeByte(0); o.writeByte(6)
            repeat(4) { o.writeByte(w.limit) }
            repeat(2) { o.writeByte(w.conf) }
            o.writeShort(w.pts.size)
            var pa = 0
            var po = 0
            w.pts.forEachIndexed { k, (x, y) ->
                val a = e6(lat(y))
                val b = e6(lon(x))
                if (k == 0) { o.writeInt(a); o.writeInt(b) } else { o.writeShort(a - pa); o.writeShort(b - po) }
                pa = a; po = b
            }
        }
        o.writeInt(cams.size)
        cams.forEach { (x, y, kind) -> o.writeInt(e6(lat(y))); o.writeInt(e6(lon(x))); o.writeByte(kind); o.writeInt(0) }
        repeat(3) { o.writeInt(0) } // cấm rẽ, vùng nền, địa điểm
        return RoadData.parse(bytes.toByteArray())
    }

    private val out = mutableListOf<Map<String, Any>>()
    private fun alerts() = out.filter { it["k"] == "a" }.map { it["p"] }

    /** Chạy về phía bắc từ y0, mỗi giây một điểm. */
    private fun SafetyEngine.driveNorth(x: Double, y0: Double, kmh: Int, seconds: Int, t0: Long = 0): Double {
        val v = kmh / 3.6
        for (i in 0 until seconds) onFix(Fix(lat(y0 + v * i), lon(x), t0 + i * 1000L, v, 0.0, 5.0))
        return y0 + v * seconds
    }

    private val north = W("Đường Bắc", 0, 50, 2, 0.0 to 0.0, 0.0 to 3000.0)

    @Test fun readsLimitAndRoadName() {
        val e = SafetyEngine(data(listOf(north)), Vehicle.CAR, out::add)
        e.driveNorth(5.0, 0.0, 40, 5)
        assertEquals(Limit(50, 2), e.limit)
        assertEquals("Đường Bắc", e.road)
        assertFalse(e.over)
    }

    @Test fun crossingRoadIsIgnored() {
        val cross = W("Đường Ngang", 0, 30, 2, -500.0 to 200.0, 500.0 to 200.0)
        val e = SafetyEngine(data(listOf(north, cross)), Vehicle.CAR, out::add)
        e.driveNorth(5.0, 0.0, 40, 40)
        assertEquals(setOf(0, 50), out.filter { it["k"] == "s" }.map { it["lim"] }.toSet())
    }

    @Test fun overspeedDoesNotFlapAroundThreshold() {
        val e = SafetyEngine(data(listOf(north)), Vehicle.CAR, out::add)
        var y = e.driveNorth(0.0, 0.0, 53, 10)
        assertFalse(e.over)
        y = e.driveNorth(0.0, y, 56, 5, 10_000)
        assertTrue(e.over)
        y = e.driveNorth(0.0, y, 52, 5, 15_000)
        assertTrue("chưa về dưới giới hạn", e.over)
        e.driveNorth(0.0, y, 49, 2, 20_000)
        assertFalse(e.over)
        assertEquals(listOf("V"), alerts())
    }

    @Test fun motorcycleIsNotMatchedToElevatedRoad() {
        val above = W("Trên cao", 2, 80, 2, 0.0 to 0.0, 0.0 to 3000.0)
        val below = W("Bên dưới", 0, 60, 2, 8.0 to 0.0, 8.0 to 3000.0)
        val e = SafetyEngine(data(listOf(above, below)), Vehicle.MOTORCYCLE, out::add)
        e.driveNorth(1.0, 0.0, 40, 5)
        assertEquals(60, e.limit.kmh)
    }

    @Test fun carBetweenTwoStackedRoadsShowsLowerAndWarnsAboveHigher() {
        val above = W("Trên cao", 2, 80, 2, 0.0 to 0.0, 0.0 to 3000.0)
        val below = W("Bên dưới", 0, 60, 2, 4.0 to 0.0, 4.0 to 3000.0)
        val m = RoadMatcher(data(listOf(above, below)), Vehicle.CAR)
        assertEquals(Limit(60, 1, 80), m.match(Fix(lat(100.0), lon(2.0), 0, 10.0, 0.0, 5.0), 0.0)!!.limit)
        val e = SafetyEngine(data(listOf(above, below)), Vehicle.CAR, out::add)
        val y = e.driveNorth(2.0, 0.0, 75, 10)
        assertFalse(e.over)
        e.driveNorth(2.0, y, 90, 5, 10_000)
        assertTrue(e.over)
    }

    @Test fun onewayAgainstTravelIsNotMatched() {
        val e = RoadMatcher(data(listOf(W("Ngược", 1, 50, 2, 0.0 to 1000.0, 0.0 to 0.0))), Vehicle.CAR)
        assertNull(e.match(Fix(lat(100.0), lon(0.0), 0, 10.0, 0.0, 5.0), 0.0))
    }

    @Test fun cameraAheadIsShownAndDisappearsWhenPassed() {
        val e = SafetyEngine(data(listOf(north), listOf(Triple(10.0, 600.0, 0))), Vehicle.CAR, out::add)
        e.driveNorth(0.0, 0.0, 36, 2)
        assertEquals(-1, e.cameraM)
        e.driveNorth(0.0, 300.0, 36, 1, 10_000)
        assertEquals(300, e.cameraM)
        e.driveNorth(0.0, 610.0, 36, 1, 40_000)
        assertEquals(-1, e.cameraM)
        assertEquals("không vượt tốc độ thì không rung", emptyList<Any?>(), alerts())
    }

    @Test fun cameraVibratesOnlyWhenSpeedingOrSpeedCamera() {
        val speeding = SafetyEngine(data(listOf(north), listOf(Triple(0.0, 600.0, 0))), Vehicle.CAR, out::add)
        speeding.driveNorth(0.0, 200.0, 70, 15)
        assertEquals(listOf("V", "K"), alerts())
        out.clear()
        val radar = SafetyEngine(data(listOf(north), listOf(Triple(0.0, 600.0, 1))), Vehicle.CAR, out::add)
        radar.driveNorth(0.0, 200.0, 40, 30)
        assertEquals(listOf("K"), alerts())
    }

    @Test fun poorGpsIsIgnored() {
        val e = SafetyEngine(data(listOf(north)), Vehicle.CAR, out::add)
        e.onFix(Fix(lat(0.0), lon(0.0), 0, 10.0, 0.0, 80.0))
        assertTrue(out.isEmpty())
    }

    @Test fun nearbyCamerasAreSentOncePerStretch() {
        val e = SafetyEngine(data(listOf(north), listOf(Triple(0.0, 600.0, 0), Triple(0.0, 9000.0, 0))), Vehicle.CAR, out::add)
        e.driveNorth(0.0, 0.0, 36, 20)
        val p = out.filter { it["k"] == "p" }
        assertEquals(1, p.size)
        assertEquals(2, (p[0]["q"] as List<*>).size)
    }

    @Test fun demoDriveGoesOverLimitAndReachesCamera() {
        val a = W("Đường Một", 1, 50, 2, 0.0 to 0.0, 0.0 to 700.0)
        val b = W("Đường Một", 1, 50, 2, 0.0 to 700.0, 0.0 to 1500.0)
        val d = data(listOf(a, b), listOf(Triple(0.0, 1400.0, 0)))
        val route = DemoDrive.route(d, Vehicle.CAR)!!
        assertEquals(1500.0, DemoDrive.length(route.points), 5.0)
        val e = SafetyEngine(d, Vehicle.CAR, out::add)
        DemoDrive.fixes(route, 0).forEach(e::onFix)
        assertTrue("V" in alerts() && "K" in alerts())
        assertTrue(out.any { it["k"] == "s" && it["o"] == true })
    }
}
