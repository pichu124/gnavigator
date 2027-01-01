package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.safety.Fix
import io.github.pichu124.gnavigator.safety.RoadData
import io.github.pichu124.gnavigator.safety.TestRoads
import io.github.pichu124.gnavigator.safety.TestRoads.lat
import io.github.pichu124.gnavigator.safety.TestRoads.lon
import io.github.pichu124.gnavigator.safety.TestWay
import io.github.pichu124.gnavigator.safety.Vehicle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

/** Bám theo tuyến khi GPS trôi, khi đi lệch và khi tới nơi. */
class RouteGuideTest {
    private fun way(name: String, vararg p: Pair<Double, Double>, flags: Int = 0) = TestWay(name, flags, 50, 2, *p)
    private val east = way("Ngang", 0.0 to 0.0, 500.0 to 0.0, 1000.0 to 0.0)
    private val north = way("Dọc", 500.0 to 0.0, 500.0 to 500.0)
    private val crossing = listOf(east, north)

    private fun go(ways: List<TestWay>, a: Pair<Double, Double>, b: Pair<Double, Double>, heading: Double? = null) =
        Router(RoadGraph(TestRoads.data(ways)), Vehicle.CAR).route(lat(a.second), lon(a.first), heading, lat(b.second), lon(b.first), "Đích")!!
    private fun fix(x: Double, y: Double, s: Int, v: Double, b: Double?, acc: Double = 5.0) = Fix(lat(y), lon(x), s * 1000L, v, b, acc)

    private val out = ArrayList<Map<String, Any>>()
    private val asked = ArrayList<Long>()
    private fun session(r: Route) = NavSession(out::add, { 0 }) { asked.add(it.timeMs) }.also { it.setRoute(r) }
    private fun buzzes() = out.count { it["k"] == "a" }
    private fun guidance() = out.filter { it["k"] == "g" }

    /** Chạy tới góc rẽ rồi dừng ở đó; [y]: GPS nhảy tới đâu trên đường mới ở giây thứ i. Trả về số lần rung thêm. */
    private fun stopAfterTurn(seconds: Int, y: (Int) -> Double): Int {
        val s = session(go(crossing, 100.0 to 0.0, 500.0 to 400.0))
        var t = 0
        for (x in 100..500 step 10) s.onFix(fix(x.toDouble(), 0.0, t++, 10.0, 90.0))
        val before = buzzes()
        repeat(seconds) { s.onFix(fix(500.0, y(it), t++, 0.0, null)) }
        return buzzes() - before
    }

    @Test fun jumpingGpsAfterATurnDoesNotBuzzAgain() = assertEquals(0, stopAfterTurn(60) { if (it % 2 == 0) 2.0 else 9.0 })
    @Test fun driftingGpsAfterATurnDoesNotBuzzAgain() = assertEquals(0, stopAfterTurn(90) { 6 + 4 * sin(it / 30.0 * 2 * PI) })

    @Test fun goingBackBeforeTheTurnShowsItAgain() {
        val g = RouteGuide(go(crossing, 100.0 to 0.0, 500.0 to 400.0))
        for (x in 400..500 step 10) g.onFix(fix(x.toDouble(), 0.0, x, 5.0, 90.0))
        g.onFix(fix(500.0, 12.0, 501, 1.0, null))
        assertEquals("D", g.nextStep().code)
        for (i in 1..6) g.onFix(fix(500.0 - i * 8, 0.0, 501 + i, 1.0, null)) // lùi hẳn về trước chỗ rẽ
        assertEquals("L", g.nextStep().code)
    }

    /** Tìm lại đường mà chỗ rẽ ngay trước mặt vẫn là chỗ cũ thì giữ số, để đồng hồ không rung sát lần nữa. */
    @Test fun aNewRouteKeepsTheNumberOfTheTurnRightAhead() {
        val s = session(go(crossing, 100.0 to 0.0, 500.0 to 400.0))
        s.onFix(fix(450.0, 0.0, 1, 10.0, 90.0))
        val old = guidance().last()
        s.setRoute(go(crossing, 460.0 to 0.0, 500.0 to 400.0))
        assertEquals("L", guidance().last()["m"])
        assertEquals(old["st"], guidance().last()["st"])
        // Chỗ sau đó thì là số mới, lớn hơn.
        for (y in 0..60 step 10) s.onFix(fix(500.0, y.toDouble(), 10 + y, 10.0, 0.0))
        assertEquals("D", guidance().last()["m"])
        assertTrue((guidance().last()["st"] as Int) > (old["st"] as Int))
    }

