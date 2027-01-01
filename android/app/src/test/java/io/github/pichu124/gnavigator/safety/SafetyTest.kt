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

class SafetyTest {
    private fun lat(y: Double) = TestRoads.lat(y)
    private fun lon(x: Double) = TestRoads.lon(x)

    private fun data(ways: List<TestWay>, cams: List<Triple<Double, Double, Int>> = emptyList()) = TestRoads.data(ways, cams)

    private val out = mutableListOf<Map<String, Any>>()
    private fun alerts() = out.filter { it["k"] == "a" }.map { it["p"] }

    /** Chạy về phía bắc từ y0, mỗi giây một điểm. */
    private fun SafetyEngine.driveNorth(x: Double, y0: Double, kmh: Int, seconds: Int, t0: Long = 0): Double {
        val v = kmh / 3.6
        for (i in 0 until seconds) onFix(Fix(lat(y0 + v * i), lon(x), t0 + i * 1000L, v, 0.0, 5.0))
        return y0 + v * seconds
    }

    private val north = TestWay("Đường Bắc", 0, 50, 2, 0.0 to 0.0, 0.0 to 3000.0)

    @Test fun readsLimitAndRoadName() {
        val e = SafetyEngine(data(listOf(north)), Vehicle.CAR, out::add)
        e.driveNorth(5.0, 0.0, 40, 5)
        assertEquals(Limit(50, 2), e.limit)
        assertEquals("Đường Bắc", e.road)
        assertFalse(e.over)
    }

    /** Mới bấm Bắt đầu, xe chưa chạy hẳn: hướng GPS chưa tin được, nhưng tuyến cho biết đang ở đường nào. */
    @Test fun followingARouteShowsTheLimitBeforeTheCarGetsGoing() {
        val cross = TestWay("Đường Ngang", 0, 30, 2, -500.0 to 100.0, 500.0 to 100.0)
        fun crawl(kmh: Double, vararg p: Pair<Double, Double>, way: Int): SafetyEngine {
            val e = SafetyEngine(data(listOf(north, cross)), Vehicle.CAR, out::add)
            if (p.isNotEmpty()) e.planned = Planned(p.map { lat(it.second) }.toDoubleArray(), p.map { lon(it.first) }.toDoubleArray(),
                intArrayOf(way), doubleArrayOf(0.0, 1000.0), 100.0, true)
            repeat(3) { e.onFix(Fix(lat(100.0), lon(4.0), it * 1000L, kmh / 3.6, 200.0 + it * 50, 5.0)) }
            return e
        }
        assertEquals(Limit(50, 2), crawl(4.0, 0.0 to 0.0, 0.0 to 1000.0, way = 0).limit)
        assertEquals(Limit(50, 2), crawl(0.0, 0.0 to 0.0, 0.0 to 1000.0, way = 0).limit)
        assertEquals(Limit(30, 2), crawl(4.0, -100.0 to 100.0, 500.0 to 100.0, way = 1).limit)
        assertEquals("không có tuyến thì chưa đoán", Limit.UNKNOWN, crawl(4.0, way = 0).limit)
    }

    @Test fun crossingRoadIsIgnored() {
        val cross = TestWay("Đường Ngang", 0, 30, 2, -500.0 to 200.0, 500.0 to 200.0)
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
        val above = TestWay("Trên cao", 2, 80, 2, 0.0 to 0.0, 0.0 to 3000.0)
        val below = TestWay("Bên dưới", 0, 60, 2, 8.0 to 0.0, 8.0 to 3000.0)
        val e = SafetyEngine(data(listOf(above, below)), Vehicle.MOTORCYCLE, out::add)
        e.driveNorth(1.0, 0.0, 40, 5)
        assertEquals(60, e.limit.kmh)
    }

    @Test fun carBetweenTwoStackedRoadsShowsLowerAndWarnsAboveHigher() {
        val above = TestWay("Trên cao", 2, 80, 2, 0.0 to 0.0, 0.0 to 3000.0)
        val below = TestWay("Bên dưới", 0, 60, 2, 4.0 to 0.0, 4.0 to 3000.0)
        val m = RoadMatcher(data(listOf(above, below)), Vehicle.CAR)
        assertEquals(Limit(60, 1, 80), m.match(Fix(lat(100.0), lon(2.0), 0, 10.0, 0.0, 5.0), 0.0)!!.limit)
        val e = SafetyEngine(data(listOf(above, below)), Vehicle.CAR, out::add)
        val y = e.driveNorth(2.0, 0.0, 75, 10)
        assertFalse(e.over)
        e.driveNorth(2.0, y, 90, 5, 10_000)
        assertTrue(e.over)
    }

