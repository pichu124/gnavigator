package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.safety.Geo
import io.github.pichu124.gnavigator.safety.RoadData
import io.github.pichu124.gnavigator.safety.SafetyEngine
import io.github.pichu124.gnavigator.safety.Vehicle
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos

/**
 * Lái giả các tuyến thật quanh nội đô, GPS lệch ngẫu nhiên, rồi đếm hai kiểu sai của phần báo camera:
 * camera nằm trên tuyến mà không báo, và báo camera nằm trên đường khác.
 */
class RealCamerasTest {
    private val file = File(System.getProperty("roads.bin") ?: "src/main/assets/roads.bin")

    private class Score(val due: Int, val missed: Int, val shown: Int, val wrong: Int)

    @Test fun warnsForCamerasOnTheRouteOnly() {
        assumeTrue("không có ${file.path}", file.exists())
        val data = RoadData.parse(file.readBytes())
        val graph = RoadGraph(data)
        val inner = data.latE6.indices.filter { data.latE6[it] in 20_950_000..21_100_000 && data.lonE6[it] in 105_740_000..105_920_000 }
        for (v in Vehicle.entries) {
            val r = Random(3)
            val pairs = List(PAIRS) { Triple(inner[r.nextInt(inner.size)], inner[r.nextInt(inner.size)], r.nextLong()) }
            val scores = pairs.parallelStream().map { (a, b, seed) -> drive(data, graph, v, a, b, Random(seed)) }.toList().filterNotNull()
            val due = scores.sumOf { it.due }
            val missed = scores.sumOf { it.missed }
            val shown = scores.sumOf { it.shown }
            val wrong = scores.sumOf { it.wrong }
            println("CAMERA $v: ${scores.size} tuyến; sắp tới camera mà không báo ${percent(missed, due)} của $due lần; " +
                "báo camera ở đường khác ${percent(wrong, shown)} của $shown lần")
            assertTrue(due > 1_000)
            assertTrue(missed < due * MAX_MISSED)
            assertTrue(wrong < shown * MAX_WRONG)
        }
    }

    /** Quanh Đại lộ Thăng Long: máy đo tốc độ nằm trên đường cấm xe máy, cách đường gom xe máy đi 29 tới 37 m. */
    @Test fun serviceRoadRidersAreNotWarnedForTheHighway() {
        assumeTrue("không có ${file.path}", file.exists())
        val data = RoadData.parse(file.readBytes())
        val graph = RoadGraph(data)
        val moto = Vehicle.MOTORCYCLE
        val highway = data.cameras.filter { c ->
            var banned = false
            var open = false
            data.forEachNear(c.lat, c.lon, 25.0) { w, d, _ -> if (data.allows(w, moto)) open = true else if (d < 10) banned = true }
            c.isSpeed && banned && !open
        }.toSet()
        assertTrue("${highway.size}", highway.size >= 5)
        val near = data.latE6.indices.filter { data.latE6[it] in 20_975_000..21_015_000 && data.lonE6[it] in 105_560_000..105_780_000 }
        val r = Random(9)
        val pairs = List(120) { near[r.nextInt(near.size)] to near[r.nextInt(near.size)] }
        val passed = pairs.parallelStream().map { (a, b) ->
            val route = Router(graph, moto).route(data.latE6[a] / 1e6, data.lonE6[a] / 1e6, null, data.latE6[b] / 1e6, data.lonE6[b] / 1e6, "x") ?: return@map 0 to 0
            val fixes = NavSession.simulate(route, 0, 40.0)
            val said = HashSet<Any>()
            val e = SafetyEngine(data, moto) { }
            e.speak = { said.add(it.camera) }
            fixes.forEach(e::onFix)
            highway.count { c -> fixes.any { distance(it.lat, it.lon, c.lat, c.lon) < 40 } } to highway.count { it in said }
        }.toList()
        val beside = passed.sumOf { it.first }
        val wrong = passed.sumOf { it.second }
        println("CAMERA đường gom: đi sát $beside lần, báo nhầm $wrong")
        assertTrue("$beside", beside > 50)
        assertTrue("$wrong / $beside", wrong <= beside * 0.05)
    }

    private fun drive(data: RoadData, graph: RoadGraph, v: Vehicle, a: Int, b: Int, r: Random): Score? {
        val route = Router(graph, v).route(data.latE6[a] / 1e6, data.lonE6[a] / 1e6, null, data.latE6[b] / 1e6, data.lonE6[b] / 1e6, "x") ?: return null
        val fixes = NavSession.simulate(route, 0, 40.0)
        if (fixes.size < 60) return null
        // Quãng đường đã đi tại mỗi vị trí, và camera nào nằm sát tuyến tại quãng đường nào.
        val at = DoubleArray(fixes.size)
        for (i in 1 until fixes.size) at[i] = at[i - 1] + distance(fixes[i - 1].lat, fixes[i - 1].lon, fixes[i].lat, fixes[i].lon)
        val onRoute = data.cameras.filter { it.sure }.flatMap { c ->
            val d = DoubleArray(fixes.size) { distance(fixes[it].lat, fixes[it].lon, c.lat, c.lon) }
            fixes.indices.filter { i -> d[i] <= ON_ROUTE_M && d[i] <= d.getOrElse(i - 1) { 1e9 } && d[i] < d.getOrElse(i + 1) { 1e9 } }.map { at[it] }
        }
        val e = SafetyEngine(data, v) { }
        val bx = r.nextGaussian() * 6
        val by = r.nextGaussian() * 6
        var due = 0
        var missed = 0
        var shown = 0
        var wrong = 0
        for ((i, f) in fixes.withIndex()) {
            val y = by + r.nextGaussian() * 3
            val x = bx + r.nextGaussian() * 3
            e.onFix(f.copy(lat = f.lat + y / 111_320, lon = f.lon + x / (111_320 * cos(f.lat * PI / 180)),
                bearing = f.bearing?.let { (it + r.nextGaussian() * 5 + 360) % 360 }, accuracyM = 8.0))
            val next = onRoute.map { it - at[i] }.filter { it > 0 }.minOrNull() ?: Double.MAX_VALUE
            if (next in 100.0..250.0) {
                due++
                if (e.cameraM < 0 || e.cameraM > next + SLACK_M) missed++
            }
            if (e.cameraM in 0..300) {
                shown++
                // Vừa qua camera vài mét thì chưa tính là báo nhầm.
                if (onRoute.none { it - at[i] in -40.0..e.cameraM + SLACK_M }) wrong++
            }
        }
        return Score(due, missed, shown, wrong)
    }

    private fun distance(la1: Double, lo1: Double, la2: Double, lo2: Double) = Geo.offset(la1, lo1, la2, lo2).let { (x, y) -> Geo.hypot(x, y) }

    private fun percent(n: Int, of: Int) = "%.1f%%".format(100.0 * n / of.coerceAtLeast(1))

    private companion object {
        const val PAIRS = 300
        const val ON_ROUTE_M = 35.0
        const val SLACK_M = 120.0
        const val MAX_MISSED = 0.06
        const val MAX_WRONG = 0.06
    }
}
