package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.safety.Fix
import io.github.pichu124.gnavigator.safety.RoadData
import io.github.pichu124.gnavigator.safety.SafetyEngine
import io.github.pichu124.gnavigator.safety.TestRoads
import io.github.pichu124.gnavigator.safety.TestRoads.lat
import io.github.pichu124.gnavigator.safety.TestRoads.lon
import io.github.pichu124.gnavigator.safety.TestWay
import io.github.pichu124.gnavigator.safety.Vehicle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cảnh báo camera và giới hạn tốc độ khi đã biết xe sẽ đi đường nào. */
class AlongRouteTest {
    private val east = TestWay("Ngang", 0, 50, 2, 0.0 to 0.0, 500.0 to 0.0, 1500.0 to 0.0)
    private val north = TestWay("Dọc", 0, 50, 2, 500.0 to 0.0, 500.0 to 900.0)

    private fun data(vararg cams: Pair<Double, Double>, ways: List<TestWay> = listOf(east, north)) =
        TestRoads.data(ways, cams.map { Triple(it.first, it.second, 0) })

    private fun route(d: RoadData, to: Pair<Double, Double>) =
        Router(RoadGraph(d), Vehicle.CAR).route(lat(0.0), lon(100.0), null, lat(to.second), lon(to.first), "Đích")!!

    /** Chạy về phía đông trên đường y = [y] từ x = [from] tới [until]; trả về mét tới camera ở cuối. */
    private fun SafetyEngine.driveEast(guide: RouteGuide?, from: Int, until: Int, y: Double = 0.0, toEnd: Boolean = true) {
        for ((i, x) in (from..until step 10).withIndex()) {
            val f = Fix(lat(y), lon(x.toDouble()), i * 1000L, 10.0, 90.0, 5.0)
            guide?.onFix(f)
            planned = guide?.planned(toEnd)
            onFix(f)
        }
    }

    @Test fun cameraRoundTheCornerIsAnnouncedBeforeTheTurn() {
        val d = data(500.0 to 200.0)
        val blind = SafetyEngine(d, Vehicle.CAR) {}
        blind.driveEast(null, 200, 300)
        assertEquals("không biết tuyến thì chưa thấy", -1, blind.cameraM)
        val e = SafetyEngine(d, Vehicle.CAR) {}
        e.driveEast(RouteGuide(route(d, 500.0 to 800.0)), 200, 300)
        assertEquals(400, e.cameraM)
    }

    @Test fun cameraStraightOnIsIgnoredWhenTheRouteTurnsOff() {
        val d = data(700.0 to 0.0)
        val blind = SafetyEngine(d, Vehicle.CAR) {}
        blind.driveEast(null, 200, 300)
        assertEquals(400, blind.cameraM)
        val e = SafetyEngine(d, Vehicle.CAR) {}
        e.driveEast(RouteGuide(route(d, 500.0 to 800.0)), 200, 300)
        assertEquals(-1, e.cameraM)
    }

    @Test fun leavingTheRouteGoesBackToTheRoadAhead() {
        val d = data(900.0 to 0.0)
        val guide = RouteGuide(route(d, 500.0 to 800.0))
        val e = SafetyEngine(d, Vehicle.CAR) {}
        e.driveEast(guide, 450, 620) // đi thẳng, không rẽ
        assertTrue(guide.offRoute)
        assertEquals(280, e.cameraM)
    }

    @Test fun cameraBeyondTheDestinationIsIgnored() {
        val d = data(900.0 to 0.0)
        val e = SafetyEngine(d, Vehicle.CAR) {}
        e.driveEast(RouteGuide(route(d, 800.0 to 0.0)), 400, 500)
        assertEquals(-1, e.cameraM)
    }

    @Test fun shortLineGoesOnAlongTheSameRoad() {
        // Khi Google Maps dẫn, app chỉ biết một khúc ngắn qua góc rẽ: hết khúc đó thì đi tiếp theo đường.
        val d = data(500.0 to 350.0)
        val e = SafetyEngine(d, Vehicle.CAR) {}
        e.driveEast(RouteGuide(route(d, 500.0 to 100.0)), 300, 400, toEnd = false)
        assertEquals(450, e.cameraM)
    }

    @Test fun parallelRoadDoesNotStealTheLimit() {
        val main = TestWay("Đường chính", 0, 80, 2, 0.0 to 0.0, 1500.0 to 0.0)
        val side = TestWay("Đường gom", 0, 80, 2, 0.0 to 12.0, 1500.0 to 12.0)
        val d = data(ways = listOf(main, side))
        val blind = SafetyEngine(d, Vehicle.CAR) {}
        blind.driveEast(null, 200, 300, y = 9.0)
        assertEquals("Đường gom", blind.road)
        val e = SafetyEngine(d, Vehicle.CAR) {}
        e.driveEast(RouteGuide(Router(RoadGraph(d), Vehicle.CAR).route(lat(0.0), lon(100.0), null, lat(0.0), lon(1400.0), "Đích")!!), 200, 300, y = 9.0)
        assertEquals("Đường chính", e.road)
    }

    /** Bản đồ vẽ mũi tên ngay trên đường xanh, trừ khi xe thật sự ở xa tuyến. */
    @Test fun tellsWhereOnTheRouteTheCarIs() {
        val d = data()
        val g = RouteGuide(route(d, 500.0 to 800.0))
        g.onFix(Fix(lat(6.0), lon(200.0), 0, 10.0, 90.0, 5.0))
        assertEquals(100.0, g.spot!!.m, 2.0)
        assertEquals(6.0, g.spot!!.offM, 0.5)
        g.onFix(Fix(lat(-40.0), lon(210.0), 1000, 10.0, 90.0, 5.0))
        assertEquals("lệch 40 m: chưa coi là lạc nhưng không kéo mũi tên về tuyến nữa", null, g.spot)
        assertTrue(!g.offRoute)
    }
}
