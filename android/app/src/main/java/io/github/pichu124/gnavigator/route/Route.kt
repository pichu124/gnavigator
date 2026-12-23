package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.safety.Geo

/** Một chỉ dẫn. [code] giống trường "m" của thông điệp g; [atM]: mét từ đầu tuyến. */
data class Step(val code: String, val atM: Double, val name: String)

/** Tuyến đã tính: đường gấp khúc, đường (way) của từng đoạn, thời gian ước tính và các chỉ dẫn. */
class Route(
    val lat: DoubleArray,
    val lon: DoubleArray,
    val segmentWay: IntArray,
    /** Giây ước tính từ đầu tuyến tới mỗi điểm. */
    val secondsAt: DoubleArray,
    val steps: List<Step>,
    val destination: String,
) {
    val size get() = lat.size
    /** Mét từ đầu tuyến tới mỗi điểm. */
    val metersAt = DoubleArray(size).also { m -> for (i in 1 until size) m[i] = m[i - 1] + segmentLength(i - 1) }
    val lengthM get() = metersAt.last()
    val seconds get() = secondsAt.last()
    val ways: Set<Int> = segmentWay.toHashSet()

    private fun segmentLength(i: Int) = Geo.offset(lat[i], lon[i], lat[i + 1], lon[i + 1]).let { (x, y) -> Geo.hypot(x, y) }

    /** Rút gọn (Douglas-Peucker) xuống tối đa [maxPoints] điểm, để gửi sang đồng hồ. */
    fun simplified(maxPoints: Int): List<Int> {
        var tolerance = 4.0
        while (true) {
            val kept = simplify(tolerance)
            if (kept.size <= maxPoints) return kept
            tolerance *= 1.5
        }
    }

    private fun simplify(tolerance: Double): List<Int> {
        val keep = BooleanArray(size)
        keep[0] = true
        keep[size - 1] = true
        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.add(0 to size - 1)
        while (stack.isNotEmpty()) {
            val (a, b) = stack.removeLast()
            val (dx, dy) = Geo.offset(lat[a], lon[a], lat[b], lon[b])
            val d2 = dx * dx + dy * dy
            var worst = tolerance
            var at = -1
            for (i in a + 1 until b) {
                val (px, py) = Geo.offset(lat[a], lon[a], lat[i], lon[i])
                val t = if (d2 == 0.0) 0.0 else ((px * dx + py * dy) / d2).coerceIn(0.0, 1.0)
                val d = Geo.hypot(px - t * dx, py - t * dy)
                if (d > worst) {
                    worst = d
                    at = i
                }
            }
            if (at >= 0) {
                keep[at] = true
                stack.add(a to at)
                stack.add(at to b)
            }
        }
        return keep.indices.filter { keep[it] }
    }
}
