package io.github.pichu124.gnavigator.safety

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Camera thuộc đường nào, và chuyện gì xảy ra khi mất vị trí, khi đứng yên, khi thay gói giữa chuyến. */
class CameraOwnerTest {
    private val out = ArrayList<Map<String, Any>>()
    private var t = 0L
    private val own = way("Đường gom", 0.0)
    private fun way(name: String, x: Double, flags: Int = 1, north: Boolean = true, roadClass: Int = 6) =
        if (north) TestWay(name, flags, 50, 2, x to 0.0, x to 3000.0, roadClass = roadClass)
        else TestWay(name, flags, 50, 2, x to 3000.0, x to 0.0, roadClass = roadClass)
    private fun alerts() = out.filter { it["k"] == "a" }.map { it["p"] }
    private fun states() = out.filter { it["k"] == "s" }

    private fun SafetyEngine.at(y: Double, kmh: Double, x: Double = 0.0, bearing: Double? = 0.0) {
        onFix(Fix(TestRoads.lat(y), TestRoads.lon(x), t, kmh / 3.6, bearing, 5.0))
        t += 1000
    }

    /** Mét tới camera ở (cx, 1000) khi xe ở y = 750 trên đường gom. */
    private fun seen(cx: Double, vararg others: TestWay, v: Vehicle = Vehicle.MOTORCYCLE, kind: Int = 1): Int {
        val e = SafetyEngine(TestRoads.data(listOf(own) + others, listOf(Triple(cx, 1000.0, kind))), v, out::add)
        for (i in 0..5) e.at(700.0 + i * 10, 36.0)
        return e.cameraM
    }

    @Test fun cameraOfTheHighwayIsNotForTheServiceRoad() {
        assertEquals("cao tốc cấm xe máy ngay chỗ camera", -1, seen(33.0, way("Cao tốc", 33.0, flags = 1 or 2)))
        assertTrue("rung", alerts().isEmpty())
    }

    /** Lối chui, đường nhánh chạy sát cao tốc: máy đo ghi đúng trên tim cao tốc thì vẫn không phải của mình. */
    @Test fun cameraOnTheHighwayIsNotForTheRampBesideIt() {
        val highway = way("Cao tốc", 20.0, flags = 1 or 2, roadClass = 0)
        assertEquals(-1, seen(20.0, highway))
        assertTrue("lệch ít thì vẫn báo, kẻo sót", seen(10.0, way("Cao tốc", 10.0, roadClass = 0)) > 0)
    }

    /** Camera đèn đỏ ở nút nằm gần đường song song hơn vẫn là của cả nút; giữa hai nút thì của đường kia. */
    @Test fun junctionCameraIsForBothRoads() {
        val cross = TestWay("Phố Ngang", 0, 50, 2, -200.0 to 1000.0, 500.0 to 1000.0)
        assertTrue(seen(33.0, way("Đường chính", 33.0), cross, kind = 0) > 0)
        assertEquals(-1, seen(33.0, way("Đường chính", 33.0), kind = 0))
    }

    @Test fun nearCameraIsAlwaysKept() = assertTrue("toạ độ lệch chừng này là thường", seen(22.0, way("Cao tốc", 24.0)) > 0)

    @Test fun cameraBetweenTheRoadsIsKept() = assertTrue(seen(28.0, way("Cao tốc", 45.0)) > 0)

    @Test fun otherSideOfTheSameRoadDoesNotTakeTheCamera() = assertTrue(seen(33.0, way("Chiều kia", 33.0, north = false)) > 0)

    @Test fun flyoverAndCrossStreetDoNotTakeTheCamera() {
        val cross = TestWay("Phố Ngang", 0, 50, 2, 33.0 to 1000.0, 500.0 to 1000.0)
        assertTrue(seen(33.0, cross) > 0)
    }

    @Test fun alleyDoesNotTakeTheCamera() = assertTrue(seen(33.0, way("Ngõ", 33.0, flags = 64)) > 0)

