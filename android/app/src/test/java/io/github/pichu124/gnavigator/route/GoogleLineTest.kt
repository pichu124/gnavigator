package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.route.GoogleLine.Event
import io.github.pichu124.gnavigator.safety.Fix
import io.github.pichu124.gnavigator.safety.TestRoads
import io.github.pichu124.gnavigator.safety.TestRoads.lat
import io.github.pichu124.gnavigator.safety.TestRoads.lon
import io.github.pichu124.gnavigator.safety.TestRule
import io.github.pichu124.gnavigator.safety.TestWay
import io.github.pichu124.gnavigator.safety.Vehicle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToInt

class GoogleLineTest {
    private fun way(name: String, vararg pts: Pair<Double, Double>, flags: Int = 0) = TestWay(name, flags, 50, 2, *pts)

    private val east = way("Phố Ngang", 0.0 to 0.0, 500.0 to 0.0, 1000.0 to 0.0)
    private val north = way("Đường Dọc", 500.0 to 0.0, 500.0 to 800.0)

    /** Xe chạy trên đường Ngang về phía đông; Google báo mỗi giây như thật. */
    private inner class Ride(ways: List<TestWay>, rules: List<TestRule> = emptyList()) {
        val sent = ArrayList<Map<String, Any>>()
        val events = ArrayList<Event>()
        val line = GoogleLine(RoadGraph(TestRoads.data(ways, rules = rules)), Vehicle.MOTORCYCLE, { sent.add(it) }, { events.add(it) })
        private var ms = 0L

        fun at(x: Double, y: Double, bearing: Double, code: String = "S", d: Int? = 500, name: String = "") {
            ms += 1000
            line.onFix(Fix(lat(y), lon(x), ms, 10.0, bearing, 5.0))
            line.onGuidance(code, d, CornerFinder.keys(name.ifEmpty { null }), ms)
        }

        fun east(from: Int, to: Int, code: String, cornerX: Int, name: String) {
            for (x in from..to step 10) at(x.toDouble(), 0.0, 90.0, code, (cornerX - x).coerceAtLeast(0), name)
        }

        @Suppress("UNCHECKED_CAST")
        fun points(i: Int) = (sent[i]["q"] as List<Int>).chunked(2).map { (la, lo) ->
            ((lo / 1e5 - lon(0.0)) / (lon(1.0) - lon(0.0))).roundToInt() to ((la / 1e5 - lat(0.0)) / (lat(1.0) - lat(0.0))).roundToInt()
        }
    }

    private fun near(want: Pair<Int, Int>, got: Pair<Int, Int>) =
        assertTrue("$got, cần $want", abs(want.first - got.first) <= 3 && abs(want.second - got.second) <= 3)

    @Test fun drawsTheCornerThenClearsIt() {
        val r = Ride(listOf(east, north))
        r.east(100, 190, "L", 500, "Đ. Dọc")
        assertTrue("còn trên 300 m thì chưa vẽ", r.sent.isEmpty())
        r.east(200, 500, "L", 500, "Đ. Dọc")
        assertEquals("chỉ gửi một lần cho một góc", 1, r.sent.size)
        assertEquals("r", r.sent[0]["k"])
        val p = r.points(0)
        near(210 to 0, p.first())
        near(500 to 0, p[p.size - 2])
        near(500 to 300, p.last())
        for (y in 10..150 step 10) r.at(500.0, y.toDouble(), 0.0)
        assertEquals(2, r.sent.size)
        assertEquals(emptyList<Int>(), r.sent[1]["q"])
        assertTrue((r.sent[1]["id"] as Int) > (r.sent[0]["id"] as Int))
        assertNull(r.line.route)
        assertEquals(listOf(Event.SEEN, Event.DRAWN, Event.PASSED), r.events)
    }

    @Test fun drawsNothingWhenNoStreetHasThatName() {
        val r = Ride(listOf(east, north))
        r.east(200, 500, "L", 500, "Đ. Khác")
        assertTrue(r.sent.isEmpty())
        assertEquals(listOf(Event.SEEN), r.events)
    }

