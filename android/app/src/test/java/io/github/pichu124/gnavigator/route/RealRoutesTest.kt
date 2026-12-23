package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.safety.Geo
import io.github.pichu124.gnavigator.safety.RoadData
import io.github.pichu124.gnavigator.safety.Vehicle
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.roundToInt

/** Tính tuyến trên dữ liệu thật (giữa các điểm ngẫu nhiên quanh Hà Nội, và từ Hà Nội đi các tỉnh) rồi soát từng đoạn. */
class RealRoutesTest {
    private val file = File(System.getProperty("roads.bin") ?: "src/main/assets/roads.bin")

    @Test fun routesObeyTheData() {
        assumeTrue("không có ${file.path}", file.exists())
        val around = data.latE6.indices.filter { data.latE6[it] in 20_560_000..21_390_000 && data.lonE6[it] in 105_280_000..106_030_000 }
        for (v in Vehicle.entries) {
            val r = Random(2)
            val pairs = List(PAIRS) { around[r.nextInt(around.size)] to around[r.nextInt(around.size)] }
            val results = pairs.parallelStream().map { (a, b) -> tryPair(v, at(a), at(b)) }.toList().filterNotNull()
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

    @Test fun reachesNorthernTowns() {
        assumeTrue("không có ${file.path}", file.exists())
        assumeTrue("dữ liệu chỉ có vùng Hà Nội", data.lonE6.max() > 107_000_000)
        for (v in Vehicle.entries) {
            val results = TOWNS.entries.toList().parallelStream().map { (name, to) -> name to tryPair(v, 21.0285 to 105.8522, to) }.toList()
            println("FAR $v: " + results.joinToString("; ") { (n, r) ->
                if (r == null) "$n KHÔNG CÓ" else "$n ${r.km.roundToInt()} km ${r.minutes} phút (${r.ms} ms, ${r.steps} bước, tính lại ${r.restarts})"
            })
            assertTrue(results.count { it.second == null } <= 1)
        }
    }

    private val data by lazy { RoadData.parse(file.readBytes()) }
    private val graph by lazy { RoadGraph(data) }
    private val rules by lazy { data.turnRules.groupBy { it.latE6 to it.lonE6 } }
    private fun at(p: Int) = data.latE6[p] / 1e6 to data.lonE6[p] / 1e6

    private class Result(val detour: Double, val steps: Int, val km: Double, val ms: Long, val restarts: Int, val minutes: Int)

    private fun tryPair(v: Vehicle, from: Pair<Double, Double>, to: Pair<Double, Double>): Result? {
        val t = System.nanoTime()
        val route = Router(graph, v).route(from.first, from.second, null, to.first, to.second, "x") ?: return null
        val ms = (System.nanoTime() - t) / 1_000_000
        check(route, v)
        val straight = Geo.offset(from.first, from.second, to.first, to.second).let { (x, y) -> Geo.hypot(x, y) }
        // Chạy giả đúng tuyến thì không được đòi tính lại, và phải tới nơi.
        var restarts = 0
        val s = NavSession({ }, { 0 }, { restarts++ })
        s.setRoute(route)
        NavSession.simulate(route, 0, 40.0).forEach(s::onFix)
        assertTrue("chưa tới nơi: ${s.guide!!.progressM} / ${route.lengthM}", s.guide!!.arrived)
        return Result(route.lengthM / straight.coerceAtLeast(500.0), route.steps.size, route.lengthM / 1000, ms, restarts, (route.seconds / 60).roundToInt())
    }

    private fun check(route: Route, v: Vehicle) {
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

    private companion object {
        const val PAIRS = 60
        /** Trung tâm các tỉnh lỵ (kể cả tỉnh cũ) và vài thành phố xa, toạ độ gần đúng. */
        val TOWNS = mapOf(
            "Hải Phòng" to (20.8561 to 106.6822), "Hạ Long" to (20.9515 to 107.0748), "Móng Cái" to (21.5247 to 107.9664),
            "Bắc Ninh" to (21.1861 to 106.0763), "Bắc Giang" to (21.2731 to 106.1946), "Lạng Sơn" to (21.8530 to 106.7610),
            "Cao Bằng" to (22.6657 to 106.2577), "Bắc Kạn" to (22.1470 to 105.8348), "Thái Nguyên" to (21.5942 to 105.8482),
            "Tuyên Quang" to (21.8233 to 105.2140), "Hà Giang" to (22.8233 to 104.9836), "Lào Cai" to (22.4856 to 103.9707),
            "Yên Bái" to (21.7229 to 104.9113), "Sơn La" to (21.3270 to 103.9141), "Điện Biên" to (21.3860 to 103.0230),
            "Lai Châu" to (22.3964 to 103.4582), "Hòa Bình" to (20.8133 to 105.3383), "Ninh Bình" to (20.2506 to 105.9745),
            "Nam Định" to (20.4200 to 106.1683), "Thái Bình" to (20.4463 to 106.3366), "Hưng Yên" to (20.6464 to 106.0511),
            "Hải Dương" to (20.9373 to 106.3146), "Phủ Lý" to (20.5411 to 105.9139), "Vĩnh Yên" to (21.3089 to 105.6049),
            "Việt Trì" to (21.3227 to 105.4019))
    }
}