    @Test fun lostFixClearsTheNumbersOnce() {
        val e = SafetyEngine(TestRoads.data(listOf(own), listOf(Triple(0.0, 1000.0, 1))), Vehicle.CAR, out::add)
        for (i in 0..12) e.at(700.0 + i * 20, 72.0)
        assertTrue(e.over && e.cameraM > 0)
        out.clear()
        repeat(3) { e.lostFix(t + 10_000 + it * 3_000) }
        val s = states().single()
        assertEquals(listOf<Any?>(-1, -1, -1, false, 0), listOf("kmh", "cam", "cu", "o", "lim").map { s[it] })
        assertTrue("chỗ cuối cùng vẫn giữ cho bản đồ", s.containsKey("y") && s.containsKey("x"))
        assertFalse(e.over)
        assertEquals(listOf(0, -1, -1), listOf(e.speedKmh, e.cameraM, e.maybeCameraM))
        t += 30_000
        e.at(700.0, 36.0); e.at(710.0, 36.0)
        assertEquals(36, states().last()["kmh"])
        assertTrue(e.cameraM > 0)
    }

    @Test fun lostFixBeforeAnyPositionStillTellsTheWatch() {
        SafetyEngine(TestRoads.data(listOf(own)), Vehicle.CAR, out::add).lostFix(10_000)
        assertEquals(-1, states().single()["kmh"])
        assertFalse("chưa biết ở đâu thì đừng bịa toạ độ", states().single().containsKey("y"))
    }

    @Test fun noVibrationUntilMoving() {
        val e = SafetyEngine(TestRoads.data(listOf(own), listOf(Triple(0.0, 1000.0, 1))), Vehicle.CAR, out::add)
        for (i in 0..5) e.at(550.0 + i * 10, 36.0) // còn 400 m: chưa tới lúc rung
        for (i in 0..200) e.at(600.0 + i * 1.5, 5.4)
        assertTrue("bò trong đám kẹt xe", e.cameraM in 80..120)
        assertEquals(emptyList<Any?>(), alerts())
        e.at(905.0, 36.0)
        assertEquals("chạy lại thì rung", listOf("K"), alerts())
    }

    /** Đang bò mà hết khúc đường này sang khúc kế tiếp thì vẫn biết mình ở trên đường. */
    @Test fun crawlingOntoTheNextPieceKeepsTheRoad() {
        val bend = listOf(TestWay("Đường Cong", 0, 50, 2, 0.0 to 0.0, 0.0 to 300.0),
            TestWay("Đường Cong", 0, 50, 2, 0.0 to 300.0, 0.0 to 500.0, 100.0 to 600.0, 600.0 to 600.0))
        val e = SafetyEngine(TestRoads.data(bend, listOf(Triple(200.0, 600.0, 0))), Vehicle.CAR, out::add)
        for (i in 0..5) e.at(220.0 + i * 10, 36.0)
        for (i in 0..100) e.at(270.0 + i * 1.5, 5.4)
        assertTrue("${e.cameraM}", e.cameraM in 280..350)
    }

    /** Số thứ tự camera của gói đổi nghĩa khi gói được thay giữa chuyến. */
    @Test fun replacedPackNeitherRepeatsNorSwallowsAlerts() {
        val d = TestRoads.data(listOf(own))
        fun pack(vararg y: Double) = SignPack("", emptyList(), y.map { TestRoads.lat(it) to TestRoads.lon(0.0) })
        d.use(pack(1000.0, 2000.0))
        val e = SafetyEngine(d, Vehicle.CAR, out::add)
        var y = 600.0
        while (y < 900) { e.at(y, 72.0); y += 20 }
        assertEquals(1, alerts().count { it == "K" })
        d.use(pack(2000.0)) // camera ở 2000 giờ mang số của camera vừa rung
        while (y < 1950) { e.at(y, 72.0); y += 20 }
        assertEquals(2, alerts().count { it == "K" })
        d.use(pack(500.0, 2000.0))
        while (y < 1990) { e.at(y, 72.0); y += 20 }
        assertEquals(2, alerts().count { it == "K" })
    }
}
