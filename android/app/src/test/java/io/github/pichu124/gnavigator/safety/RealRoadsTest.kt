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
            val r = Random(1)
            var right = 0
            var unknown = 0
            var wrong = 0
            val t = System.nanoTime()
            var drives = 0
            while (drives < 3_000) {
                val w = r.nextInt(data.wayCount)
                val path = data.path(w)
                if (data.isMinor(w) || !data.allows(w, v) || data.limit(w, v, true).kmh == 0 ||
                    DemoDrive.length(path) < 150) continue
                drives++
                val route = DemoDrive.Route(data.name(w), 40, path)
                // Lệch cả chuyến 6 m (sai số GPS thường kéo dài) cộng rung 3 m mỗi điểm.
                val bx = r.nextGaussian() * 6
                val by = r.nextGaussian() * 6
                val m = RoadMatcher(data, v)
                var last: Limit? = null
                for (f in DemoDrive.fixes(route, 0)) {
                    val x = bx + r.nextGaussian() * 3
                    val y = by + r.nextGaussian() * 3
                    val fix = f.copy(lat = f.lat + y / 111_320, lon = f.lon + x / (111_320 * cos(f.lat * PI / 180)))
                    last = m.match(fix, (f.bearing!! + r.nextGaussian() * 5 + 360) % 360)?.limit
                }
                when {
                    last == null || last.kmh == 0 -> unknown++
                    last.kmh == data.limit(w, v, true).kmh -> right++
                    else -> wrong++
                }
            }
            println("MATCH $v: đúng $right, không rõ $unknown, sai $wrong / $drives chuyến, ${(System.nanoTime() - t) / 1_000_000} ms")
            assertTrue("sai quá nhiều: $wrong", wrong < drives * 0.10)
        }
        val route = DemoDrive.route(data, Vehicle.MOTORCYCLE)
        println("DEMO ${route?.road}, ${route?.limitKmh} km/h, ${route?.let { DemoDrive.length(it.points).toInt() }} m")
        assertTrue(route != null)
    }
}
