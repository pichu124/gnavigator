package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.safety.Geo
import io.github.pichu124.gnavigator.safety.RoadData
import io.github.pichu124.gnavigator.safety.TurnRule
import io.github.pichu124.gnavigator.safety.Vehicle
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.roundToInt

/** Tính tuyến giữa các cặp điểm ngẫu nhiên trên dữ liệu Hà Nội thật rồi soát từng đoạn của tuyến. */
class RealRoutesTest {
    private val file = File(System.getProperty("roads.bin") ?: "src/main/assets/roads.bin")

    @Test fun routesObeyTheData() {
        assumeTrue("không có ${file.path}", file.exists())
        val data = RoadData.parse(file.readBytes())
        val graph = RoadGraph(data)
        val rules = data.turnRules.groupBy { it.latE6 to it.lonE6 }
        for (v in Vehicle.entries) {
            val r = Random(2)
            val pairs = List(PAIRS) { r.nextInt(data.latE6.size) to r.nextInt(data.latE6.size) }
            val results = pairs.parallelStream().map { (a, b) -> tryPair(data, graph, rules, v, a, b) }.toList().filterNotNull()
            val none = PAIRS - results.size
            val detour = results.sumOf { it.detour }
            val steps = results.sumOf { it.steps }
            val km = results.sumOf { it.km }
            val slowest = results.maxOf { it.ms }
            val restarts = results.sumOf { it.restarts }
            val found = PAIRS - none
            println("ROUTE $v: $found/$PAIRS có tuyến, dài gấp ${"%.2f".format(detour / found)} đường chim bay, " +
                "${"%.1f".format(steps / km)} chỉ dẫn/km, chậm nhất $slowest ms, tính lại nhầm $restarts")
            assertTrue(none <= PAIRS * 0.1)
            assertTrue(restarts <= found * 0.05)
        }
    }

    private class Result(val detour: Double, val steps: Int, val km: Double, val ms: Long, val restarts: Int)

    private fun tryPair(data: RoadData, graph: RoadGraph, rules: Map<Pair<Int, Int>, List<TurnRule>>, v: Vehicle, a: Int, b: Int): Result? {
        val from = data.latE6[a] / 1e6 to data.lonE6[a] / 1e6
        val to = data.latE6[b] / 1e6 to data.lonE6[b] / 1e6
        val t = System.nanoTime()
        val route = Router(graph, v).route(from.first, from.second, null, to.first, to.second, "x") ?: return null
        val ms = (System.nanoTime() - t) / 1_000_000
        check(data, rules, route, v)
        val straight = Geo.offset(from.first, from.second, to.first, to.second).let { (x, y) -> Geo.hypot(x, y) }
        // Chạy giả đúng tuyến thì không được đòi tính lại, và phải tới nơi.
        var restarts = 0
        val s = NavSession({ }, { 0 }, { restarts++ })
        s.setRoute(route)
        NavSession.simulate(route, 0, 40.0).forEach(s::onFix)
        assertTrue("chưa tới nơi: ${s.guide!!.progressM} / ${route.lengthM}", s.guide!!.arrived)
        return Result(route.lengthM / straight.coerceAtLeast(500.0), route.steps.size, route.lengthM / 1000, ms, restarts)
    }

    private fun check(data: RoadData, rules: Map<Pair<Int, Int>, List<TurnRule>>, route: Route, v: Vehicle) {
        for (i in 0 until route.size - 1) {
            val w = route.segmentWay[i]
            assertTrue("đường cấm loại xe: ${data.name(w)}", data.allows(w, v))
            if (i == 0 || i == route.size - 2) continue // hai đầu nằm giữa đoạn
            val path = data.path(w).map { e6(it.first) to e6(it.second) }
            val p = e6(route.lat[i]) to e6(route.lon[i])
            val q = e6(route.lat[i + 1]) to e6(route.lon[i + 1])
            val forward = path.zipWithNext().any { it == p to q }
            assertTrue("đoạn không có thật", forward || path.zipWithNext().any { it == q to p })
            if (data.isOneway(w)) assertTrue("ngược chiều ở ${data.name(w)}", forward)
            val prev = route.segmentWay[i - 1]
            if (prev != w) for (rule in rules[p] ?: emptyList()) {
                if (rule.from != prev || !(if (v == Vehicle.CAR) rule.car else rule.motorcycle)) continue
                assertTrue("rẽ chỗ cấm", if (rule.only) rule.to == w else rule.to != w)
            }
        }
    }

    private fun e6(d: Double) = (d * 1e6).roundToInt()

    private companion object { const val PAIRS = 60 }
}
