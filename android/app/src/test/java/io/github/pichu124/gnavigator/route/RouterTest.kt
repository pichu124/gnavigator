package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.safety.Fix
import io.github.pichu124.gnavigator.safety.TestRoads
import io.github.pichu124.gnavigator.safety.TestRoads.lat
import io.github.pichu124.gnavigator.safety.TestRoads.lon
import io.github.pichu124.gnavigator.safety.TestRule
import io.github.pichu124.gnavigator.safety.TestWay
import io.github.pichu124.gnavigator.safety.Vehicle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouterTest {
    private fun way(name: String, vararg pts: Pair<Double, Double>, flags: Int = 0, cls: Int = 6) =
        TestWay(name, flags, 50, 2, *pts, roadClass = cls)

    private fun route(ways: List<TestWay>, from: Pair<Double, Double>, to: Pair<Double, Double>,
                      rules: List<TestRule> = emptyList(), v: Vehicle = Vehicle.CAR, heading: Double? = null) =
        Router(RoadGraph(TestRoads.data(ways, rules = rules)), v)
            .route(lat(from.second), lon(from.first), heading, lat(to.second), lon(to.first), "Đích")

    private fun Route.codes() = steps.joinToString("") { it.code }

    private val east = way("Ngang", 0.0 to 0.0, 500.0 to 0.0, 1000.0 to 0.0)
    private val north = way("Dọc", 500.0 to 0.0, 500.0 to 500.0)
    // Đường vòng: từ cuối đường Ngang lên rồi quay về đầu đường Dọc.
    private val detour = way("Vòng", 1000.0 to 0.0, 1000.0 to 500.0, 500.0 to 500.0)

    @Test fun turnsLeftOntoNamedRoad() {
        val r = route(listOf(east, north), 100.0 to 0.0, 500.0 to 300.0)!!
        assertEquals("LD", r.codes())
        assertEquals("Dọc", r.steps[0].name)
        assertEquals(400.0, r.steps[0].atM, 2.0)
        assertEquals(700.0, r.lengthM, 3.0)
    }

    @Test fun goingStraightThroughCrossingIsNotAStep() {
        assertEquals("D", route(listOf(east, north), 100.0 to 0.0, 900.0 to 0.0)!!.codes())
    }

    @Test fun startAndEndOnSameSegment() {
        val r = route(listOf(east), 100.0 to 0.0, 300.0 to 0.0)!!
        assertEquals(200.0, r.lengthM, 1.0)
        assertEquals("D", r.codes())
    }

    @Test fun onewayIsNotDrivenBackwards() {
        val down = way("Dọc", 500.0 to 500.0, 500.0 to 0.0, flags = 1)
        assertNull(route(listOf(east, down), 100.0 to 0.0, 500.0 to 300.0))
        val r = route(listOf(east, down, detour), 100.0 to 0.0, 500.0 to 300.0)!!
        assertTrue("${r.lengthM}", r.lengthM > 2000)
    }

    @Test fun noLeftTurnForcesDetour() {
        val rule = TestRule(0, 500.0, 0.0, 1)
        assertTrue(route(listOf(east, north, detour), 100.0 to 0.0, 500.0 to 300.0, listOf(rule))!!.lengthM > 2000)
        // Chỉ cấm ô tô thì xe máy vẫn rẽ.
        val carOnly = TestRule(0, 500.0, 0.0, 1, vehicles = 2)
        assertEquals(700.0, route(listOf(east, north, detour), 100.0 to 0.0, 500.0 to 300.0, listOf(carOnly), Vehicle.MOTORCYCLE)!!.lengthM, 3.0)
    }

    @Test fun onlyStraightOnForbidsTurn() {
        val west = way("Tây", 0.0 to 0.0, 500.0 to 0.0)
        val on = way("Đông", 500.0 to 0.0, 1000.0 to 0.0)
        val rule = TestRule(0, 500.0, 0.0, 1, only = true)
        assertTrue(route(listOf(west, on, north, detour), 100.0 to 0.0, 500.0 to 300.0, listOf(rule))!!.lengthM > 2000)
    }

    @Test fun motorcycleAvoidsForbiddenRoad() {
        val banned = way("Cấm xe máy", 500.0 to 0.0, 500.0 to 500.0, flags = 2)
        val ways = listOf(east, banned, detour)
        assertEquals(900.0, route(ways, 100.0 to 0.0, 500.0 to 500.0)!!.lengthM, 3.0)
        assertTrue(route(ways, 100.0 to 0.0, 500.0 to 500.0, v = Vehicle.MOTORCYCLE)!!.lengthM > 1800)
    }

    @Test fun bridgeWithoutSharedNodeIsNotAJunction() {
        val bridge = way("Cầu vượt", 300.0 to -500.0, 300.0 to 500.0)
        assertNull(route(listOf(east, bridge), 100.0 to 0.0, 300.0 to 400.0))
    }

    @Test fun roundaboutCountsExits() {
        // Ngược chiều kim đồng hồ: vào từ nam, đông là lối 1, bắc là lối 2.
        val ring = way("", 0.0 to -20.0, 20.0 to 0.0, 0.0 to 20.0, -20.0 to 0.0, 0.0 to -20.0, flags = 1 or 32)
        val south = way("Nam", 0.0 to -500.0, 0.0 to -20.0)
        val e = way("Đông", 20.0 to 0.0, 500.0 to 0.0)
        val n = way("Bắc", 0.0 to 20.0, 0.0 to 500.0)
        val r = route(listOf(ring, south, e, n), 0.0 to -300.0, 0.0 to 300.0)!!
        assertEquals("OD", r.codes())
        assertEquals("Lối ra 2: Bắc", r.steps[0].name)
    }

    @Test fun crossingMedianTwiceIsOneUTurn() {
        val up = way("Đại lộ", 15.0 to 0.0, 15.0 to 500.0, 15.0 to 1000.0, flags = 1)
        val down = way("Đại lộ", 0.0 to 1000.0, 0.0 to 500.0, 0.0 to 0.0, flags = 1)
        val gap = way("", 15.0 to 500.0, 0.0 to 500.0)
        val r = route(listOf(up, down, gap), 15.0 to 300.0, 0.0 to 300.0, heading = 0.0)!!
        assertEquals("UD", r.codes())
        assertEquals("Đại lộ", r.steps[0].name)
    }

    @Test fun twoCloseLeftsIntoDifferentStreetsStaySeparate() {
        val a = way("Phố A", 500.0 to 0.0, 500.0 to 45.0)
        val b = way("Phố B", 500.0 to 45.0, 0.0 to 45.0)
        val r = route(listOf(east, a, b), 100.0 to 0.0, 50.0 to 45.0)!!
        assertEquals("LLD", r.codes())
    }

    @Test fun curvedRoadIsNotATurn() {
        val curve = way("Cong", 0.0 to 0.0, 300.0 to 0.0, 300.0 to 300.0)
        val alley = way("Ngõ", 300.0 to 0.0, 600.0 to 0.0, flags = 8, cls = 13)
        assertEquals("D", route(listOf(curve, alley), 50.0 to 0.0, 300.0 to 250.0)!!.codes())
    }

    @Test fun farFromAnyRoadHasNoRoute() {
        assertNull(route(listOf(east), 100.0 to 0.0, 100.0 to 5000.0))
    }

    // --- dẫn đường theo tuyến ---

    private val out = ArrayList<Map<String, Any>>()
    private val asked = ArrayList<Fix>()
    private fun session() = NavSession(out::add, { 8 * 3600 }, asked::add)
    private fun ofType(k: String) = out.filter { it["k"] == k }

    @Test fun guidesToArrivalThenEnds() {
        val r = route(listOf(east, north), 0.0 to 0.0, 500.0 to 490.0)!!
        val s = session()
        s.setRoute(r)
        val drive = NavSession.simulate(r, 0, 36.0)
        drive.forEach(s::onFix)
        val end = drive.last()
        for (i in 1..20) s.onFix(end.copy(timeMs = end.timeMs + i * 1000L, speedMps = 0.0))
        assertEquals(listOf("L", "L", "D"), ofType("a").map { it["p"] })
        val g = ofType("g")
        assertEquals("L", g.first()["m"])
        assertEquals(500, g.first()["d"])
        assertEquals(-1, g.last()["d"])
        assertEquals("end", out.last()["x"])
        assertTrue(s.finished)
        assertTrue(asked.isEmpty())
        val shape = ofType("r")
        assertEquals(1, shape.size)
        assertEquals(6, (shape[0]["q"] as List<*>).size)
    }

    @Test fun leavingRouteAsksForNewOneOnce() {
        val r = route(listOf(east, north), 0.0 to 0.0, 500.0 to 490.0)!!
        val s = session()
        s.setRoute(r)
        // Bỏ qua chỗ rẽ, đi thẳng.
        for (i in 0..15) s.onFix(Fix(lat(0.0), lon(450.0 + i * 10), i * 1000L, 10.0, 90.0, 5.0))
        assertEquals(1, asked.size)
        assertTrue(s.rerouting)
        val before = ofType("r").size
        s.setRoute(route(listOf(east, north, detour), 600.0 to 0.0, 500.0 to 490.0, heading = 90.0))
        assertTrue(ofType("r").size > before)
        assertEquals(2, ofType("r").last()["id"])
    }

    @Test fun standingStillWithDriftingGpsDoesNotReroute() {
        val r = route(listOf(east), 0.0 to 0.0, 900.0 to 0.0)!!
        val s = session()
        s.setRoute(r)
        for (i in 0..60) s.onFix(Fix(lat(60.0), lon(100.0), i * 1000L, 0.3, null, 15.0))
        assertTrue(asked.isEmpty())
    }

    @Test fun longRouteIsCutIntoChunks() {
        val zigzag = (0..400).map { it * 30.0 to (if (it % 2 == 0) 0.0 else 25.0) }
        val r = route(listOf(way("Dích dắc", *zigzag.toTypedArray())), 0.0 to 0.0, 11990.0 to 5.0)!!
        val parts = RouteGuide.shapeMessages(r, 7)
        assertTrue(parts.size in 1..4)
        assertTrue(parts.all { it["of"] == parts.size && (it["q"] as List<*>).size <= 120 })
        assertEquals(parts.indices.toList(), parts.map { it["i"] })
    }

    @Test fun searchIgnoresAccentsAndPrefersExactAndNear() {
        val data = TestRoads.data(listOf(way("Đường Láng", 0.0 to 0.0, 100.0 to 0.0)), places = listOf(
            Triple("Cà phê Đường Láng", 10.0, 0.0), Triple("Bến xe Mỹ Đình", 3000.0, 0.0), Triple("Trường Mỹ Đình", 10.0, 0.0)))
        val s = PlaceSearch(data)
        assertEquals("Đường Láng", s.find("duong lang", lat(0.0), lon(0.0)).first().name)
        assertEquals("Bến xe Mỹ Đình", s.find("ben xe my dinh", lat(0.0), lon(0.0)).single().name)
        assertEquals(2, s.find("mỹ đ", lat(0.0), lon(0.0)).size)
        assertNotNull(s.find("LÁNG", lat(0.0), lon(0.0)).firstOrNull())
    }
}
