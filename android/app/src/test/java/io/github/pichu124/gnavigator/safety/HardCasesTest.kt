package io.github.pichu124.gnavigator.safety

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.roundToInt

/** Những tình huống khó của phần cảnh báo camera, giới hạn tốc độ, khớp đường và tệp hỏng. Loại camera: 0 chắc, 1 đo tốc độ, 2 chưa chắc, 3 chưa chắc đo tốc độ, 11 chỗ hay phạt. */
class HardCasesTest {
    private val north = TestWay("Đường Bắc", 0, 50, 2, 0.0 to 0.0, 0.0 to 3000.0)
    private val said = ArrayList<Pair<Double, String>>() // (y lúc đọc, câu)
    private val out = ArrayList<Map<String, Any>>()
    private var t = 0L
    private var y = 0.0
    private fun alerts() = out.filter { it["k"] == "a" }.map { it["p"] }

    private fun engine(ways: List<TestWay>, cams: List<Triple<Double, Double, Int>> = emptyList(), v: Vehicle = Vehicle.CAR, maybe: Boolean = true) =
        SafetyEngine(TestRoads.data(ways, cams), v, out::add).also { e ->
            e.speak = { said.add(y to it.text) }
            e.speaksMaybe = maybe
        }

    private fun SafetyEngine.fix(x: Double, yy: Double, kmh: Double, bearing: Double? = 0.0, acc: Double = 5.0, dt: Long = 1000) {
        y = yy
        onFix(Fix(TestRoads.lat(yy), TestRoads.lon(x), t, kmh / 3.6, bearing, acc))
        t += dt
    }
    private fun SafetyEngine.drive(from: Double, to: Double, kmh: Double = 36.0, x: Double = 0.0) {
        var p = from
        while (p < to) { fix(x, p, kmh); p += kmh / 3.6 }
    }
    private fun toward(deg: Int, base: Int = 0) = base or 4 or ((deg / 11.25).roundToInt() shl 3)

    // --- giọng nói ---

    @Test fun certainCameraBeforeASpotIsSpoken() {
        engine(listOf(north), listOf(Triple(0.0, 1000.0, 0), Triple(0.0, 1150.0, 11))).drive(100.0, 1300.0)
        assertTrue("$said", said.any { "có camera phạt nguội" in it.second && it.first < 950 })
        assertTrue("$said", said.any { "hay phạt" in it.second })
    }

    @Test fun silencedDoubtfulCameraDoesNotMuteTheCertainOne() {
        engine(listOf(north), listOf(Triple(0.0, 1000.0, 3), Triple(0.0, 1150.0, 0)), maybe = false).drive(100.0, 1300.0)
        assertTrue("$said", said.any { "có camera phạt nguội" in it.second && it.first <= 900 })
    }

    @Test fun speedCameraRightAfterAnOrdinaryOneIsSpoken() {
        engine(listOf(north), listOf(Triple(0.0, 1000.0, 0), Triple(0.0, 1050.0, 1))).drive(100.0, 1300.0)
        assertTrue("$said", said.any { "đo tốc độ" in it.second })
    }

    @Test fun eachCameraIsSpokenOnceDespiteGpsJumps() {
        val e = engine(listOf(north), listOf(Triple(0.0, 1000.0, 0)))
        e.drive(600.0, 900.0); e.fix(0.0, 700.0, 36.0); e.fix(5.0, 720.0, 36.0)
        t += 40_000
        e.drive(910.0, 1100.0); e.fix(0.0, 980.0, 36.0); e.drive(1100.0, 1200.0)
        assertEquals("$said", 1, said.size)
    }

    @Test fun waitingInFrontOfACameraDoesNotRepeat() {
        val e = engine(listOf(north), listOf(Triple(0.0, 1000.0, 1)))
        e.drive(600.0, 960.0)
        repeat(120) { e.fix((it % 3) - 1.0, 960.0 + it % 4, 0.0, (it * 77 % 360).toDouble()) }
        e.drive(962.0, 1200.0)
        assertEquals("$said", 1, said.size)
        assertEquals(listOf("K"), alerts())
    }

    /** GPS kém, máy chỉ còn vị trí theo Wi-Fi: đủ để biết sắp tới chỗ đo tốc độ, nhưng không có tốc độ. */
    private fun wifiToCamera(standMs: Long) {
        val e = engine(listOf(north), listOf(Triple(0.0, 1000.0, 1)))
        e.drive(100.0, 500.0)
        t += standMs
        var p = 510.0
        while (p < 900) { e.onFix(Fix(TestRoads.lat(p), TestRoads.lon(0.0), t, null, null, 20.0)); t += 1000; p += 10 }
    }

