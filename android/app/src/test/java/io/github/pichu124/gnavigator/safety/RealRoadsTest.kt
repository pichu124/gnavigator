package io.github.pichu124.gnavigator.safety

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos

/**
 * Chạy trên dữ liệu Hà Nội thật (roads.bin do CI dựng; không có tệp thì bỏ qua).
 * Lái giả dọc theo đường, GPS lệch ngẫu nhiên, rồi đếm số lần biển đúng / không rõ / sai.
 */
class RealRoadsTest {
    private val file = File(System.getProperty("roads.bin") ?: "src/main/assets/roads.bin")

    @Test fun matchesRoadsWithNoisyGps() {
        assumeTrue("không có ${file.path}", file.exists())
        val t0 = System.nanoTime()
        val data = RoadData.parse(file.readBytes())
        println("ROADS ${data.wayCount} đường, ${data.cameras.size} camera, nạp ${(System.nanoTime() - t0) / 1_000_000} ms")
        assertTrue(data.wayCount > 50_000)
        assertTrue(data.cameras.size > 100)
        for (v in Vehicle.entries) {
            val all = drive(data, v, onlyParallel = false)
            assertTrue("$all", all.high < all.total * 0.02 && all.falseAlarm < all.total * 0.02)
            // Chỗ khó: có đường khác giới hạn chạy song song trong 25 m (đường gom, đường trên cao).
            val parallel = drive(data, v, onlyParallel = true)
            assertTrue("$parallel", parallel.high < parallel.total * 0.05 && parallel.falseAlarm < parallel.total * 0.05)
        }
        val route = DemoDrive.route(data, Vehicle.MOTORCYCLE)
        println("DEMO ${route?.road}, ${route?.limitKmh} km/h, ${route?.let { DemoDrive.length(it.points).toInt() }} m")
        assertTrue(route != null)
    }

    /** low, high: biển hiện thấp/cao hơn thật. falseAlarm: sẽ báo vượt dù chưa vượt giới hạn thật. */
    private class Score(val right: Int, val unknown: Int, val low: Int, val high: Int, val falseAlarm: Int) {
        val total get() = right + unknown + low + high
        override fun toString() =
            "đúng $right, không rõ $unknown, thấp hơn $low, cao hơn $high (báo động nhầm $falseAlarm) / $total chuyến"
    }

    /** Lái giả dọc từng đoạn đường chọn ngẫu nhiên; chấm biển ở cuối đoạn. */
    private fun drive(data: RoadData, v: Vehicle, onlyParallel: Boolean): Score {
        val r = Random(1)
        var right = 0
        var unknown = 0
        var low = 0
        var high = 0
        var falseAlarm = 0
        val t = System.nanoTime()
        while (right + unknown + low + high < 3_000) {
            val w = r.nextInt(data.wayCount)
            val truth = data.limit(w, v, true).kmh
            if (data.isMinor(w) || !data.allows(w, v) || truth == 0) continue
            val path = data.path(w)
            if (DemoDrive.length(path) < 150) continue
            val fixes = DemoDrive.fixes(DemoDrive.Route(data.name(w), 40, path), 0)
            if (onlyParallel && !hasParallel(data, v, truth, fixes.last())) continue
            // Lệch cả chuyến 6 m (sai số GPS thường kéo dài) cộng rung 3 m mỗi điểm.
            val bx = r.nextGaussian() * 6
            val by = r.nextGaussian() * 6
            val m = RoadMatcher(data, v)
            var last: Limit? = null
            for (f in fixes) {
                val x = bx + r.nextGaussian() * 3
                val y = by + r.nextGaussian() * 3
                val fix = f.copy(lat = f.lat + y / 111_320, lon = f.lon + x / (111_320 * cos(f.lat * PI / 180)), accuracyM = 8.0)
                last = m.match(fix, (f.bearing!! + r.nextGaussian() * 5 + 360) % 360)?.limit
            }
            when {
                last == null || last.kmh == 0 -> unknown++
                last.kmh == truth -> right++
                last.kmh < truth -> low++
                else -> high++
            }
            if (last != null && last.kmh > 0 && last.warnAbove < truth) falseAlarm++
        }
        val s = Score(right, unknown, low, high, falseAlarm)
        println("MATCH $v${if (onlyParallel) " đường song song" else ""}: $s, ${(System.nanoTime() - t) / 1_000_000} ms")
        return s
    }

    private fun hasParallel(data: RoadData, v: Vehicle, truth: Int, at: Fix): Boolean {
        var found = false
        data.forEachNear(at.lat, at.lon, 25.0) { w, _, b ->
            val turn = Geo.angle(at.bearing!!, b).let { if (data.isOneway(w)) it else minOf(it, 180 - it) }
            if (turn < 20 && !data.isMinor(w) && data.allows(w, v) && data.limit(w, v, true).kmh.let { it != 0 && it != truth }) found = true
        }
        return found
    }
}
