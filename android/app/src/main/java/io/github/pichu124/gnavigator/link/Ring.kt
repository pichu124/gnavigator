package io.github.pichu124.gnavigator.link

import kotlin.math.abs

/**
 * Hình vòng xuyến: vào từ dưới lên, đi ngược chiều kim đồng hồ, ra ở góc [outDeg] so với hướng vào (trường `ra`: dương là
 * bên phải). Góc ở đây theo Canvas: 0 bên phải, 90 ở dưới, quay âm là ngược chiều kim đồng hồ.
 */
class Ring(outDeg: Int?) {
    // Ra gần sát chỗ vào thì vẽ lệch ra một chút, không thì mũi tên đè lên nét vào.
    private val out = (outDeg ?: 90).coerceIn(-MAX_DRAWN, MAX_DRAWN)
    val exitDeg = out - 90f
    /** Cung đi qua, tính từ chỗ vào (90 độ). */
    val sweepDeg = exitDeg - 90f

    companion object {
        private const val MAX_DRAWN = 120
        private const val STRAIGHT = 15
        private const val BACK = 165

        /** App đồng hồ cũ chỉ có hình ra bên phải: ra hướng khác thì chỉ thẳng hướng đó, như ArrowShape làm với Google Maps. */
        fun forOldWatch(g: Map<String, Any>): Map<String, Any> {
            val ra = g["ra"] as? Int ?: return g
            val m = when {
                abs(ra) < STRAIGHT -> "S"
                abs(ra) > BACK -> "U"
                ra < 0 -> "L"
                else -> g.getValue("m")
            }
            return g - "ra" + ("m" to m)
        }
    }
}
