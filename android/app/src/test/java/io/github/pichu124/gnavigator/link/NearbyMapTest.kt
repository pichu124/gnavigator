package io.github.pichu124.gnavigator.link

import io.github.pichu124.gnavigator.safety.Geo
import io.github.pichu124.gnavigator.safety.Planned
import io.github.pichu124.gnavigator.safety.RoadData
import io.github.pichu124.gnavigator.safety.TestRoads
import io.github.pichu124.gnavigator.safety.TestWay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class NearbyMapTest {
    private class Dot(val x: Int, val y: Int, val kind: Int, val start: Boolean)

    private val near = NearbyMap.NEAR_SLOW

    /** Giải mã đúng như đồng hồ làm (LiveMap.mc). */
    private fun dots(messages: List<Map<String, Any>>) = messages.flatMap { m ->
        @Suppress("UNCHECKED_CAST")
        (m["q"] as List<Int>).map { v -> Dot((v and 0x1FFF) - 4096, ((v shr 13) and 0x1FFF) - 4096, (v shr 26) and 7, (v shr 29) and 1 == 1) }
    }

    private fun cut(data: RoadData, x: Double = 0.0, y: Double = 0.0, layer: NearbyMap.Layer = near) =
        dots(NearbyMap(data).messages(NearbyMap.Cut(layer, TestRoads.lat(y), TestRoads.lon(x))))

    private fun close(want: List<Pair<Int, Int>>, got: List<Dot>) {
        assertEquals(want.size, got.size)
        want.zip(got).forEach { (w, g) -> assertTrue("$w khác ${g.x}, ${g.y}", abs(w.first - g.x) <= 1 && abs(w.second - g.y) <= 1) }
    }

    @Test fun joinsPiecesOfOneRoadAndDropsPointsOnTheLine() {
        val d = cut(TestRoads.data(listOf(
            TestWay("A", 0, 50, 2, 0.0 to -300.0, 0.0 to 0.0),
            TestWay("A", 0, 50, 2, 0.0 to 0.0, 1.0 to 150.0, 0.0 to 300.0),
        )))
        assertEquals(1, d.count { it.start })
        close(listOf(0 to -300, 0 to 300), if (d[0].y < 0) d else d.reversed())
        assertEquals(2, d[0].kind)
    }

    @Test fun keepsCrossingRoadsApart() {
        val d = cut(TestRoads.data(listOf(
            TestWay("A", 0, 50, 2, 0.0 to -300.0, 0.0 to 0.0),
            TestWay("B", 0, 50, 2, 0.0 to 0.0, 300.0 to 0.0),
        )))
        assertEquals(2, d.count { it.start })
        assertEquals(4, d.size)
    }

    @Test fun cutsLongRoadAtTheEdge() {
        val d = cut(TestRoads.data(listOf(TestWay("A", 0, 80, 2, -1500.0 to 0.0, 1500.0 to 0.0, roadClass = 0))))
        close(listOf(-900 to 0, 900 to 0), d.sortedBy { it.x })
        assertEquals(0, d[0].kind)
    }

    @Test fun positionIsMeasuredFromTheOriginInTheMessage() {
        val map = NearbyMap(TestRoads.data(listOf(TestWay("A", 0, 50, 2, 100.0 to -50.0, 100.0 to 350.0))))
        val m = map.messages(NearbyMap.Cut(near, TestRoads.lat(50.0), TestRoads.lon(40.0))).single()
        assertEquals(Math.round(TestRoads.lat(50.0) * 1e5).toInt(), m["y"])
        assertEquals(Math.round(TestRoads.lon(40.0) * 1e5).toInt(), m["x"])
        close(listOf(60 to -100, 60 to 300), dots(listOf(m)).sortedBy { it.y })
    }

    @Test fun crowdedPlaceKeepsBigRoadsAndNearbyStreets() {
        // Lưới phố nhỏ dày 20 m, cộng một đường lớn ở xa.
        val grid = (-40..40).map { TestWay("n$it", 0, 40, 1, it * 20.0 to -800.0, it * 20.0 + 5 to 0.0, it * 20.0 to 800.0, roadClass = 11) } +
            (-160..160).map { TestWay("h$it", 64, 40, 1, it * 5.0 to 850.0, it * 5.0 to 880.0, it * 5.0 + 4 to 890.0, roadClass = 11) }
        val big = TestWay("lớn", 0, 80, 2, 850.0 to -850.0, 850.0 to 850.0, roadClass = 2)
        val d = cut(TestRoads.data(grid + big))
        assertTrue("${d.size}", d.size in 400..near.maxPoints)
        assertTrue(d.any { it.kind == 0 })
        assertEquals("đường nhỏ vẽ trước", d.map { it.kind }.sortedDescending(), d.map { it.kind })
        assertEquals("phố giữ đủ", 81 * 3, d.count { it.kind == 4 })
        assertTrue("ngõ ở xa phải nhường", d.count { it.kind == 5 } < 321 * 3)
    }

    @Test fun emptyPlaceStillReplacesTheOldPiece() {
        val m = NearbyMap(TestRoads.data(listOf(TestWay("A", 0, 50, 2, 0.0 to 0.0, 0.0 to 100.0)))).messages(NearbyMap.Cut(near, 21.5, 105.8))
        assertEquals(1, m.size)
        assertEquals(1, m[0]["of"])
        assertEquals(emptyList<Int>(), m[0]["q"])
    }

    @Test fun cutsAgainOnlyAfterMovingAndWaitsForSlowLink() {
        var waiting = false
        val map = NearbyMap(TestRoads.data(listOf(TestWay("A", 0, 50, 2, 0.0 to 0.0, 0.0 to 100.0))), { waiting })
        fun at(y: Double, kmh: Int = 30) = map.due(TestRoads.lat(y), TestRoads.lon(0.0), 0.0, kmh).map { it.layer }
        assertEquals(listOf(NearbyMap.NEAR_SLOW, NearbyMap.WIDE), at(0.0))
        assertEquals(emptyList<Any>(), at(150.0))
        waiting = true
        assertEquals("mảnh trước chưa sang hết", emptyList<Any>(), at(320.0))
        waiting = false
        assertEquals(listOf(NearbyMap.NEAR_SLOW), at(330.0))
        waiting = true
        assertEquals("mảnh trước đã quá cũ", listOf(NearbyMap.NEAR_SLOW), at(1_240.0))
        waiting = false
        assertEquals(listOf(NearbyMap.WIDE), at(1_242.0))
        assertEquals("chạy nhanh thì đổi ngay sang mảnh rộng hơn", listOf(NearbyMap.NEAR_FAST), at(1_245.0, 70))
        assertEquals("chậm lại một chút thì chưa đổi", emptyList<Any>(), at(1_246.0, 50))
        assertEquals(listOf(NearbyMap.NEAR_SLOW), at(1_247.0, 40))
    }

    @Test fun pieceIsCentredAheadOfTheVehicle() {
        val map = NearbyMap(TestRoads.data(listOf(TestWay("A", 0, 50, 2, 0.0 to 0.0, 0.0 to 100.0))))
        val east = map.due(TestRoads.lat(0.0), TestRoads.lon(0.0), 90.0, 30).first()
        assertEquals(TestRoads.lat(0.0), east.lat, 1e-6)
        assertEquals(TestRoads.lon(near.leadM), east.lon, 1e-6)
        val unknown = NearbyMap(TestRoads.data(listOf(TestWay("A", 0, 50, 2, 0.0 to 0.0, 0.0 to 100.0))))
            .due(TestRoads.lat(0.0), TestRoads.lon(0.0), null, 0).first()
        assertEquals(TestRoads.lon(0.0), unknown.lon, 1e-9)
    }

    @Test fun realCityFitsTheBudget() {
        val file = File(System.getProperty("roads.bin") ?: "src/main/assets/roads.bin")
        assumeTrue("không có ${file.path}", file.exists())
        val map = NearbyMap(RoadData.parse(file.readBytes()))
        for ((name, lat, lon) in listOf(Triple("nội thành", 21.0300, 105.8500), Triple("ngoại thành", 20.9500, 105.7500))) {
            for (layer in listOf(NearbyMap.NEAR_SLOW, NearbyMap.NEAR_FAST, NearbyMap.WIDE)) {
                val t0 = System.nanoTime()
                val m = map.messages(NearbyMap.Cut(layer, lat, lon))
                val ms = (System.nanoTime() - t0) / 1_000_000
                val d = dots(m)
                val kinds = (0..5).map { k -> d.count { it.kind == k } }
                println("NEARBY $name lớp ${layer.radiusM.toInt()} m: ${m.size} khối, ${d.size} điểm, ${d.count { it.start }} nét, theo cấp $kinds, $ms ms")
                assertTrue(d.size in 20..layer.maxPoints)
                assertTrue(m.size <= 5)
                assertTrue(d.all { abs(it.x) <= layer.radiusM + 1 && abs(it.y) <= layer.radiusM + 1 })
                assertTrue(d.first().start)
            }
        }
    }

    @Test fun slowLinkGetsASmallerPiece() {
        val ways = (0 until 400).map { TestWay("N$it", 0, 50, 2, it * 2.0 - 400 to -300.0, it * 2.0 - 400 to 300.0) }
        var ms = 500L
        val map = NearbyMap(TestRoads.data(ways), linkMs = { ms })
        fun points() = map.messages(NearbyMap.Cut(near, TestRoads.lat(0.0), TestRoads.lon(0.0))).sumOf { (it["q"] as List<*>).size }
        assertEquals(600, points())
        ms = 2_500
        assertEquals(240, points())
    }

    @Test fun farPieceOnlyForWatchesThatDrawIt() {
        val ways = listOf(TestWay("A", 0, 50, 2, *(-14..14).map { it * 500.0 to 100.0 }.toTypedArray()))
        fun layers(far: Boolean) = NearbyMap(TestRoads.data(ways), far = { far })
            .due(TestRoads.lat(0.0), TestRoads.lon(0.0), null, 30).map { it.layer }
        assertEquals(listOf(NearbyMap.NEAR_SLOW, NearbyMap.WIDE), layers(false))
        assertEquals(listOf(NearbyMap.NEAR_SLOW, NearbyMap.WIDE, NearbyMap.FAR), layers(true))
    }

    @Test fun farPieceCountsInTwoMetres() {
        val map = NearbyMap(TestRoads.data(listOf(TestWay("A", 0, 50, 2, *(-14..14).map { it * 500.0 to 100.0 }.toTypedArray()))))
        val m = map.messages(NearbyMap.Cut(NearbyMap.FAR, TestRoads.lat(0.0), TestRoads.lon(0.0))).single()
        assertEquals(2, m["u"])
        val q = (m["q"] as List<*>).map { it as Int }
        val east = q.map { ((it and 0x1FFF) - 4096) * 2.0 }.sorted()
        assertEquals(-7_000.0, east.first(), 15.0)
        assertEquals(7_000.0, east.last(), 15.0)
        q.forEach { assertEquals(100.0, ((it shr 13 and 0x1FFF) - 4096) * 2.0, 3.0) }
    }

    /** App đồng hồ vừa mở: một khối nhỏ quanh xe trước, tới nơi rồi mới cắt mảnh đủ. */
    @Test fun watchJustOpenedGetsASmallPieceFirst() {
        var waiting = false
        val ways = (0 until 400).map { TestWay("N$it", 0, 50, 2, it * 2.0 - 400 to -300.0, it * 2.0 - 400 to 300.0) }
        val map = NearbyMap(TestRoads.data(ways), { waiting })
        fun at(y: Double) = map.due(TestRoads.lat(y), TestRoads.lon(0.0), 0.0, 30)
        at(0.0)
        map.startOver()
        val first = at(10.0).first { it.layer.id == 0 }
        assertEquals("gọn trong một khối", 1, map.messages(first).size)
        waiting = true
        assertEquals(emptyList<Any>(), at(20.0))
        waiting = false
        assertEquals(listOf(NearbyMap.NEAR_SLOW), at(30.0).map { it.layer })
        assertEquals(emptyList<Any>(), at(40.0))
    }

    private val road = TestRoads.data(listOf(TestWay("A", 0, 50, 2, 0.0 to 0.0, 0.0 to 100.0)))

    private fun metres(c: NearbyMap.Cut) = Pair((c.lon - TestRoads.lon(0.0)) / (TestRoads.lon(1.0) - TestRoads.lon(0.0)),
        (c.lat - TestRoads.lat(0.0)) / (TestRoads.lat(1.0) - TestRoads.lat(0.0)))

    /** 80 km/h, 2,5 giây một tin, mảnh cắt xong 24 giây sau mới tới: màn hình luôn nằm trong mảnh, mà cắt càng ít càng tốt. */
    @Test fun slowLinkAtSpeedCutsFewPiecesAndStillCoversTheScreen() {
        val v = 80 / 3.6
        var ready = -1
        var coming: NearbyMap.Cut? = null
        var shown: NearbyMap.Cut? = null
        var cuts = 0
        val map = NearbyMap(road, { it != 0 || coming != null }, { 2_500 })
        for (t in 0..600) {
            if (t == ready) { shown = coming; coming = null }
            map.due(TestRoads.lat(t * v), TestRoads.lon(0.0), 0.0, 80).firstOrNull { it.layer.id == 0 }?.let { coming = it; ready = t + 24; cuts++ }
            val at = shown?.let { metres(it).second } ?: continue
            assertTrue("giây $t hết mảnh phía trước", t * v + 612 <= at + NearbyMap.NEAR_FAST.radiusM)
            assertTrue("giây $t hở phía sau", t * v - 160 >= at - NearbyMap.NEAR_FAST.radiusM)
        }
        assertTrue("$cuts lần cắt trong 13 km", cuts in 5..10)
    }

    /** Mảnh đang gửi dở còn dùng được thì đừng huỷ. */
    @Test fun halfSentPieceIsKeptWhileItStillCoversTheScreen() {
        val map = NearbyMap(road, { true }, { 2_500 })
        fun near(y: Double, heading: Double = 0.0) = map.due(TestRoads.lat(y), TestRoads.lon(0.0), heading, 80).count { it.layer.id == 0 }
        assertEquals(1, near(0.0))
        assertEquals(0, near(2_200.0))
        assertEquals("xe sắp ra khỏi cả mảnh đang gửi", 1, near(2_600.0))
    }

    @Test fun turningBackGetsANewPieceAtOnce() {
        val map = NearbyMap(road, { false }, { 2_500 })
        fun near(y: Double, heading: Double) = map.due(TestRoads.lat(y), TestRoads.lon(0.0), heading, 80).count { it.layer.id == 0 }
        assertEquals(1, near(0.0, 0.0))
        assertEquals(0, near(100.0, 0.0))
        assertEquals(1, near(100.0, 180.0))
    }

    /** Xe chạy được 40 m trở lên trong lúc gửi một tin: mỗi mảnh gọn trong một khối, kẻo khối sau tới thì đã qua chỗ đó. */
    @Test fun pieceFitsOneChunkWhenTheCarOutrunsTheLink() {
        val ways = (0 until 400).map { TestWay("N$it", 0, 50, 2, it * 2.0 - 400 to -300.0, it * 2.0 - 400 to 300.0) }
        fun chunks(kmh: Int, ms: Long) = NearbyMap(TestRoads.data(ways), linkMs = { ms })
            .let { m -> m.messages(m.due(TestRoads.lat(0.0), TestRoads.lon(0.0), 0.0, kmh).first()).size }
        assertEquals(1, chunks(80, 2_500))
        assertEquals(1, chunks(50, 3_500))
        assertEquals(2, chunks(40, 2_500))
        assertEquals(4, chunks(80, 900))
    }

    /** Tâm mảnh ở xa phía trước, nhưng đường quanh xe vẫn phải được giữ khi bỏ bớt điểm. */
    @Test fun crowdedPieceKeepsTheRoadsAlongTheWay() {
        val grid = (-80..80).flatMap { y -> (-16..15).map { k -> TestWay("$y $k", 0, 40, 1, k * 100.0 + 2 to y * 20.0, k * 100.0 + 98 to y * 20.0, roadClass = 11) } }
        val map = NearbyMap(TestRoads.data(grid), linkMs = { 2_500 })
        val cut = map.due(TestRoads.lat(-1_300.0), TestRoads.lon(0.0), 0.0, 80).first()
        val car = -1_300 - metres(cut).second
        val d = dots(map.messages(cut))
        assertTrue(d.any { abs(it.x) <= 100 && abs(it.y - car) <= 60 })
        assertTrue("không tốn điểm cho đường ở hai bên", d.all { abs(it.x) <= 600 })
    }

    @Test fun watchOpenedAtSpeedGetsAWideFirstPiece() {
        val map = NearbyMap(road, { false }, { 2_500 })
        map.startOver()
        val first = map.due(TestRoads.lat(0.0), TestRoads.lon(0.0), 0.0, 80).first()
        assertEquals(NearbyMap.NEAR_FAST.radiusM, first.layer.radiusM, 0.0)
        assertEquals("đường chậm: mảnh đầu dùng luôn tới khi gần hết", emptyList<Any>(),
            map.due(TestRoads.lat(50.0), TestRoads.lon(0.0), 0.0, 80).map { it.layer.id })
    }

    private val crowd = TestRoads.data((0 until 600).map { TestWay("N$it", 0, 50, 2, it * 2.0 - 600 to 0.0, it * 2.0 - 600 to 2_000.0, roadClass = if (it % 100 == 0) 2 else 11) })

    private fun crowded(focus: Int?, waiting: () -> Boolean = { false }, first: () -> Boolean = { false }) =
        NearbyMap(crowd, { waiting() }, { 2_500 }, { true }, { focus }, { focus != null }, { first() })

    /** Xe chạy nhanh hơn đường truyền: chỉ lớp đang xem được nhiều khối. */
    @Test fun watchedLayerGetsMoreDetail() {
        fun chunks(focus: Int?) = crowded(focus).let { m -> m.due(TestRoads.lat(0.0), TestRoads.lon(0.0), 0.0, 80).map { m.messages(it).size } }
        assertEquals(listOf(1, 1, 1), chunks(null))
        assertEquals(3, chunks(0)[0])
        assertEquals(listOf(1, 1), chunks(0).drop(1))
        assertEquals(1, chunks(1)[0])
    }

    /** Khối nào cũng vẽ riêng được, và khối đầu đã có đường lớn. */
    @Test fun everyChunkStandsAlone() {
        val m = crowded(0)
        val chunks = m.messages(m.due(TestRoads.lat(0.0), TestRoads.lon(0.0), 0.0, 80).first())
        for (c in chunks) {
            val d = dots(listOf(c))
            assertTrue("${d.size}", d.size in 1..120)
            assertTrue(d.first().start)
            d.indices.filter { d[it].start }.forEach { assertTrue("nét phải có ít nhất hai điểm", it + 1 < d.size && !d[it + 1].start) }
            assertEquals(1_700, c["r"])
        }
        assertTrue(dots(chunks.take(1)).any { it.kind == 0 })
        val old = crowded(null)
        assertEquals("đồng hồ cũ không nhận khoá lạ", null, old.messages(old.due(TestRoads.lat(0.0), TestRoads.lon(0.0), 0.0, 80).first())[0]["r"])
    }

    /** Một nét dài hơn một khối thì khúc sau bắt đầu ở điểm cuối của khúc trước, không hở. */
    @Test fun longLineIsSplitWithoutAGap() {
        val zigzag = TestRoads.data(listOf(TestWay("A", 0, 50, 2, *(0..200).map { (if (it % 2 == 0) 0.0 else 60.0) to it * 8.0 - 800 }.toTypedArray())))
        val m = NearbyMap(zigzag, focus = { 0 }, partial = { true })
        val parts = m.messages(NearbyMap.Cut(near, TestRoads.lat(0.0), TestRoads.lon(0.0))).map { dots(listOf(it)) }
        assertEquals(listOf(120, 82), parts.map { it.size })
        assertEquals(parts[0].last().let { it.x to it.y }, parts[1].first().let { it.x to it.y })
    }

    /** Vừa chuyển sang xem lớp này: mảnh thưa đang có được thay bằng mảnh đủ, một lần. */
    @Test fun sparsePieceIsReplacedOnceSomeoneLooksAtIt() {
        var focus = 0
        val m = NearbyMap(crowd, linkMs = { 2_500 }, focus = { focus }, partial = { true })
        fun due() = m.due(TestRoads.lat(0.0), TestRoads.lon(0.0), 0.0, 80).map { it.layer.id }
        assertEquals(listOf(0, 1), due())
        assertEquals(emptyList<Int>(), due())
        focus = 1
        assertEquals(listOf(1), due())
        assertEquals(emptyList<Int>(), due())
    }

    /** Khối đầu đã sang thì các khối thêm chi tiết không được giữ chân mảnh sau. */
    @Test fun detailStillWaitingDoesNotHoldBackTheNextPiece() {
        fun cutAt(y: Double, firstSent: Boolean) = crowded(0, { true }, { !firstSent }).let { m ->
            m.due(TestRoads.lat(0.0), TestRoads.lon(0.0), 0.0, 80)
            m.due(TestRoads.lat(y), TestRoads.lon(0.0), 0.0, 80).any { it.layer.id == 0 }
        }
        assertEquals(false, cutAt(1_000.0, false))
        assertEquals("chưa tới hạn", false, cutAt(1_000.0, true))
        assertEquals("khối đầu còn chờ: đừng huỷ", false, cutAt(2_200.0, false))
        assertEquals(true, cutAt(2_200.0, true))
    }

    private fun route(vararg p: Pair<Double, Double>, progress: Double = 0.0, toEnd: Boolean = true) = Planned(
        DoubleArray(p.size) { TestRoads.lat(p[it].second) }, DoubleArray(p.size) { TestRoads.lon(p[it].first) }, IntArray(p.size - 1),
        p.toList().zipWithNext { a, b -> Geo.hypot(b.first - a.first, b.second - a.second) }.runningFold(0.0, Double::plus).toDoubleArray(), progress, toEnd)

    /** Màn hình mức 450 m có nằm gọn trong mảnh không, tính như covers() của LiveMap.mc. */
    private fun shows(c: NearbyMap.Cut, x: Double, y: Double, heading: Double): Boolean {
        val (cx, cy) = metres(c)
        val h = Math.toRadians(heading)
        return maxOf(abs(x + 162 * Math.sin(h) - cx), abs(y + 162 * Math.cos(h) - cy)) + 450 <= c.layer.radiusM
    }

    @Test fun pieceFollowsTheRouteRoundTheCorner() {
        val ways = listOf(TestWay("A", 0, 50, 2, 0.0 to 0.0, 0.0 to 9000.0))
        fun near(r: Planned?) = NearbyMap(TestRoads.data(ways), linkMs = { 3_500 }).due(TestRoads.lat(0.0), TestRoads.lon(0.0), 0.0, 80, r).first()
        val turning = near(route(0.0 to 0.0, 0.0 to 400.0, 8000.0 to 400.0))
        assertTrue("chỗ xe đang đứng", shows(turning, 0.0, 0.0, 0.0))
        assertTrue("sau khi rẽ phải", shows(turning, 1_500.0, 400.0, 90.0))
        assertTrue("không có tuyến thì theo hướng thẳng", !shows(near(null), 1_500.0, 400.0, 90.0))
        val (x0, y0) = metres(near(null))
        val (x1, y1) = metres(near(route(0.0 to 0.0, 0.0 to 9000.0)))
        assertEquals("tuyến thẳng thì y như không có tuyến", x0, x1, 120.0)
        assertEquals(y0, y1, 120.0)
    }

    /** Google Maps dẫn: chỉ biết nét quanh chỗ rẽ sắp tới, hết nét thì coi như chạy thẳng tiếp. */
    @Test fun shortRouteGoesOnStraight() {
        val map = NearbyMap(TestRoads.data(listOf(TestWay("A", 0, 50, 2, 0.0 to 0.0, 0.0 to 9000.0))), linkMs = { 3_500 })
        val c = map.due(TestRoads.lat(0.0), TestRoads.lon(0.0), 0.0, 80, route(0.0 to 0.0, 0.0 to 200.0, 300.0 to 200.0, toEnd = false)).first()
        assertTrue(shows(c, 1_500.0, 200.0, 90.0))
    }

    @Test fun roadsAlongTheRouteAreKept() {
        // Hai phố ngang giống hệt nhau, một cái sát quãng sắp rẽ vào, một cái ở phía trước nhưng xe không tới.
        fun comb(x: Double, y: Double, n: Int) = (0..<60).map { TestWay("$n-$it", 0, 40, 1, x + it * 8 to y, x + it * 8 + 3 to y + 60, x + it * 8 to y + 120, roadClass = 9) }
        val map = NearbyMap(TestRoads.data(comb(700.0, 420.0, 1) + comb(-240.0, 1_500.0, 2)), linkMs = { 3_500 })
        val cut = map.due(TestRoads.lat(0.0), TestRoads.lon(0.0), 0.0, 80, route(0.0 to 0.0, 0.0 to 400.0, 8000.0 to 400.0)).first()
        val kept = dots(map.messages(cut))
        val (cx, cy) = metres(cut)
        val along = kept.count { it.x + cx > 600 && it.y + cy < 700 }
        assertTrue("$along trên ${kept.size}", kept.isNotEmpty() && along > kept.size * 0.9)
    }

    /** Vừa đổi mức nhìn mà mảnh thưa của lớp đó chưa gửi được khối nào: cắt ngay mảnh dày, đừng gửi mảnh thưa trước. */
    @Test fun unsentSparsePieceIsReplacedAtOnce() {
        var focus = 0
        val m = NearbyMap(crowd, { true }, { 2_500 }, focus = { focus }, partial = { true }, firstWaiting = { true })
        fun due() = m.due(TestRoads.lat(0.0), TestRoads.lon(0.0), 0.0, 80).map { it.layer.id }
        assertEquals(listOf(0, 1), due())
        focus = 1
        assertEquals(listOf(1), due())
        assertEquals(emptyList<Int>(), due())
    }
}
