package io.github.pichu124.gnavigator.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/**
 * Dấu camera, dùng chung cho bản đồ, màn dẫn đường và phần giải thích trong Cài đặt.
 * Chắc chắn: ghim vàng, hình camera đen. Chưa chắc: ghim trắng viền nét đứt, camera xám kèm dấu hỏi;
 * khác cả hình lẫn màu để nhìn thoáng qua (hoặc khó phân biệt màu) vẫn không nhầm.
 * Chỗ hay phạt tốc độ không phải camera nên mang hình biển cảnh báo: tam giác vàng viền đỏ, dấu chấm than.
 */
class CameraMark(context: Context) {
    enum class Kind { SURE, MAYBE, SPOT }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Kit.bold(context); textAlign = Paint.Align.CENTER }

    /** Ghim trên bản đồ, tâm phần tròn ở (x, y); [pin]: có mũi nhọn chỉ xuống chỗ đặt, dài tới y + [TIP] * r. */
    fun dot(c: Canvas, x: Float, y: Float, r: Float, dp: Float, kind: Kind, pin: Boolean = false) {
        if (kind == Kind.SPOT) return triangle(c, x, y, r * 1.25f, dp, r >= 8 * dp)
        if (kind == Kind.MAYBE && r < 5 * dp) { // nhìn rộng có hàng trăm chỗ: chỉ còn chấm xám cho đỡ rối
            fill.color = Color.WHITE
            c.drawCircle(x, y, r + dp, fill)
            fill.color = GREY
            c.drawCircle(x, y, r, fill)
            return
        }
        val outer = shape(x, y, r + 1.5f * dp, r, pin)
        shade.color = Color.WHITE
        shade.setShadowLayer(2.5f * dp, 0f, dp, SHADOW)
        c.drawPath(outer, shade)
        if (kind == Kind.SURE) {
            fill.color = YELLOW
            c.drawPath(shape(x, y, r, r - 2 * dp, pin), fill)
            glyph(c, x, y, r * 0.74f, INK)
            return
        }
        dash.color = GREY
        dash.strokeWidth = (if (r < 8 * dp) 1.1f else 1.6f) * dp
        val gap = (2 * Math.PI * r / (if (r < 8 * dp) 14 else 22)).toFloat() // số nét chẵn vòng
        dash.pathEffect = DashPathEffect(floatArrayOf(gap, gap), 0f)
        c.drawCircle(x, y, r - 0.6f * dp, dash)
        glyph(c, x, y, r * 0.62f, GREY)
        if (r >= 8 * dp) badge(c, x + r * 0.8f, y - r * 0.75f, r * 0.55f)
    }

    /** Hình tròn, kèm mũi nhọn nếu [pin]; [base]: bán kính gốc để viền ngoài và ruột có mũi song song. */
    private fun shape(x: Float, y: Float, r: Float, base: Float, pin: Boolean) = Path().apply {
        addCircle(x, y, r, Path.Direction.CW)
        if (pin) op(Path().apply {
            moveTo(x - r * 0.6f, y + r * 0.7f); lineTo(x + r * 0.6f, y + r * 0.7f); lineTo(x, y + base * 0.1f + r * (TIP - 0.1f)); close()
        }, Path.Op.UNION)
    }

    /** Camera thân dài gắn trên giá, vừa trong hình tròn bán kính [s]. */
    fun glyph(c: Canvas, x: Float, y: Float, s: Float, color: Int) {
        fill.color = color
        c.save()
        c.translate(x, y)
        c.scale(s, s)
        // giá đỡ: đế gắn cột và tay đòn
        c.drawRoundRect(-0.98f, 0.12f, -0.76f, 0.88f, 0.08f, 0.08f, fill)
        c.drawPath(Path().apply { moveTo(-0.8f, 0.4f); lineTo(-0.3f, 0.4f); lineTo(-0.12f, -0.05f); lineTo(0.16f, 0.05f); lineTo(-0.1f, 0.64f); lineTo(-0.8f, 0.64f); close() }, fill)
        // thân máy chúc xuống phía trước
        c.rotate(18f)
        c.drawRoundRect(-0.88f, -0.66f, 0.62f, -0.02f, 0.13f, 0.13f, fill)
        c.drawPath(Path().apply { moveTo(0.7f, -0.56f); lineTo(0.94f, -0.66f); lineTo(0.94f, -0.02f); lineTo(0.7f, -0.12f); close() }, fill)
        c.restore()
    }

    /** Hình trong ô cảnh báo nền tối, tâm (x, y), nửa bề ngang [r]. */
    fun body(c: Canvas, x: Float, y: Float, r: Float, dp: Float, kind: Kind) = when (kind) {
        Kind.SPOT -> triangle(c, x, y + r * 0.12f, r * 1.05f, dp, true)
        Kind.SURE -> {
            fill.color = YELLOW
            c.drawCircle(x, y, r, fill)
            glyph(c, x, y, r * 0.72f, INK)
        }
        Kind.MAYBE -> {
            dash.color = LIGHT
            dash.strokeWidth = r * 0.09f
            val gap = (2 * Math.PI * r / 22).toFloat()
            dash.pathEffect = DashPathEffect(floatArrayOf(gap, gap), 0f)
            c.drawCircle(x, y, r * 0.95f, dash)
            glyph(c, x, y, r * 0.62f, LIGHT)
            badge(c, x + r * 0.78f, y - r * 0.72f, r * 0.42f)
        }
    }

    private fun badge(c: Canvas, x: Float, y: Float, r: Float) {
        fill.color = Color.WHITE
        c.drawCircle(x, y, r * 1.18f, fill)
        fill.color = GREY
        c.drawCircle(x, y, r, fill)
        text.textSize = r * 1.7f
        text.color = Color.WHITE
        c.drawText("?", x, y + r * 0.62f, text)
    }

    /** Biển cảnh báo tâm (x, y), từ tâm tới đỉnh [r]; [edge] là bề dày viền trắng ngoài cùng. */
    private fun triangle(c: Canvas, x: Float, y: Float, r: Float, edge: Float, mark: Boolean) {
        fun shape(k: Float) = Path().apply {
            moveTo(x, y - k); lineTo(x + k * 0.95f, y + k * 0.7f); lineTo(x - k * 0.95f, y + k * 0.7f); close()
        }
        shade.color = Color.WHITE
        shade.setShadowLayer(2.5f * edge, 0f, edge, SHADOW)
        c.drawPath(shape(r + 2 * edge), shade)
        fill.color = RED
        c.drawPath(shape(r), fill)
        fill.color = YELLOW
        c.drawPath(shape(r * 0.72f), fill)
        if (!mark) return
        text.textSize = r * 0.95f
        text.color = Color.BLACK
        c.drawText("!", x, y + r * 0.42f, text)
    }

    /** Một dấu đứng riêng, cho phần giải thích. */
    class Sample(context: Context, private val kind: Kind) : View(context) {
        private val mark = CameraMark(context)
        private val dp = resources.displayMetrics.density

        override fun onDraw(c: Canvas) = mark.dot(c, width / 2f, height / 2f, 14 * dp, dp, kind)
    }

    companion object {
        /** Mũi ghim cách tâm phần tròn chừng này lần bán kính. */
        const val TIP = 1.6f
        val YELLOW = Color.rgb(0xFF, 0xD0, 0x1F)
        val LIGHT = Color.rgb(0xC4, 0xCB, 0xD6)
        private const val SHADOW = 0x66000000
        private val INK = Color.rgb(0x12, 0x18, 0x22)
        private val RED = Color.rgb(0xD5, 0x00, 0x00)
        private val GREY = Color.rgb(0x5A, 0x66, 0x7A)
    }
}