    @Test fun speedCameraStillBuzzesWithoutSpeed() {
        wifiToCamera(0)
        assertEquals(listOf("K"), alerts())
    }

    @Test fun parkedOnWifiDoesNotBuzz() {
        wifiToCamera(10 * 60_000)
        assertEquals(emptyList<String>(), alerts())
    }

    @Test fun twoCamerasApartAreBothSpoken() {
        engine(listOf(north), listOf(Triple(0.0, 1000.0, 0), Triple(0.0, 1200.0, 0))).drive(100.0, 1300.0)
        assertEquals("$said", 2, said.size)
    }

    // --- camera có thuộc đường mình không ---

    @Test fun cameraOnTheParallelRoadIsNotOurs() {
        val other = TestWay("Đường Song Song", 0, 50, 2, 32.0 to 0.0, 32.0 to 3000.0)
        val e = engine(listOf(north, other), listOf(Triple(32.0, 1000.0, 0)))
        e.drive(700.0, 760.0)
        assertEquals(-1, e.cameraM)
    }

    @Test fun oneWayCameraBehindABendIsSeenWithoutARoute() {
        val bend = TestWay("Đường Cong", 0, 50, 2, 0.0 to 0.0, 0.0 to 300.0, 100.0 to 400.0, 600.0 to 400.0)
        val e = engine(listOf(bend), listOf(Triple(200.0, 400.0, toward(90, 1))))
        e.drive(150.0, 180.0)
        assertEquals("130 m tới khúc cua, 141 m đường chéo, 100 m nữa", 371, e.cameraM)
    }

    @Test fun cameraFacingTheOtherWayBehindABendIsIgnored() {
        val bend = TestWay("Đường Cong", 0, 50, 2, 0.0 to 0.0, 0.0 to 300.0, 100.0 to 400.0, 600.0 to 400.0)
        // Hướng về bắc trên khúc đi về đông: hướng đi lúc này trùng, nhưng ở chỗ camera thì không.
        val e = engine(listOf(bend), listOf(Triple(300.0, 400.0, toward(270))))
        e.drive(150.0, 180.0)
        assertEquals(-1, e.cameraM)
    }

    @Test fun turningAroundBringsTheOtherCameraIn() {
        val e = engine(listOf(north), listOf(Triple(0.0, 1000.0, toward(180))))
        e.drive(700.0, 1300.0)
        assertTrue("$said", said.isEmpty())
        var p = 1290.0
        while (p > 1050) { e.fix(0.0, p, 36.0, 180.0); p -= 10 }
        assertEquals("$said", 1, said.size)
    }

    @Test fun standingStillKeepsTheCameraBehindTheBend() {
        val bend = TestWay("Đường Cong", 0, 50, 2, 0.0 to 0.0, 0.0 to 300.0, 100.0 to 400.0, 600.0 to 400.0)
        val e = engine(listOf(bend), listOf(Triple(200.0, 400.0, 0)))
        e.drive(150.0, 250.0)
        assertTrue(e.cameraM > 0)
        e.fix(0.0, 250.0, 0.0, null)
        assertTrue("đứng yên: ${e.cameraM}", e.cameraM > 0)
    }

    @Test fun standingStillDoesNotShowTheCameraAcrossTheBlock() {
        // Đường cong sang đông; thẳng phía trước, bên kia khu nhà, là phố khác có camera.
        val bend = TestWay("Đường Cong", 0, 50, 2, 0.0 to 0.0, 0.0 to 300.0, 100.0 to 350.0, 600.0 to 350.0)
        val far = TestWay("Phố Khác", 0, 50, 2, -300.0 to 600.0, 300.0 to 600.0)
        val e = engine(listOf(bend, far), listOf(Triple(0.0, 600.0, 0)))
        e.drive(150.0, 250.0)
        assertEquals(-1, e.cameraM)
        e.fix(0.0, 250.0, 0.0, null)
        assertEquals("đứng yên", -1, e.cameraM)
    }

    @Test fun standingStillKeepsTheSignAhead() {
        val d = TestRoads.data(listOf(north))
        d.use(SignPack("", listOf(RoadSign(TestRoads.lat(500.0), TestRoads.lon(4.0), SignKind.NO_LEFT, 0, 0.0, false)), emptyList()))
        val e = SafetyEngine(d, Vehicle.CAR) {}
        e.drive(400.0, 450.0)
        assertEquals(1, e.signs.size)
        e.fix(0.0, 450.0, 0.0, null)
        assertEquals("đứng yên", 1, e.signs.size)
    }

    // --- giới hạn tốc độ ---