    @Test fun wrongSideOrForbiddenTurnIsNotDrawn() {
        val right = Ride(listOf(east, north))
        right.east(200, 500, "R", 500, "Đ. Dọc")
        assertTrue(right.sent.isEmpty())
        val against = Ride(listOf(east, way("Đường Dọc", 500.0 to 400.0, 500.0 to 0.0, flags = 1)))
        against.east(200, 500, "L", 500, "Đ. Dọc")
        assertTrue("không vẽ vào đường ngược chiều", against.sent.isEmpty())
        val banned = Ride(listOf(east, north), listOf(TestRule(0, 500.0, 0.0, 1)))
        banned.east(200, 500, "L", 500, "Đ. Dọc")
        assertTrue("không vẽ chỗ cấm rẽ", banned.sent.isEmpty())
    }

    @Test fun twoLikelyCornersAreNotGuessed() {
        val ways = listOf(way("Phố Ngang", 0.0 to 0.0, 460.0 to 0.0, 500.0 to 0.0, 1000.0 to 0.0),
            way("Ngõ Một", 460.0 to 0.0, 460.0 to 400.0), way("Ngõ Hai", 500.0 to 0.0, 500.0 to 400.0))
        val unknown = Ride(ways)
        unknown.east(200, 450, "L", 480, "")
        assertTrue(unknown.sent.isEmpty())
        val named = Ride(ways)
        named.east(200, 480, "L", 480, "Ng. Hai")
        assertEquals(1, named.sent.size)
        near(500 to 300, named.points(0).last())
    }

    @Test fun reroutingClearsTheLine() {
        val r = Ride(listOf(east, north))
        r.east(200, 300, "L", 500, "Đ. Dọc")
        r.line.clear()
        r.line.clear()
        assertEquals(2, r.sent.size)
        assertEquals(emptyList<Int>(), r.sent[1]["q"])
        assertEquals(listOf(Event.SEEN, Event.DRAWN, Event.LEFT), r.events)
    }

    @Test fun drivingPastTheCornerClearsTheLine() {
        val r = Ride(listOf(east, north))
        r.east(200, 500, "L", 500, "Đ. Dọc")
        for (x in 510..700 step 10) r.at(x.toDouble(), 0.0, 90.0)
        assertEquals(emptyList<Int>(), r.sent.last()["q"])
        assertEquals(Event.LEFT, r.events.last())
    }

    @Test fun forgetSendsNothing() {
        val r = Ride(listOf(east, north))
        r.east(200, 300, "L", 500, "Đ. Dọc")
        r.line.forget()
        assertNull(r.line.route)
        assertEquals(1, r.sent.size)
    }

    @Test fun nextTurnWaitsUntilThisOneIsDone() {
        val r = Ride(listOf(east, way("Đường Dọc", 500.0 to 0.0, 500.0 to 250.0, 500.0 to 800.0), way("Phố Ba", 500.0 to 250.0, 900.0 to 250.0)))
        r.east(200, 490, "L", 500, "Đ. Dọc")
        r.at(500.0, 0.0, 45.0, "R", 250, "P. Ba") // Google đổi bước ngay giữa ngã tư
        assertEquals(1, r.sent.size)
        for (y in 10..60 step 10) r.at(500.0, y.toDouble(), 0.0, "R", 250 - y, "P. Ba")
        assertEquals(2, r.sent.size)
        near(800 to 250, r.points(1).last())
    }

    @Test fun oldStepAfterTheTurnDrawsNothingNew() {
        // Google còn ghi "0 m, rẽ trái vào Đường Dọc" khi xe đã ở trên Đường Dọc, và ngay đó lại có nhánh trái trùng tên.
        val branch = way("Đường Dọc", 500.0 to 60.0, 200.0 to 60.0)
        val r = Ride(listOf(east, way("Đường Dọc", 500.0 to 0.0, 500.0 to 60.0, 500.0 to 800.0), branch))
        r.east(200, 500, "L", 500, "Đ. Dọc")
        for (y in 10..60 step 10) r.at(500.0, y.toDouble(), 0.0, "L", 0, "Đ. Dọc")
        assertEquals(1, r.sent.size)
    }

