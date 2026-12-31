package io.github.pichu124.gnavigator.ui

import io.github.pichu124.gnavigator.route.Route
import kotlin.math.PI
import kotlin.math.atan2

/** Một tuyến trên mặt phẳng bản đồ, tra theo số mét từ đầu tuyến. */
class Track(val route: Route) {
    val x = DoubleArray(route.size) { Flat.x(route.lon[it]) }
    val y = DoubleArray(route.size) { Flat.y(route.lat[it]) }
    val metersAt get() = route.metersAt
    val lengthM get() = route.lengthM

    fun at(m: Double): Pair<Double, Double> {
        val i = route.indexAt(m.coerceIn(0.0, lengthM)).coerceAtMost(route.size - 2)
        val len = metersAt[i + 1] - metersAt[i]
        val t = if (len <= 0.0) 0.0 else ((m - metersAt[i]) / len).coerceIn(0.0, 1.0)
        return x[i] + (x[i + 1] - x[i]) * t to y[i] + (y[i + 1] - y[i]) * t
    }

    /** Hướng đi (độ, 0 = bắc). Lấy từ một quãng ngắn quanh [m] nên qua góc rẽ thì quay dần. */
    fun heading(m: Double): Double {
        val (ax, ay) = at(m - TURN_M)
        val (bx, by) = at(m + TURN_M)
        var dx = bx - ax
        var dy = by - ay
        if (dx * dx + dy * dy < 1) { // quay đầu trên cùng một đường: hai đầu quãng trùng nhau
            val i = route.indexAt(m.coerceIn(0.0, lengthM)).coerceAtMost(route.size - 2)
            dx = x[i + 1] - x[i]
            dy = y[i + 1] - y[i]
        }
        return (atan2(dx, -dy) * 180 / PI + 360) % 360
    }

    private companion object {
        const val TURN_M = 10.0
    }
}