    @Test fun aFarTurnOrAnotherPlaceGetsANewNumber() {
        val s = session(go(crossing, 100.0 to 0.0, 500.0 to 400.0))
        val old = guidance().last()["st"]
        s.setRoute(go(crossing, 100.0 to 0.0, 500.0 to 400.0)) // còn 400 m, chưa rung sát được
        assertTrue(old != guidance().last()["st"])
        val other = way("Dọc 2", 600.0 to 0.0, 600.0 to 500.0)
        val a = go(crossing, 400.0 to 0.0, 500.0 to 400.0)
        s.setRoute(a)
        val first = guidance().last()["st"]
        s.setRoute(go(listOf(way("Ngang", 0.0 to 0.0, 600.0 to 0.0, 1000.0 to 0.0), other), 450.0 to 0.0, 600.0 to 400.0))
        assertEquals("L", guidance().last()["m"])
        assertTrue(first != guidance().last()["st"])
    }

    @Test fun leavingTheRouteIsToldOnceUntilThereIsANewRoute() {
        val r = go(crossing, 0.0 to 0.0, 500.0 to 490.0)
        val s = session(r)
        for (i in 0..40) {
            s.onFix(fix(450.0 + i * 10, 0.0, i, 10.0, 90.0))
            if (s.rerouting) s.setRoute(null) // không có tuyến mới
        }
        assertTrue("$asked", asked.size in 2..5)
        assertTrue(s.lost)
        val told = guidance().filter { it["n"] == "Đang tìm lại đường" }
        assertEquals(1, told.size)
        assertEquals(told[0], guidance().last())
        assertEquals(listOf("?", -1, -1, -1), listOf("m", "d", "e", "rm").map { told[0][it] })
        assertTrue("không rung vì dấu ?", out.none { it["k"] == "a" && it["p"] == "?" })
        s.setRoute(r)
        assertFalse(s.lost)
        assertEquals("Dọc", guidance().last()["n"])
    }

    @Test fun comingBackToTheOldRouteGuidesAgainWithoutANewRoute() {
        val s = session(go(crossing, 100.0 to 0.0, 500.0 to 400.0))
        for (i in 0..40) { s.onFix(fix(100.0 + i, -200.0 - i * 8, i, 8.0, 180.0)); if (s.rerouting) s.setRoute(null) }
        s.onFix(fix(300.0, 0.0, 60, 8.0, 90.0))
        assertFalse(s.lost)
        assertEquals("L" to 200, guidance().last().let { it["m"] to it["d"] })
    }

    @Test fun poorGpsAfterATunnelIsNotOffRoute() {
        val s = session(go(listOf(way("Ngang", 0.0 to 0.0, 2500.0 to 0.0, 5000.0 to 0.0)), 0.0 to 0.0, 5000.0 to 0.0))
        for (i in 0..20) s.onFix(fix(i * 10.0, 0.0, i, 10.0, 90.0))
        for (i in 0..5) s.onFix(fix(1500 + i * 10.0, 28.0, 90 + i, 10.0, 90.0, acc = 20.0))
        assertFalse(s.lost)
    }

    @Test fun drivingTheRouteBackwardsIsOffRoute() {
        val s = session(go(listOf(east), 100.0 to 0.0, 900.0 to 0.0))
        for (i in 0..8) s.onFix(fix(400.0 - i * 10, 0.0, i, 10.0, 270.0))
        assertTrue(s.lost)
        assertFalse(s.guide!!.arrived)
    }

    // --- tới nơi ---

    @Test fun destinationWhereTheCarStandsEndsTheTrip() {
        for (to in listOf(100.0, 112.0)) {
            val r = go(crossing, 100.0 to 0.0, to to 0.0)
            val s = session(r)
            for (i in 0..30) s.onFix(fix(100.0, 2.0, i, 0.0, null))
            assertTrue("tuyến ${r.lengthM} m", s.finished)
            assertEquals("end", out.last()["x"])
        }
    }

    /** Đường đôi, nơi đến ở chiều bên kia cách vài mét, nhưng phải chạy tới chỗ quay đầu rồi mới vòng lại. */
    private fun otherSide(): RouteGuide {
        val up = way("Đại lộ", 8.0 to 0.0, 8.0 to 340.0, 8.0 to 1000.0, flags = 1)
        val down = way("Đại lộ", 0.0 to 1000.0, 0.0 to 340.0, 0.0 to 0.0, flags = 1)
        val gap = way("", 8.0 to 340.0, 0.0 to 340.0)
        return RouteGuide(go(listOf(up, down, gap), 8.0 to 100.0, 0.0 to 300.0, heading = 0.0))
    }

    @Test fun standingAcrossTheRoadFromTheDestinationIsNotArriving() {
        val g = otherSide()
        for (y in 100..300 step 10) g.onFix(fix(8.0, y.toDouble(), y, 10.0, 0.0))
        for (i in 0..20) g.onFix(fix(0.0, 300.0, 400 + i, 0.0, null)) // dừng xe, GPS lệch 8 m sang chiều bên kia
        assertFalse("còn ${g.route.lengthM - g.progressM} m", g.arrived)
    }

