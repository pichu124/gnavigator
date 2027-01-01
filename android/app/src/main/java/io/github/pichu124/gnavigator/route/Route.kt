package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.safety.Geo

/**
 * Một chỉ dẫn. [code] giống trường "m" của thông điệp g; [atM]: mét từ đầu tuyến. [outDeg]: chỉ với vòng xuyến, hướng ra
 * so với hướng vào (độ, dương là bên phải, -180 là quay đầu).
 */
data class Step(val code: String, val atM: Double, val name: String, val outDeg: Int? = null)

/** Tuyến đã tính: đường gấp khúc, đường (way) của từng đoạn, thời gian ước tính và các chỉ dẫn. */
class Route(
    val lat: DoubleArray,
    val lon: DoubleArray,
    val segmentWay: IntArray,
    /** Giây ước tính từ đầu tuyến tới mỗi điểm. */
    val secondsAt: DoubleArray,
    val steps: List<Step>,
    val destination: String,
    /** Tuyến này được tính với yêu cầu gì. */
    val wish: Wish = Wish(),
) {
    val size get() = lat.size
    /** Mét từ đầu tuyến tới mỗi điểm. */
    val metersAt = DoubleArray(size).also { m -> for (i in 1 until size) m[i] = m[i - 1] + segmentLength(i - 1) }
    val lengthM get() = metersAt.last()
    val seconds get() = secondsAt.last()
    val ways: Set<Int> = segmentWay.toHashSet()

    /** Yêu cầu khi phải tính lại giữa đường: giữ đúng kiểu tuyến đã chọn. */
    fun sameAgain(): Wish = Wish(noMotorway = wish.noMotorway, kept = if (wish.isOther) ways else emptySet())

    private fun segmentLength(i: Int) = Geo.offset(lat[i], lon[i], lat[i + 1], lon[i + 1]).let { (x, y) -> Geo.hypot(x, y) }

    /** Điểm cuối cùng nằm trước mét [m]. */
    fun indexAt(m: Double): Int = metersAt.binarySearch(m).let { if (it < 0) -it - 2 else it }.coerceIn(0, size - 1)

    /** Rút gọn (Douglas-Peucker) khúc [first]..[last] xuống tối đa [maxPoints] điểm, để gửi sang đồng hồ. */
    fun simplified(maxPoints: Int, first: Int = 0, last: Int = size - 1): List<Int> {
        var tolerance = 4.0
        while (true) {
            val kept = simplify(tolerance, first, last)
            if (kept.size <= maxPoints) return kept
            tolerance *= 1.5
        }
    }

    /** Các điểm cần giữ để hình khúc [first]..[last] lệch không quá [tolerance] mét. */
    fun simplify(tolerance: Double, first: Int = 0, last: Int = size - 1): List<Int> {
        val keep = BooleanArray(size)
        keep[first] = true
        keep[last] = true
        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.add(first to last)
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
