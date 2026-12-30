package io.github.pichu124.gnavigator.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/**
 * Dấu camera, dùng chung cho bản đồ, màn dẫn đường và phần giải thích trong Cài đặt.
 * Chắc chắn: vàng đặc, ống kính đen. Chưa chắc: rỗng, viền nét đứt, dấu hỏi thay ống kính;
 * khác cả hình lẫn màu để nhìn thoáng qua (hoặc khó phân biệt màu) vẫn không nhầm.
 * Chỗ hay phạt tốc độ không phải camera nên mang hình biển cảnh báo: tam giác vàng viền đỏ, dấu chấm than.
 */
class CameraMark(context: Context) {
    enum class Kind { SURE, MAYBE, SPOT }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Kit.bold(context); textAlign = Paint.Align.CENTER }

    /** Dấu tròn trên bản đồ; [r] là bán kính, [dp] là số điểm ảnh mỗi dp. */
    fun dot(c: Canvas, x: Float, y: Float, r: Float, dp: Float, kind: Kind) {
        if (kind == Kind.SPOT) return triangle(c, x, y, r * 1.25f, dp, r >= 8 * dp)
        if (kind == Kind.SURE) {
            fill.color = Color.BLACK
            c.drawCircle(x, y, r + dp, fill)
            fill.color = YELLOW
            c.drawCircle(x, y, r, fill)
            fill.color = Color.BLACK
            c.drawCircle(x, y, r * 0.45f, fill)
            return
        }
        fill.color = Color.WHITE
        c.drawCircle(x, y, r + dp, fill)
        val small = r < 8 * dp
        dash.color = GREY
        dash.strokeWidth = (if (small) 1.5f else 2f) * dp
        val gap = (2 * Math.PI * r / (if (small) 12 else 20)).toFloat() // số nét chẵn vòng
        dash.pathEffect = DashPathEffect(floatArrayOf(gap, gap), 0f)
        c.drawCircle(x, y, r, dash)
        if (!small) question(c, x, y, r * 1.35f, GREY)
    }

    /** Hình máy ảnh trên nền đen, khung toạ độ như watch/source/Signs.mc nhân hệ số [s]. */
    fun body(c: Canvas, x: Float, y: Float, s: Float, kind: Kind) {
        if (kind == Kind.SPOT) return triangle(c, x, y - 5 * s, 19 * s, s, true)
        val box = Path().apply {
            addRoundRect(RectF(x - 20 * s, y - 19 * s, x + 20 * s, y + 7 * s), 5 * s, 5 * s, Path.Direction.CW)
            op(Path().apply { addRect(x - 8 * s, y - 24 * s, x + 8 * s, y - 18 * s, Path.Direction.CW) }, Path.Op.UNION)
        }
        if (kind == Kind.SURE) {
            fill.color = YELLOW
            c.drawPath(box, fill)
            fill.color = Color.BLACK
            c.drawCircle(x, y - 6 * s, 8 * s, fill)
            return
        }
        dash.color = LIGHT
        dash.strokeWidth = 2.4f * s
        dash.pathEffect = DashPathEffect(floatArrayOf(5 * s, 3.5f * s), 0f)
        c.drawPath(box, dash)
        question(c, x, y - 6 * s, 21 * s, LIGHT)
    }

    /** Biển cảnh báo tâm (x, y), từ tâm tới đỉnh [r]; [edge] là bề dày viền trắng ngoài cùng. */
    private fun triangle(c: Canvas, x: Float, y: Float, r: Float, edge: Float, mark: Boolean) {
        fun shape(k: Float) = Path().apply {
            moveTo(x, y - k); lineTo(x + k * 0.95f, y + k * 0.7f); lineTo(x - k * 0.95f, y + k * 0.7f); close()
        }
        fill.color = Color.WHITE
        c.drawPath(shape(r + 2 * edge), fill)
        fill.color = RED
        c.drawPath(shape(r), fill)
        fill.color = YELLOW
        c.drawPath(shape(r * 0.72f), fill)
        if (!mark) return
        text.textSize = r * 0.95f
        text.color = Color.BLACK
        c.drawText("!", x, y + r * 0.42f, text)
    }

    private fun question(c: Canvas, x: Float, y: Float, size: Float, color: Int) {
        text.textSize = size
        text.color = color
        c.drawText("?", x, y + size * 0.36f, text)
    }

    /** Một dấu đứng riêng, cho phần giải thích. */
    class Sample(context: Context, private val kind: Kind) : View(context) {
        private val mark = CameraMark(context)
        private val dp = resources.displayMetrics.density

        override fun onDraw(c: Canvas) = mark.dot(c, width / 2f, height / 2f, 12 * dp, dp, kind)
    }

    companion object {
        val YELLOW = Color.rgb(0xFF, 0xD6, 0x00)
        val LIGHT = Color.rgb(0xBD, 0xBD, 0xBD)
        private val RED = Color.rgb(0xD5, 0x00, 0x00)
        private val GREY = Color.rgb(0x4A, 0x55, 0x68)
    }
}