    @Test fun oneStrayFixAtTheEndIsNotArriving() {
        val g = RouteGuide(go(listOf(east), 0.0 to 0.0, 180.0 to 0.0))
        g.onFix(fix(20.0, 0.0, 0, 10.0, 90.0))
        g.onFix(fix(170.0, 0.0, 1, 10.0, 90.0))
        assertFalse(g.arrived)
        g.onFix(fix(30.0, 0.0, 2, 10.0, 90.0))
        assertFalse(g.arrived)
        for (x in listOf(160.0, 170.0)) g.onFix(fix(x, 0.0, x.toInt(), 10.0, 90.0))
        assertTrue(g.arrived)
    }

    @Test fun drivingOnPastTheDestinationTakesArrivalBack() {
        val s = session(go(crossing, 0.0 to 0.0, 500.0 to 100.0))
        val g = s.guide!!
        for (y in 0..100 step 10) s.onFix(fix(500.0, y.toDouble(), y / 10, 10.0, 0.0))
        assertTrue(g.arrived)
        s.onFix(fix(500.0, 140.0, 11, 10.0, 0.0))
        assertTrue("đi thêm vài chục mét tìm chỗ đỗ thì vẫn là đã tới", g.arrived)
        assertFalse(s.lost)
        for (i in 0..12) s.onFix(fix(500.0, 200.0 + i * 10, 12 + i, 10.0, 0.0))
        assertFalse(g.arrived)
        assertFalse(s.finished)
        assertTrue(s.lost)
        assertEquals(1, asked.size)
    }

    @Test fun realRoutesRunForwardToTheEnd() {
        val file = File(System.getProperty("roads.bin") ?: "src/main/assets/roads.bin")
        assumeTrue("không có ${file.path}", file.exists())
        val graph = RoadGraph(RoadData.parse(file.readBytes()))
        val spots = listOf(21.0287 to 105.8523, 21.0285 to 105.7786, 20.9808 to 105.8412, 21.0450 to 105.8880)
        for (v in Vehicle.entries) for (a in spots) for (b in spots) if (a != b) {
            val r = Router(graph, v).route(a.first, a.second, null, b.first, b.second, "x")!!
            val g = RouteGuide(r)
            var last = 0.0
            for (f in NavSession.simulate(r, 0, 40.0)) {
                g.onFix(f)
                assertFalse(g.offRoute)
                assertTrue(g.progressM >= last - 1)
                last = g.progressM
            }
            assertTrue(g.arrived)
        }
    }

    /** Hai chỗ từng bị nói sai: "quay đầu", và mất hẳn lần rẽ thứ hai. */
    @Test fun realCloseLeftTurnsAreBothTold() {
        val file = File(System.getProperty("roads.bin") ?: "src/main/assets/roads.bin")
        assumeTrue("không có ${file.path}", file.exists())
        val graph = RoadGraph(RoadData.parse(file.readBytes()))
        fun steps(la: Double, lo: Double, toLa: Double, toLo: Double) =
            Router(graph, Vehicle.CAR).route(la, lo, null, toLa, toLo, "x")!!.steps.map { it.code to it.name }
        assertEquals(listOf("L" to "Ngõ 323 Đường Xuân Đỉnh", "L" to "Phố Nguyễn Xuân Khoát", "D" to "x"), steps(21.066413, 105.792543, 21.065903, 105.7923635))
        assertEquals(listOf("L" to "Đường Thụy Khuê", "L" to "Phố Đồng Cổ"), steps(21.0453035, 105.8131795, 21.046506, 105.811622).take(2))
    }

    /** Dừng đèn đỏ ngay trước chỗ rẽ, GPS nhảy tới nhảy lui cả chục mét: không được rung lại. */
    @Test fun noisyGpsWhileStoppedBeforeTheTurnDoesNotBuzzAgain() {
        var n = 0
        for (sd in listOf(6, 10)) for (seed in 0..100) {
            val s = session(go(listOf(way("Ngang", 0.0 to 0.0, 500.0 to 0.0, 1000.0 to 0.0), way("Dọc", 500.0 to 0.0, 500.0 to 500.0)), 100.0 to 0.0, 500.0 to 490.0)!!)
            for (i in 0..39) s.onFix(fix(100.0 + i * 10, 0.0, i, 10.0, 90.0))
            out.clear()
            val r = java.util.Random(seed.toLong())
            for (i in 0..120) s.onFix(fix(494 + r.nextGaussian() * sd, r.nextGaussian() * sd, 41 + i, 0.3, null, 15.0))
            n += buzzes()
        }
        assertEquals(0, n)
    }
}
