package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.safety.Geo
import io.github.pichu124.gnavigator.safety.RoadData
import java.util.BitSet
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * Muốn tuyến như thế nào. Mọi điều ở đây chỉ làm một con đường "đắt" hơn chứ không cấm hẳn, nên nếu không còn
 * lối nào khác thì vẫn có tuyến.
 */
class Wish(
    val noMotorway: Boolean = false,
    /** Các đường của tuyến đã có, để tìm một tuyến khác hẳn. */
    avoided: Set<Int> = emptySet(),
    /** Tuyến đã chọn: khi tính lại thì bám theo nó, đừng kéo về tuyến nhanh nhất. */
    kept: Set<Int> = emptySet(),
) {
    val isOther = avoided.isNotEmpty() || kept.isNotEmpty()
    private val avoided = bits(avoided)
    private val kept = bits(kept)

    /** Thời gian đi trên đường này được nhân lên mấy lần khi so sánh; không bao giờ dưới 1 để A* vẫn đúng. */
    fun factor(data: RoadData, way: Int): Double {
        var f = 1.0
        if (noMotorway && data.roadClass(way) <= 1) f = MOTORWAY
        if (!avoided.isEmpty && avoided[way]) f *= AVOID
        if (!kept.isEmpty && !kept[way]) f *= KEEP
        return f
    }

    private fun bits(ways: Set<Int>) = BitSet().also { b -> ways.forEach(b::set) }

    private companion object {
        const val MOTORWAY = 20.0
        const val AVOID = 1.5
        const val KEEP = 1.5
    }
}

/** Những gì cần hiện khi cho chọn giữa vài tuyến. */
object RouteChoices {
    /** Tên cho từng tuyến: con đường dài nhất mà các tuyến kia không đi, hoặc đi ít hơn hẳn. Rỗng: không có đường nào như vậy. */
    fun names(routes: List<Route>, data: RoadData): List<String> {
        val lengths = routes.map { r ->
            HashMap<String, Double>().also { m ->
                for (i in 0 until r.size - 1) {
                    val w = r.segmentWay[i]
                    if (data.name(w).isNotEmpty() && !data.isMinor(w)) m.merge(data.name(w), r.metersAt[i + 1] - r.metersAt[i], Double::plus)
                }
            }
        }
        return routes.mapIndexed { i, r ->
            lengths[i].entries.filter { (name, m) -> lengths.indices.all { j -> j == i || (lengths[j][name] ?: 0.0) < m / 2 } }
                .maxByOrNull { it.value }?.key ?: ""
        }
    }

    /** Số camera và chỗ hay phạt nằm trên tuyến, chỉ tính cái nhìn vào chiều xe đi. */
    fun cameras(route: Route, data: RoadData): Int {
        val south = route.lat.min() - 0.001
        val north = route.lat.max() + 0.001
        val west = route.lon.min() - 0.001
        val east = route.lon.max() + 0.001
        return data.cameras.count { c ->
            if (c.lat !in south..north || c.lon !in west..east) return@count false
            val kx = 111_320 * cos(c.lat * PI / 180)
            var best = CAMERA_SIDE_M
            var heading = -1.0
            for (i in 0 until route.size - 1) {
                val ax = (route.lon[i] - c.lon) * kx
                val ay = (route.lat[i] - c.lat) * 111_320
                val dx = (route.lon[i + 1] - route.lon[i]) * kx
                val dy = (route.lat[i + 1] - route.lat[i]) * 111_320
                val len2 = dx * dx + dy * dy
                if (len2 == 0.0) continue
                val t = (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
                val d = Geo.hypot(ax + t * dx, ay + t * dy)
                if (d < best) {
                    best = d
                    heading = Geo.bearing(dx, dy)
                }
            }
            heading >= 0 && (c.heading == null || Geo.angle(heading, c.heading) <= CAMERA_TURN)
        }
    }

    /** Số ngã tư có đèn mà tuyến đi qua. Chỉ tính đèn nằm đúng trên đường đi, nên đèn dưới gầm cầu không bị tính nhầm. */
    fun lights(route: Route, data: RoadData): Int {
        var count = 0
        var last = Double.NEGATIVE_INFINITY
        for (i in 0 until route.size) {
            if (!data.hasLight((route.lat[i] * 1e6).roundToInt(), (route.lon[i] * 1e6).roundToInt())) continue
            if (route.metersAt[i] - last > SAME_CROSSING_M) {
                count++
                last = route.metersAt[i]
            }
        }
        return count
    }

    private const val SAME_CROSSING_M = 60.0
    private const val CAMERA_SIDE_M = 40.0 // như SafetyEngine
    private const val CAMERA_TURN = 60.0
}
