package io.github.pichu124.gnavigator.gmaps

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Nhận hướng rẽ từ hình mũi tên của Google Maps, dùng khi ảnh không có trong [Maneuver.KNOWN_ICONS].
 *
 * Mọi mũi tên của Maps đi lên từ mép dưới và kết thúc bằng cùng một kiểu đầu mũi tên; đường phụ vẽ mờ hơn. Nên chỉ cần
 * tìm đầu mũi tên và xem nó chỉ hướng nào. Chỉ xét độ trong suốt, không phụ thuộc màu hay cỡ ảnh.
 * Không chắc thì trả UNKNOWN: hiện "?" vẫn hơn chỉ sai hướng.
 */
class ArrowShape(private val width: Int, private val height: Int, private val alpha: (x: Int, y: Int) -> Int) {
    private class Head(val x: Double, val y: Double, val angle: Double)

    // Toạ độ tính theo ảnh 144×144 như trên máy đã ghi.
    private fun at(x: Double, y: Double): Int {
        val px = (x * width / SIZE).toInt()
        val py = (y * height / SIZE).toInt()
        return if (x < 0 || y < 0 || px >= width || py >= height) 0 else alpha(px, py)
    }

    private fun solid(x: Double, y: Double) = at(x, y) > 200
    private fun faint(x: Double, y: Double) = at(x, y) in 50..200

    fun hasArrowHead() = head != null

    fun maneuver(): Maneuver {
        val h = head ?: return Maneuver.UNKNOWN
        val side = when {
            abs(h.angle) < STRAIGHT_DEG -> Maneuver.STRAIGHT
            abs(h.angle) > U_TURN_DEG -> Maneuver.U_TURN
            h.angle > 0 -> Maneuver.RIGHT
            else -> Maneuver.LEFT
        }
        // Hình vòng xuyến trên đồng hồ luôn vẽ lối ra bên phải; ra hướng khác thì chỉ thẳng hướng đó cho khỏi nhầm.
        if (hasRing()) return if (side == Maneuver.RIGHT) Maneuver.ROUNDABOUT else side
        return if (side == Maneuver.STRAIGHT) ahead(h) else side
    }

    /** Đầu mũi tên chỉ lên: đi thẳng, nhập làn, hay giữ một nhánh ở chỗ chia đôi. */
    private fun ahead(h: Head): Maneuver {
        val tails = tails()
        if (tails.size == 2) return Maneuver.CONTINUE
        if (tails.size != 1) return Maneuver.UNKNOWN
        if (abs(tails[0] - h.x) < 8) return Maneuver.STRAIGHT
        var n = 0
        var sumX = 0.0
        var top = SIZE
        for (y in 0 until SIZE step 2) for (x in 0 until SIZE step 2) {
            // Mép nét đậm cũng mờ, nên chỉ tính điểm mà xung quanh đều mờ.
            if (!faint(x + 0.5, y + 0.5) || !faint(x - 2.5, y + 0.5) || !faint(x + 3.5, y + 0.5) || !faint(x + 0.5, y - 2.5) || !faint(x + 0.5, y + 3.5)) continue
            n++
            sumX += x
            top = minOf(top, y)
        }
        if (n < 20) return Maneuver.UNKNOWN
        // Nhánh mờ đi lên ngang đầu mũi tên là chỗ chia đôi; nằm thấp là đường kia nhập vào.
        if (top > h.y + 38) return Maneuver.MERGE
        return if (h.x > sumX / n) Maneuver.RIGHT else Maneuver.LEFT
    }

    /** Giữa các nét ở hàng đậm thấp nhất. */
    private fun tails(): List<Double> {
        val low = (SIZE - 1 downTo 0).firstOrNull { y -> (0 until SIZE).any { solid(it + 0.5, y + 0.5) } } ?: return emptyList()
        val out = ArrayList<Double>()
        var start = -1
        for (x in 0..SIZE) {
            val on = x < SIZE && solid(x + 0.5, low - 3.5)
            if (on && start < 0) start = x
            if (!on && start >= 0) {
                if (x - start >= 5) out.add((start + x) / 2.0)
                start = -1
            }
        }
        return out
    }