    @Test fun limitFollowsShortStretches() {
        val ways = (0 until 10).map { TestWay("Đường Bắc", 0, if (it % 2 == 0) 50 else 80, 2, 0.0 to it * 100.0, 0.0 to (it + 1) * 100.0) }
        val e = engine(ways)
        for (i in 0 until 10) { e.drive(i * 100.0 + 5, i * 100.0 + 95); assertEquals("khúc $i", if (i % 2 == 0) 50 else 80, e.limit.kmh) }
    }

    @Test fun oneGpsJumpChangesNothing() {
        val other = TestWay("Đường Khác", 0, 30, 2, 200.0 to 0.0, 200.0 to 3000.0)
        val e = engine(listOf(north, other))
        e.drive(0.0, 200.0, 45.0); e.fix(200.0, 210.0, 45.0); e.drive(220.0, 400.0, 45.0)
        assertEquals(50, e.limit.kmh)
        assertTrue(alerts().isEmpty())
    }

    @Test fun comesBackAfterALongGap() {
        val e = engine(listOf(north), listOf(Triple(0.0, 2000.0, 0)))
        e.drive(0.0, 200.0)
        t += 60_000
        e.drive(1600.0, 1800.0)
        assertEquals(50, e.limit.kmh); assertEquals(36, e.speedKmh); assertEquals(1, said.size)
        assertTrue(e.cameraM in 190..220)
    }

    @Test fun speedingRemindsEveryFifteenSeconds() {
        engine(listOf(north)).drive(0.0, 1200.0, 72.0) // 60 giây
        assertTrue("${alerts()}", alerts().size in 3..5)
    }

    @Test fun headingSentIsBelow360() {
        val e = engine(listOf(north))
        for (b in listOf(359.4, 359.6, 359.99, 0.0, 0.4)) e.fix(0.0, y + 10, 36.0, b)
        val h = out.filter { it["k"] == "s" }.map { it["h"] as Int }
        assertTrue("$h", h.all { it in 0..359 })
        assertEquals("bắc lệch vài phần mười độ vẫn khớp đường", 50, e.limit.kmh)
    }

    @Test fun placesOutsideTheMapAreHarmless() {
        val e = engine(listOf(north), listOf(Triple(0.0, 100.0, 0)))
        for ((la, lo) in listOf(10.7 to 106.7, 0.0 to 0.0, 89.9 to 179.99, -89.9 to -179.99, 21.0 to 105.8))
            repeat(3) { e.onFix(Fix(la, lo, t, 15.0, 0.0, 5.0)); t += 1000 }
        assertEquals(50, e.limit.kmh)
    }

    // --- gói biển ---

    private val pack = System.getenv("GNAV_SIGNS")?.let(::File)

    @Test fun cutPackIsRefused() {
        assumeTrue(pack?.exists() == true)
        val b = pack!!.readBytes()
        val r = Random(1)
        val whole = SignPack.parse(b)
        for (n in (0..200) + List(500) { r.nextInt(b.size) }) {
            val x = runCatching { SignPack.parse(b.copyOf(n)) }
            if (x.isSuccess) { assertEquals("cắt còn $n/${b.size} mà vẫn nhận", whole.limits.size, x.getOrThrow().limits.size) }
            else assertTrue("${x.exceptionOrNull()}", x.exceptionOrNull() is IllegalArgumentException && x.exceptionOrNull()!!.message != null)
        }
    }

    @Test fun garbledPackIsRefusedOrReadable() {
        assumeTrue(pack?.exists() == true)
        val b = pack!!.readBytes()
        val r = Random(2)
        val d = TestRoads.data(listOf(north))
        repeat(300) {
            val c = b.copyOf(); repeat(1 + r.nextInt(30)) { c[if (r.nextBoolean()) r.nextInt(64) else r.nextInt(c.size)] = r.nextInt().toByte() }
            val p = runCatching { SignPack.parse(c) }
            p.exceptionOrNull()?.let { assertTrue("$it", it is IllegalArgumentException) }
            p.getOrNull()?.let { d.use(it); SafetyEngine(d, Vehicle.CAR) {}.fix(0.0, 100.0, 36.0) }
        }
    }

    @Test fun foreignFilesAreRefused() {
        for (b in listOf(ByteArray(0), "GNSG".toByteArray(), "PK\u0003\u0004aaaaaaaaaaaa".toByteArray(), "GNSG\u0000\u0002\u0000\u0000\u0000\u0000\u0000\u0000".toByteArray(),
            "<!DOCTYPE html><html>".toByteArray()))
            assertThrows(IllegalArgumentException::class.java) { SignPack.parse(b) }
    }

    @Test fun brokenRoadsFileThrows() {
        for (b in listOf(ByteArray(0), "GNRD".toByteArray(), "GNRD\u0000\u0003".toByteArray(), "XXXX\u0000\u0002".toByteArray()))
            assertTrue(runCatching { RoadData.parse(b) }.exceptionOrNull() is Exception)
    }
}
