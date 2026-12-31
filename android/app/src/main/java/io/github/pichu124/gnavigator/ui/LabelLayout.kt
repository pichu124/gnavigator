package io.github.pichu124.gnavigator.ui

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/**
 * Chọn chỗ cho tên đường sao cho không đè lên nhau và không bị dấu trên bản đồ che. Ai xin trước được trước.
 * Mỗi tên coi như một dãy hình tròn xếp dọc theo chữ, nên chữ nằm nghiêng cũng tính đúng.
 * [pad]: khoảng hở giữa hai tên; [apart]: cùng một tên thì nhắc lại cách nhau ít nhất chừng này.
 */
class LabelLayout(private val pad: Float, private val apart: Float) {
    /** Tâm chữ và góc nghiêng (độ) trên màn hình. */
    class Spot(val x: Float, val y: Float, val angle: Float)

    private val taken = ArrayList<FloatArray>() // x, y, bán kính
    private val line = ArrayList<FloatArray>()  // như trên, dọc theo tuyến
    private val covers = ArrayList<FloatArray>() // trái, trên, phải, dưới
    private val said = HashMap<String, MutableList<Spot>>()

    /** Chỗ này đã có dấu camera, đèn, xe… */
    fun block(x: Float, y: Float, r: Float) {
        taken.add(floatArrayOf(x, y, r))
    }

    /** Một điểm trên tuyến đang đi: chỉ tên đường thuộc tuyến mới được viết đè lên. */
    fun line(x: Float, y: Float, r: Float) {
        line.add(floatArrayOf(x, y, r))
    }

    /** Ô chữ nhật nằm đè trên bản đồ. */
    fun cover(left: Float, top: Float, right: Float, bottom: Float) {
        covers.add(floatArrayOf(left, top, right, bottom))
    }

    /** Thứ tự của chỗ đầu tiên còn trống trong [spots]; -1 nếu chỗ nào cũng vướng. [onLine]: tên của đường thuộc tuyến. */
    fun place(text: String, width: Float, height: Float, spots: List<Spot>, onLine: Boolean = false): Int {
        for ((i, s) in spots.withIndex()) {
            if (said[text]?.any { near(it.x - s.x, it.y - s.y, apart) } == true) continue
            val own = circles(s, width, height)
            if (own.any { a -> covers.any { near(a[0] - a[0].coerceIn(it[0], it[2]), a[1] - a[1].coerceIn(it[1], it[3]), a[2]) } }) continue
            if (own.any { a -> taken.any { b -> near(a[0] - b[0], a[1] - b[1], a[2] + b[2] + pad) } }) continue
            if (!onLine && own.any { a -> line.any { b -> near(a[0] - b[0], a[1] - b[1], a[2] + b[2]) } }) continue
            taken.addAll(own)
            said.getOrPut(text) { ArrayList() }.add(s)
            return i
        }
        return -1
    }

    private fun near(dx: Float, dy: Float, d: Float) = dx * dx + dy * dy < d * d

    private fun circles(s: Spot, width: Float, height: Float): List<FloatArray> {
        val r = height / 2
        val reach = (width / 2 - r).coerceAtLeast(0f)
        val n = ceil(2 * reach / height).toInt()
        val c = cos(s.angle * PI / 180).toFloat()
        val d = sin(s.angle * PI / 180).toFloat()
        return (0..n).map { i ->
            val at = if (n == 0) 0f else -reach + 2 * reach * i / n
            floatArrayOf(s.x + at * c, s.y + at * d, r)
        }
    }
}
