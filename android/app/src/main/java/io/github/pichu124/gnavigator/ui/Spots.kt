package io.github.pichu124.gnavigator.ui

import kotlin.math.abs

/** Toạ độ phẳng của một loạt dấu trên bản đồ, tính sẵn một lần: mỗi khung hình chỉ so số, không tạo đối tượng cho hàng nghìn dấu ở xa. */
class Spots(val size: Int, lat: (Int) -> Double, lon: (Int) -> Double) {
    val x = DoubleArray(size) { Flat.x(lon(it)) }
    val y = DoubleArray(size) { Flat.y(lat(it)) }

    /** Gọi [act] với thứ tự từng dấu nằm trong ô vuông [reach] mét quanh ([cx], [cy]). */
    inline fun near(cx: Double, cy: Double, reach: Double, act: (Int) -> Unit) {
        for (i in 0 until size) if (isNear(i, cx, cy, reach)) act(i)
    }

    /** Dấu đầu tiên trong ô đó; -1 nếu không có. */
    fun first(cx: Double, cy: Double, reach: Double): Int {
        near(cx, cy, reach) { return it }
        return -1
    }

    fun isNear(i: Int, cx: Double, cy: Double, reach: Double) = abs(x[i] - cx) < reach && abs(y[i] - cy) < reach
}