    /** Có khoảng trống nằm kín bên trong hình không (vòng xuyến). */
    private fun hasRing(): Boolean {
        val n = SIZE / 2
        val open = BooleanArray(n * n) { at(it % n * 2 + 1.0, it / n * 2 + 1.0) < 50 }
        val stack = ArrayDeque<Int>()
        fun visit(x: Int, y: Int) {
            if (x !in 0 until n || y !in 0 until n || !open[y * n + x]) return
            open[y * n + x] = false
            stack.add(y * n + x)
        }
        for (i in 0 until n) { visit(i, 0); visit(i, n - 1); visit(0, i); visit(n - 1, i) }
        while (stack.isNotEmpty()) {
            val p = stack.removeLast()
            visit(p % n - 1, p / n); visit(p % n + 1, p / n); visit(p % n, p / n - 1); visit(p % n, p / n + 1)
        }
        return open.count { it } >= 25
    }

    /** So khuôn đầu mũi tên ở mọi chỗ, mọi hướng, vài cỡ; lấy trung bình các chỗ khớp nhất. */
    private val head: Head? by lazy {
        val cover = (0 until SIZE step 2).sumOf { y -> (0 until SIZE step 2).count { x -> solid(x + 0.5, y + 0.5) } } * 4.0 / (SIZE * SIZE)
        if (cover > MAX_COVER) return@lazy null
        var best = -1
        var x = 0.0
        var y = 0.0
        var ux = 0.0
        var uy = 0.0
        var n = 0
        for (cy in 0 until SIZE step 2) for (cx in 0 until SIZE step 2) {
            if (!solid(cx + 0.5, cy + 0.5)) continue
            for (deg in 0 until 360 step 10) {
                val s = sin(deg * PI / 180)
                val c = cos(deg * PI / 180)
                for (scale in SCALES) {
                    var missed = 0
                    var i = 0
                    while (i < POINTS.size && missed <= MAX_MISSED) {
                        val back = POINTS[i] * scale
                        val side = POINTS[i + 1] * scale
                        if (solid(cx + 0.5 - s * back + c * side, cy + 0.5 + c * back + s * side) != (i < FILLED)) missed++
                        i += 2
                    }
                    if (missed > MAX_MISSED) continue
                    val score = POINTS.size / 2 - missed
                    if (score > best) { best = score; x = 0.0; y = 0.0; ux = 0.0; uy = 0.0; n = 0 }
                    if (score == best) { x += cx; y += cy; ux += s; uy += c; n++ }
                }
            }
        }
        // Các chỗ khớp chỉ nhiều hướng khác nhau thì coi như không thấy.
        if (n == 0 || ux * ux + uy * uy < 0.8 * n * n) null else Head(x / n, y / n, (atan2(ux, uy) * 180 / PI).roundToInt().toDouble())
    }

    private companion object {
        const val SIZE = 144
        const val STRAIGHT_DEG = 15
        const val U_TURN_DEG = 165
        const val MAX_MISSED = 0
        /** Mũi tên là nét mảnh; hình đặc hơn chừng này (phà, ô tô) thì không phải. */
        const val MAX_COVER = 0.28
        val SCALES = doubleArrayOf(0.7, 0.8, 0.9, 1.0, 1.1, 1.25)

        /** Khuôn: từng cặp (lùi sau, lệch ngang) tính từ chỗ hai cánh gặp nhau. */
        private val ON = doubleArrayOf(
            0.0, 0.0, 12.0, 0.0, 24.0, 0.0, 34.0, 0.0,
            7.0, 7.0, 7.0, -7.0, 14.0, 14.0, 14.0, -14.0, 21.0, 21.0, 21.0, -21.0, 25.0, 25.0, 25.0, -25.0,
        )
        private val OFF = doubleArrayOf(
            -18.0, 0.0, -4.0, 17.0, -4.0, -17.0, 5.0, 25.0, 5.0, -25.0, 14.0, 35.0, 14.0, -35.0,
            27.0, 11.5, 27.0, -11.5, 26.0, 47.0, 26.0, -47.0,
        )
        val POINTS = ON + OFF
        val FILLED = ON.size
    }
}
