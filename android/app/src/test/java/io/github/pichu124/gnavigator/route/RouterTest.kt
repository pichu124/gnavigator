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

    @Test fun roadThatConnectsToNothingIsSkipped() {
        val yard = way("Sân trong", 600.0 to 40.0, 700.0 to 40.0)
        val r = route(listOf(east, yard), 100.0 to 0.0, 650.0 to 45.0)
        assertEquals("nơi đến ở sân trong: đưa tới đường gần nhất vào được", 550.0, r!!.lengthM, 3.0)
        assertEquals("xe ở sân trong", 550.0, route(listOf(east, yard), 650.0 to 45.0, 100.0 to 0.0)!!.lengthM, 3.0)
        assertEquals("cả hai cùng ở sân trong", 80.0, route(listOf(east, yard), 610.0 to 40.0, 690.0 to 40.0)!!.lengthM, 3.0)
    }

    /** Đường trong sân có chỗ tới được nhiều hơn chỗ khác, nhưng vẫn là trong sân: phải ra tới đường ngoài mới thôi. */
    @Test fun movesAllTheWayOutOfALargeYard() {
        val yard = way("Sân trong", 600.0 to 200.0, 700.0 to 200.0)
        val lane = way("Lối trong", 700.0 to 200.0, 700.0 to 230.0, 740.0 to 260.0, 800.0 to 260.0, flags = 1)
        assertEquals(setOf(0), route(listOf(east, yard, lane), 100.0 to 0.0, 660.0 to 200.0)?.ways)
    }

    @Test fun exitOnlyRoadIsNotADestination() {
        val exit = way("Lối ra", 600.0 to 60.0, 700.0 to 60.0, 1000.0 to 0.0, flags = 1)
        val r = route(listOf(east, exit), 100.0 to 0.0, 620.0 to 62.0)!!
        assertEquals("không vào ngược lối ra được", 520.0, r.lengthM, 3.0)
        assertEquals("nhưng đi ra thì được", "Lối ra", route(listOf(east, exit), 620.0 to 62.0, 900.0 to 0.0)!!.let { TestRoads.data(listOf(east, exit)).name(it.segmentWay[0]) })
    }

    @Test fun startAndEndOnSameSegment() {
        val r = route(listOf(east), 100.0 to 0.0, 300.0 to 0.0)!!
        assertEquals(200.0, r.lengthM, 1.0)
        assertEquals("D", r.codes())
    }

    @Test fun onewayIsNotDrivenBackwards() {
        val down = way("Dọc", 500.0 to 500.0, 500.0 to 0.0, flags = 1)
        assertEquals("chỉ tới đầu đường, không đi ngược chiều", setOf(0), route(listOf(east, down), 100.0 to 0.0, 500.0 to 300.0)!!.ways)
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
        assertEquals("không rẽ lên cầu", setOf(0), route(listOf(east, bridge), 100.0 to 0.0, 300.0 to 400.0)!!.ways)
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

    /** Vào từ nam rồi ra các hướng. Đường đôi toè ra sát vòng: nhìn gần thì tưởng vào và ra đều lệch phải. */
    private fun ringExit(to: Pair<Double, Double>): Map<String, Any> {
        val ring = way("", 0.0 to -20.0, 14.0 to -14.0, 20.0 to 0.0, 14.0 to 14.0, 0.0 to 20.0, -14.0 to 14.0, -20.0 to 0.0, -14.0 to -14.0, 0.0 to -20.0, flags = 1 or 32)
        val ways = listOf(ring,
            way("Nam", 0.0 to -500.0, 0.0 to -35.0, 14.0 to -14.0, flags = 1), way("Nam", -14.0 to -14.0, -40.0 to -35.0, -40.0 to -500.0, flags = 1),
            way("Đông", 14.0 to 14.0, 35.0 to 5.0, 500.0 to 5.0), way("Bắc", -14.0 to 14.0, 5.0 to 35.0, 5.0 to 500.0), way("Tây", -20.0 to 0.0, -500.0 to 0.0))
        out.clear()
        session().setRoute(route(ways, 0.0 to -300.0, to, heading = 0.0)!!)
        return ofType("g").last()
    }

    @Test fun roundaboutTellsWhichWayItLeaves() {
        for ((to, want) in listOf((300.0 to 5.0) to 90, (5.0 to 300.0) to 0, (-300.0 to 0.0) to -90, (-40.0 to -300.0) to -180)) {
            val g = ringExit(to)
            assertEquals("O", g["m"])
            val ra = g["ra"] as Int
            assertTrue("ra $ra, cần $want", ra in -180..180 && kotlin.math.abs(ra - want) <= 15)
        }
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

    @Test fun twoCloseLeftsWithoutStreetNamesStaySeparate() {
        // Tổng hai góc dưới 150 độ, rồi trên 150 độ; đường không tên không phải là "trở lại đường cũ".
        val gentle = listOf(way("", 0.0 to 0.0, 500.0 to 0.0, 1000.0 to 0.0), way("", 500.0 to 0.0, 512.0 to 43.0), way("", 512.0 to 43.0, 230.0 to 146.0))
        assertEquals("LLD", route(gentle, 100.0 to 0.0, 300.0 to 120.0)!!.codes())
        val square = listOf(way("", 0.0 to 0.0, 500.0 to 0.0, 1000.0 to 0.0), way("", 500.0 to 0.0, 500.0 to 45.0), way("", 500.0 to 45.0, 0.0 to 45.0))
        assertEquals("LLD", route(square, 100.0 to 0.0, 50.0 to 45.0)!!.codes())
    }

    @Test fun nodeBetweenTwoTurnsDoesNotHideTheSecond() {
        // Ngã ba chữ Y nằm giữa hai góc: khoảng cách tính từ góc đầu chứ không từ ngã ba này.
        val a = way("Phố A", 500.0 to 0.0, 500.0 to 30.0, 493.0 to 50.0)
        val fork = way("Phố C", 500.0 to 30.0, 500.0 to 200.0)
        val b = way("Phố B", 493.0 to 50.0, 0.0 to 50.0)
        val r = route(listOf(east, a, fork, b), 100.0 to 0.0, 50.0 to 50.0)!!
        assertEquals(listOf("L" to "Phố A", "L" to "Phố B", "D" to "Đích"), r.steps.map { it.code to it.name })
    }

    @Test fun wideMedianIsStillOneUTurn() {
        for (name in listOf("Đại lộ", "")) {
            val up = way(name, 40.0 to 0.0, 40.0 to 500.0, 40.0 to 1000.0, flags = 1)
            val down = way(name, 0.0 to 1000.0, 0.0 to 500.0, 0.0 to 0.0, flags = 1)
            val gap = way("", 40.0 to 500.0, 0.0 to 500.0)
            assertEquals("UD", route(listOf(up, down, gap), 40.0 to 300.0, 0.0 to 300.0, heading = 0.0)!!.codes())
        }
    }

    @Test fun slipRoadIsOneTurn() {
        val far = way("Dọc", 500.0 to -500.0, 500.0 to -30.0, 500.0 to 0.0, 500.0 to 500.0)
        val link = way("", 470.0 to 0.0, 500.0 to -30.0, cls = 7)       // bản đồ ghi là nhánh nối
        val lane = way("", 470.0 to 0.0, 500.0 to -30.0, flags = 1, cls = 11) // chỉ ghi là đường một chiều không tên
        val east = way("Ngang", 0.0 to 0.0, 470.0 to 0.0, 500.0 to 0.0, 1000.0 to 0.0)
        for (slip in listOf(link, lane)) {
            val r = route(listOf(east, far, slip), 100.0 to 0.0, 500.0 to -400.0)!!
            assertEquals("RD", r.codes())
            assertEquals("Dọc", r.steps[0].name)
        }
    }

    @Test fun streetThatBendsRightAfterTheTurnIsOneTurn() {
        val bent = way("Phố A", 500.0 to 0.0, 500.0 to 40.0, 300.0 to 200.0)
        val other = way("Phố B", 500.0 to 40.0, 700.0 to 40.0)
        assertEquals("LD", route(listOf(east, bent, other), 100.0 to 0.0, 320.0 to 184.0)!!.codes())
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

    @Test fun turnRightAfterAnotherIsToldTogether() {
        val a = way("Phố A", 500.0 to 0.0, 500.0 to 60.0)
        val b = way("Phố B", 500.0 to 60.0, 0.0 to 60.0)
        val s = session()
        s.setRoute(route(listOf(east, a, b), 100.0 to 0.0, 50.0 to 60.0)!!)
        assertEquals("Phố A, rồi rẽ trái", ofType("g").last()["n"])
        out.clear()
        s.setRoute(route(listOf(east, north), 100.0 to 0.0, 500.0 to 490.0)!!)
        assertEquals("chỗ rẽ sau còn xa thì thôi", "Dọc", ofType("g").last()["n"])
        out.clear()
        val ring = way("", 500.0 to 60.0, 520.0 to 80.0, 500.0 to 100.0, 480.0 to 80.0, 500.0 to 60.0, flags = 1 or 32)
        s.setRoute(route(listOf(east, a, ring, way("Phố C", 500.0 to 100.0, 500.0 to 400.0)), 100.0 to 0.0, 500.0 to 300.0)!!)
        assertEquals("câu ngắn cho vừa mặt đồng hồ", "Phố A, rồi vòng xuyến", ofType("g").last()["n"])
        out.clear()
        s.setRoute(route(listOf(east, north), 100.0 to 0.0, 500.0 to 60.0)!!)
        assertEquals("ngay sau đó là nơi đến", "Dọc, rồi tới nơi", ofType("g").last()["n"])
    }

    @Test fun exitOnFastRoadIsAnnouncedEarlier() {
        val r = route(listOf(way("Ngang", 0.0 to 0.0, 1500.0 to 0.0, 3000.0 to 0.0), way("Dọc", 1500.0 to 0.0, 1500.0 to 500.0)), 0.0 to 0.0, 1500.0 to 490.0)!!
        val s = session()
        s.setRoute(r)
        var first = -1
        for (f in NavSession.simulate(r, 0, 90.0)) {
            s.onFix(f)
            if (first < 0 && ofType("a").isNotEmpty()) first = ofType("g").last()["d"] as Int
        }
        assertTrue("$first", first in 450..550)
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
        assertTrue(ofType("r").last()["id"] != ofType("r").first()["id"])
    }

    /** Đồng hồ ghép khối theo số hiệu: hai chuyến trùng số thì nửa tuyến cũ dính vào tuyến mới. */
    @Test fun routeNumbersNeverRepeatBetweenTrips() {
        val r = route(listOf(east, north), 0.0 to 0.0, 500.0 to 490.0)!!
        repeat(3) { session().setRoute(r) }
        val ids = ofType("r").map { it["id"] as Int }
        assertEquals(3, ids.toSet().size)
        assertTrue("$ids phải khác cả lần chạy app trước, và vừa số 32 bit của đồng hồ", ids.all { it > 100_000_000 })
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

    @Test fun longRouteShapeFollowsTheCar() {
        // Đường 60 km uốn lượn: từng khúc phải bám sát, khúc sau gửi trước khi hết khúc trước.
        val pts = (0..1200).map { it * 50.0 to 200 * kotlin.math.sin(it / 6.0) }
        val r = route(listOf(way("Quốc lộ", *pts.toTypedArray(), cls = 2)), 0.0 to 0.0, pts.last())!!
        val s = session()
        s.setRoute(r)
        val rawEnds = ArrayList<Double>()
        for (f in NavSession.simulate(r, 0, 90.0)) {
            s.onFix(f)
            val q = ofType("r").last()["q"] as List<*>
            rawEnds.add((q[q.size - 1] as Int) / 1e5 - f.lon)
        }
        assertTrue(ofType("r").size > 4)
        assertTrue(ofType("r").all { (it["q"] as List<*>).size <= 120 })
        // Lúc nào phía trước cũng còn ít nhất vài km đường xanh, trừ đoạn cuối.
        assertTrue(rawEnds.dropLast(300).all { it > 0.02 })
        assertTrue(asked.isEmpty())
    }

    @Test fun longTripSkipsSmallRoadsInTheMiddle() {
        // Đường tắt nhỏ ở giữa ngắn hơn một chút nhưng không đáng xét; nếu là lối duy nhất thì vẫn phải tìm ra.
        fun line(name: String, x0: Int, x1: Int, y: Double, cls: Int) =
            way(name, *(x0..x1 step 1000).map { it.toDouble() to (if (it == x0 || it == x1) 0.0 else y) }.toTypedArray(), cls = cls)
        val a = line("QL1", 0, 25000, 0.0, 2)
        val b = line("QL2", 35000, 60000, 0.0, 2)
        val main = line("Vòng", 25000, 35000, 900.0, 2)
        val small = line("Tắt", 25000, 35000, 100.0, 11)
        val names = { r: Route, d: List<TestWay> -> r.ways.map { d[it].name }.toSet() }
        val both = listOf(a, b, main, small)
        assertEquals(setOf("QL1", "Vòng", "QL2"), names(route(both, 100.0 to 0.0, 59900.0 to 0.0)!!, both))
        val only = listOf(a, b, small)
        assertEquals(setOf("QL1", "Tắt", "QL2"), names(route(only, 100.0 to 0.0, 59900.0 to 0.0)!!, only))
    }

    @Test fun searchFindsFarTownByExactName() {
        val near = (1..30).map { Triple("Nhà hàng Hạ Long $it", 500.0 * it, 0.0) }
        val data = TestRoads.data(listOf(way("Trần Phú", 0.0 to 0.0, 100.0 to 0.0), way("Trần Phú", 90_000.0 to 0.0, 90_100.0 to 0.0)),
            places = near + Triple("Hạ Long", 130_000.0, 0.0))
        val s = PlaceSearch(data)
        assertEquals("Hạ Long", s.find("hạ long", lat(0.0), lon(0.0))[0].name)
        assertTrue(s.find("ha long", lat(0.0), lon(0.0)).take(8).any { it.name == "Hạ Long" })
        assertEquals(2, s.find("trần phú", lat(0.0), lon(0.0)).size)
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