    @Test fun twoEntrancesOfOneAlleyAreNotGuessed() {
        val road = way("Phố Ngang", 0.0 to 0.0, 450.0 to 0.0, 500.0 to 0.0, 1000.0 to 0.0)
        val alley = way("Ngõ Năm", 450.0 to 0.0, 450.0 to 200.0, 500.0 to 200.0, 500.0 to 0.0)
        val r = Ride(listOf(road, alley))
        // GPS chậm 30 m so với Google: lối vào ở 450 m trông gần đúng hơn lối thật ở 500 m.
        for (x in 200..390 step 10) r.at(x.toDouble(), 0.0, 90.0, "L", 470 - x, "Ng. Năm")
        assertTrue(r.sent.isEmpty())
    }

    @Test fun changedInstructionRemovesTheOldLine() {
        for (code in listOf("S", "R")) {
            val r = Ride(listOf(east, north))
            r.east(200, 350, "L", 500, "Đ. Dọc")
            assertEquals(1, r.sent.size)
            r.at(360.0, 0.0, 90.0, code, 600, "Đ. Khác")
            assertEquals(2, r.sent.size)
            assertEquals(emptyList<Int>(), r.sent[1]["q"])
            assertEquals(listOf(Event.SEEN, Event.DRAWN), r.events)
        }
    }

    @Test fun lateStepOnTheNewStreetIsNotSearched() {
        // GPS yếu nên trước chỗ rẽ chưa vẽ gì; đã vào Ngõ Năm mà Google còn ghi "0 m, rẽ trái vào Ngõ Năm".
        val r = Ride(listOf(way("Ngõ Năm", 500.0 to 0.0, 500.0 to 100.0, 500.0 to 400.0), way("Ngõ Năm", 500.0 to 100.0, 300.0 to 100.0)))
        for (y in 20..90 step 10) r.at(500.0, y.toDouble(), 0.0, "L", 0, "Ng. Năm")
        assertTrue(r.sent.isEmpty())
    }

    @Test fun shortDeadEndAlleyIsKeptThroughTheTurnAndCounted() {
        val r = Ride(listOf(east, way("Ngõ Cụt", 500.0 to 0.0, 500.0 to 24.0)))
        r.east(200, 490, "L", 500, "Ng. Cụt")
        assertEquals("còn trước góc thì chưa được xoá", 1, r.sent.size)
        for (y in 0..24 step 4) r.at(500.0, y.toDouble(), 0.0)
        assertEquals(listOf(Event.SEEN, Event.DRAWN, Event.PASSED), r.events)
    }

    @Test fun drivingStraightPastAForkIsNotCountedAsFollowingTheLine() {
        val r = Ride(listOf(east, way("Đường Chếch", 500.0 to 0.0, 1000.0 to 290.0)))
        r.east(200, 500, "L", 500, "Đ. Chếch")
        assertEquals(1, r.sent.size)
        for (x in 510..700 step 10) r.at(x.toDouble(), 0.0, 90.0)
        assertEquals(listOf(Event.SEEN, Event.DRAWN, Event.LEFT), r.events)
    }

    @Test fun namesAreComparedLikePeopleReadThem() {
        assertEquals("lang", CornerFinder.key("Đ. Láng"))
        assertEquals("lang", CornerFinder.key("Đường Láng"))
        assertEquals(CornerFinder.key("Ngõ 5 Phố Vọng"), CornerFinder.key("Ng. 5 P. Vọng"))
        assertEquals(CornerFinder.key("Quốc lộ 32"), CornerFinder.key("QL32"))
        assertEquals(CornerFinder.key("Đường tỉnh 419"), CornerFinder.key("TL 419"))
        assertEquals(setOf("hue", "vanh dai 1"), CornerFinder.keys("P. Huế / Vành Đai 1", null))
        assertEquals(setOf("ngo 84 12 hue"), CornerFinder.keys("Ng. 84/12 P. Huế"))
    }
}