    @Test fun onewayAgainstTravelIsNotMatched() {
        val e = RoadMatcher(data(listOf(TestWay("Ngược", 1, 50, 2, 0.0 to 1000.0, 0.0 to 0.0))), Vehicle.CAR)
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

    @Test fun doubtfulCameraIsShownApartAndVibratesLikeOthers() {
        // 2 = chưa chắc, 3 = chưa chắc và đo tốc độ
        val slow = SafetyEngine(data(listOf(north), listOf(Triple(0.0, 600.0, 2))), Vehicle.CAR, out::add)
        slow.driveNorth(0.0, 200.0, 40, 15)
        assertEquals("không vượt tốc độ thì không rung", emptyList<Any?>(), alerts())
        val radar = SafetyEngine(data(listOf(north), listOf(Triple(0.0, 600.0, 3))), Vehicle.CAR, out::add)
        radar.driveNorth(0.0, 200.0, 40, 15)
        assertEquals("đo tốc độ thì luôn rung", listOf("K"), alerts())
        out.clear()
        val e = SafetyEngine(data(listOf(north), listOf(Triple(0.0, 600.0, 2))), Vehicle.CAR, out::add)
        e.driveNorth(0.0, 200.0, 70, 15)
        assertEquals(listOf("V", "K"), alerts())
        val s = out.last { it["k"] == "s" }
        assertEquals(-1, s["cam"])
        assertTrue(s["cu"] as Int in 0..500)
        assertTrue("bản đồ của đồng hồ chỉ có một kiểu ghim", out.filter { it["k"] == "p" }.all { (it["q"] as List<*>).isEmpty() })
    }

    @Test fun spotWithFrequentFinesIsAnnouncedAsSuch() {
        // 11 = đo tốc độ, chưa chắc, chỗ hay phạt
        val e = SafetyEngine(data(listOf(north), listOf(Triple(0.0, 600.0, 11))), Vehicle.CAR, out::add)
        e.driveNorth(0.0, 200.0, 40, 15)
        assertEquals("rung kể cả khi không vượt tốc độ", listOf("K"), alerts())
        val s = out.last { it["k"] == "s" }
        assertEquals(-1, s["cam"])
        assertTrue(s["cu"] as Int in 0..500)
        assertEquals(true, s["cs"])
        assertTrue("đồng hồ chỉ có một kiểu ghim", out.filter { it["k"] == "p" }.all { (it["q"] as List<*>).isEmpty() })
    }

    @Test fun spotIsWarnedEvenWithACertainCameraNearby() {
        val e = SafetyEngine(data(listOf(north), listOf(Triple(0.0, 500.0, 0), Triple(0.0, 550.0, 11))), Vehicle.CAR, out::add)
        e.driveNorth(0.0, 200.0, 40, 15)
        assertTrue(e.cameraM > 0)
        assertEquals("camera thường không được che mất chỗ hay phạt tốc độ", listOf("K"), alerts())
    }

    @Test fun ordinaryDoubtfulCameraIsNotCalledASpot() {
        val e = SafetyEngine(data(listOf(north), listOf(Triple(0.0, 600.0, 3))), Vehicle.CAR, out::add)
        e.driveNorth(0.0, 200.0, 40, 15)
        assertFalse(out.last { it["k"] == "s" }.containsKey("cs"))
    }

    @Test fun headingBitsAreNotMistakenForASpot() {
        // chiều đi 11,25 độ có bit 8 giống cờ chỗ hay phạt
        val d = data(listOf(north), listOf(Triple(0.0, 600.0, 3 or 4 or (1 shl 3)), Triple(0.0, 900.0, 11)))
        assertEquals(listOf(false, true), d.cameras.map { it.isSpot })
        assertEquals(listOf(11.25, null), d.cameras.map { it.heading })
    }

    @Test fun certainCameraHidesDoubtfulOne() {
        val e = SafetyEngine(data(listOf(north), listOf(Triple(0.0, 400.0, 2), Triple(0.0, 500.0, 0))), Vehicle.CAR, out::add)
        e.driveNorth(0.0, 300.0, 36, 1)
        assertEquals(200, e.cameraM)
        assertEquals(-1, e.maybeCameraM)
        e.driveNorth(0.0, 510.0, 36, 1, 20_000)
        assertEquals(listOf(-1, -1), listOf(e.cameraM, e.maybeCameraM))
    }

    @Test fun cameraForTheOtherDirectionIsIgnored() {
        fun kind(deg: Int) = 1 or 4 or ((deg / 11.25).roundToInt() shl 3)
        val e = SafetyEngine(data(listOf(north), listOf(Triple(10.0, 600.0, kind(180)), Triple(0.0, 700.0, kind(10)))), Vehicle.CAR, out::add)
        e.driveNorth(0.0, 400.0, 36, 1)
        assertEquals(300, e.cameraM)
    }

    @Test fun cameraBehindABendIsSeenAndMeasuredAlongTheRoad() {
        val bend = TestWay("Đường Cong", 0, 50, 2, 0.0 to 0.0, 0.0 to 300.0, 100.0 to 400.0, 300.0 to 400.0)
        val e = SafetyEngine(data(listOf(bend), listOf(Triple(200.0, 400.0, 0))), Vehicle.CAR, out::add)
        e.driveNorth(0.0, 100.0, 36, 1)
        assertEquals(200 + 141 + 100, e.cameraM)
    }

    @Test fun cameraIsFollowedAcrossRoadPiecesButNotOntoSideRoads() {
        val ways = listOf(
            TestWay("Đường Bắc", 0, 50, 2, 0.0 to 0.0, 0.0 to 300.0),
            TestWay("Đường Bắc", 0, 50, 2, 20.0 to 600.0, 0.0 to 300.0), // vẽ ngược chiều
            TestWay("Đường Chéo", 0, 50, 2, 0.0 to 300.0, 250.0 to 600.0),
        )
        fun seen(cx: Double, cy: Double) = SafetyEngine(data(ways, listOf(Triple(cx, cy, 0))), Vehicle.CAR, out::add)
            .also { it.driveNorth(0.0, 150.0, 36, 1) }.cameraM
        assertEquals(400, seen(17.0, 550.0) / 10 * 10)
        assertEquals("camera trên đường chéo", -1, seen(180.0, 550.0))
    }

    @Test fun fastDriverIsWarnedEarlier() {
        val e = SafetyEngine(data(listOf(TestWay("Cao tốc", 1, 120, 2, 0.0 to 0.0, 0.0 to 3000.0)), listOf(Triple(0.0, 1000.0, 1))), Vehicle.CAR, out::add)
        e.driveNorth(0.0, 540.0, 108, 1) // còn 460 m: hơn 15 giây
        assertEquals(emptyList<Any?>(), alerts())
        e.driveNorth(0.0, 560.0, 108, 1, 1_000)
        assertEquals(listOf("K"), alerts())
    }

    @Test fun poorGpsIsIgnored() {
        val e = SafetyEngine(data(listOf(north)), Vehicle.CAR, out::add)
        e.onFix(Fix(lat(0.0), lon(0.0), 0, 10.0, 0.0, 80.0))
        assertTrue(out.isEmpty())
    }

    @Test fun fixWithoutSpeedKeepsLastSpeedForAWhile() {
        val e = SafetyEngine(data(listOf(north)), Vehicle.CAR, out::add)
        val y = e.driveNorth(5.0, 0.0, 40, 5)
        fun wifi(t: Long) = e.onFix(Fix(lat(y), lon(5.0), t, null, null, 30.0))
        wifi(12_000)
        assertEquals("vừa mất GPS", 40, e.speedKmh)
        wifi(15_000)
        assertEquals("lâu quá thì không đoán nữa", 0, e.speedKmh)
    }

    @Test fun fixWithoutSpeedDoesNotMoveToAnotherRoad() {
        val service = TestWay("Đường gom", 0, 30, 2, 30.0 to 0.0, 30.0 to 3000.0)
        val e = SafetyEngine(data(listOf(north, service)), Vehicle.CAR, out::add)
        val y = e.driveNorth(0.0, 0.0, 45, 10)
        for (i in 0 until 5) e.onFix(Fix(lat(y + 12.0 * i), lon(30.0), 10_000L + i * 1000, null, null, 30.0))
        assertEquals(Limit(50, 2), e.limit)
        assertFalse(e.over)
        assertEquals(emptyList<Any?>(), alerts())
    }

    @Test fun nearbyCamerasAreSentOncePerStretch() {
        val e = SafetyEngine(data(listOf(north), listOf(Triple(0.0, 600.0, 0), Triple(0.0, 9000.0, 0))), Vehicle.CAR, out::add)
        e.driveNorth(0.0, 0.0, 36, 20)
        val p = out.filter { it["k"] == "p" }
        assertEquals(1, p.size)
        assertEquals(2, (p[0]["q"] as List<*>).size)
    }

    /** Đường truyền 3,5 giây một tin, 80 km/h: danh sách mất chừng nửa phút mới sang tới nơi, camera phải có từ trước đó. */
    @Test fun camerasAreSentBeforeTheyAreNeeded() {
        val cameras = (1..30).map { Triple(0.0, it * 300.0, 0) }
        val e = SafetyEngine(data(listOf(TestWay("A", 0, 80, 2, 0.0 to 0.0, 0.0 to 12_000.0)), cameras), Vehicle.CAR, out::add)
        e.linkMs = { 3_500 }
        val sent = ArrayList<Pair<Int, List<Int>>>()
        for (t in 0..300) {
            out.clear()
            e.onFix(Fix(lat(t * 22.2), lon(0.0), t * 1000L, 22.2, 0.0, 5.0))
            @Suppress("UNCHECKED_CAST")
            out.filter { it["k"] == "p" }.forEach { sent.add(t to it["q"] as List<Int>) }
            val onWatch = sent.lastOrNull { it.first <= t - 25 }?.second ?: continue
            for ((_, y) in cameras) if (y - t * 22.2 in 0.0..600.0) assertTrue("giây $t, camera ở $y", onWatch.any { Math.abs(it - lat(y) * 1e5) < 2 })
        }
        assertTrue("${sent.size} lần", sent.size in 2..12)
    }

    @Test fun cameraListIsNotRepeatedWhenNothingIsNew() {
        val e = SafetyEngine(data(listOf(north), listOf(Triple(0.0, 600.0, 0))), Vehicle.CAR, out::add)
        e.driveNorth(0.0, 0.0, 36, 130)
        assertEquals(1, out.count { it["k"] == "p" })
    }

    @Test fun demoDriveGoesOverLimitAndReachesCamera() {
        val a = TestWay("Đường Một", 1, 50, 2, 0.0 to 0.0, 0.0 to 700.0)
        val b = TestWay("Đường Một", 1, 50, 2, 0.0 to 700.0, 0.0 to 1500.0)
        val d = data(listOf(a, b), listOf(Triple(0.0, 1400.0, 0)))
        val route = DemoDrive.route(d, Vehicle.CAR)!!
        assertEquals(1500.0, DemoDrive.length(route.points), 5.0)
        val e = SafetyEngine(d, Vehicle.CAR, out::add)
        DemoDrive.fixes(route, 0).forEach(e::onFix)
        assertTrue("V" in alerts() && "K" in alerts())
        assertTrue(out.any { it["k"] == "s" && it["o"] == true })
    }

    @Test fun stateCarriesPositionAndHeadingEverySecond() {
        val e = SafetyEngine(data(listOf(TestWay("A", 0, 50, 2, 0.0 to 0.0, 0.0 to 1000.0))), Vehicle.CAR) { out.add(it) }
        e.driveNorth(0.0, 0.0, 36, 10)
        val s = out.filter { it["k"] == "s" }
        assertTrue("${s.size}", s.size >= 9)
        assertEquals(0, s.last()["h"])
        assertEquals((lon(0.0) * 1e5).roundToInt(), s.last()["x"])
        val north = s.map { it["y"] as Int }
        assertEquals("phải tiến đều về bắc", north.sorted(), north)
        assertTrue(north.last() - north.first() in 70..100) // 90 m, mỗi đơn vị 1,1 m
    }

    @Test fun standingStillDoesNotKeepSending() {
        val e = SafetyEngine(data(listOf(TestWay("A", 0, 50, 2, 0.0 to 0.0, 0.0 to 1000.0))), Vehicle.CAR) { out.add(it) }
        val y = e.driveNorth(0.0, 0.0, 36, 5)
        for (n in 0 until 30) e.onFix(Fix(lat(y + n % 3), lon((n % 2) * 1.5), 6_000L + n * 1000, 0.0, null, 5.0))
        val still = out.filter { it["k"] == "s" && it["kmh"] == 0 }
        assertTrue("${still.size}", still.size <= 2)
        assertEquals("giữ hướng cũ khi đứng yên", 0, still.last()["h"])
    }

    @Test fun trafficLightsOfOneCrossingAreOnePlace() {
        val road = TestWay("Ngang", 0, 50, 2, 0.0 to 0.0, 1000.0 to 0.0)
        val d = TestRoads.data(listOf(road), lights = listOf(100.0 to 0.0, 130.0 to 0.0, 115.0 to 20.0, 600.0 to 0.0))
        assertEquals(2, d.lights.size)
        assertEquals("ở giữa các cột", TestRoads.lon(115.0), d.lights.minOf { it.second }, 2e-6)
        assertEquals("tệp cũ chưa có đèn vẫn đọc được", 0, TestRoads.data(listOf(road)).lights.size)
    }
}
