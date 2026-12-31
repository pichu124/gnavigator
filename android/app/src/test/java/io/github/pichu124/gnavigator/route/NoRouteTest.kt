package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.safety.RoadData
import io.github.pichu124.gnavigator.safety.TestRoads
import io.github.pichu124.gnavigator.safety.TestRoads.lat
import io.github.pichu124.gnavigator.safety.TestRoads.lon
import io.github.pichu124.gnavigator.safety.TestWay
import io.github.pichu124.gnavigator.safety.Vehicle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Không có tuyến thì phải nói được vì sao, và trả lời nhanh. */
class NoRouteTest {
    private val mainland = TestWay("Đất liền", 0, 50, 2, 0.0 to 0.0, 500.0 to 0.0, 1000.0 to 0.0)
    private val island = TestWay("Đảo", 0, 50, 2, 9000.0 to 0.0, 9500.0 to 0.0)

    private fun Router.go(a: Pair<Double, Double>, b: Pair<Double, Double>) = route(lat(a.second), lon(a.first), null, lat(b.second), lon(b.first), "Đích")

    @Test fun saysWhyThereIsNoRoute() {
        val r = Router(RoadGraph(TestRoads.data(listOf(mainland, island))), Vehicle.CAR)
        assertNull(r.go(100.0 to 0.0, 9200.0 to 0.0))
        assertEquals(Router.Failure.ISLAND, r.failure)
        assertNull(r.go(100.0 to 0.0, 0.0 to 9000.0))
        assertEquals(Router.Failure.OUTSIDE, r.failure)
        assertNull(r.route(0.0, 0.0, null, 89.0, 179.0, "x"))
        assertEquals(Router.Failure.OUTSIDE, r.failure)
        assertNotNull(r.go(100.0 to 0.0, 900.0 to 0.0))
        assertNull(r.failure)
    }

    @Test fun onewayRoadWithNoWayInIsNotAnIsland() {
        val out = TestWay("Lối ra", 1, 50, 2, 5000.0 to 0.0, 3000.0 to 0.0, 1000.0 to 0.0)
        val r = Router(RoadGraph(TestRoads.data(listOf(mainland, out))), Vehicle.CAR)
        assertNull(r.go(100.0 to 0.0, 4900.0 to 0.0))
        assertEquals(Router.Failure.NONE_FOUND, r.failure)
    }

    @Test fun regionsFollowTheVehicle() {
        // Cầu nối hai bờ cấm xe máy; nút giữa có đường cấm xen giữa các đường được đi.
        val bridge = TestWay("Cầu", 2, 50, 2, *(1000..9000 step 2000).map { it.toDouble() to 0.0 }.toTypedArray())
        val lane = TestWay("Ngõ", 0, 50, 2, 1000.0 to 0.0, 1000.0 to 300.0)
        val g = RoadGraph(TestRoads.data(listOf(mainland, bridge, island, lane)))
        assertEquals(1, g.regions(Vehicle.CAR).toSet().size)
        val m = g.regions(Vehicle.MOTORCYCLE)
        assertEquals(m[0], m[3])
        assertTrue(m[0] != m[2])
    }

    @Test fun cancelledSearchStops() {
        val zigzag = TestWay("Dài", 0, 50, 2, *(0..3000).map { it * 30.0 to (it % 2) * 25.0 }.toTypedArray())
        var asked = 0
        val r = Router(RoadGraph(TestRoads.data(listOf(zigzag))), Vehicle.CAR) { ++asked > 0 }
        assertNull(r.go(0.0 to 0.0, 89_000.0 to 0.0))
        assertTrue(asked in 1..5)
        val latest = Latest()
        val first = latest.next()
        assertFalse(first())
        val second = latest.next()
        assertTrue(first())
        assertFalse(second())
        latest.cancel()
        assertTrue(second())
    }

    @Test fun realIslandsAreAnsweredFast() {
        val file = File(System.getProperty("roads.bin") ?: "src/main/assets/roads.bin")
        assumeTrue("không có ${file.path}", file.exists())
        val data = RoadData.parse(file.readBytes())
        assumeTrue("dữ liệu chỉ có vùng Hà Nội", data.lonE6.max() > 107_000_000)
        val graph = RoadGraph(data)
        for (v in Vehicle.entries) {
            val t0 = System.nanoTime()
            graph.regions(v)
            val build = (System.nanoTime() - t0) / 1_000_000
            for ((name, to) in mapOf("Cát Bà" to (20.7270 to 107.0480), "Cô Tô" to (20.9720 to 107.7640), "Quan Lạn" to (20.8800 to 107.4900))) {
                val r = Router(graph, v)
                val t = System.nanoTime()
                assertNull(name, r.route(21.0287, 105.8523, null, to.first, to.second, name))
                val ms = (System.nanoTime() - t) / 1_000_000
                println("ISLAND $v $name: ${r.failure}, $ms ms, tính vùng $build ms")
                assertEquals(name, Router.Failure.ISLAND, r.failure)
            }
        }
    }
}
