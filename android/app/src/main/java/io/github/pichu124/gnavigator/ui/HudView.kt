package io.github.pichu124.gnavigator.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import io.github.pichu124.gnavigator.link.Hud
import io.github.pichu124.gnavigator.safety.RoadSign
import io.github.pichu124.gnavigator.safety.SignAhead
import io.github.pichu124.gnavigator.safety.SignKind
import kotlin.math.min

/**
 * Vẽ đúng những gì đồng hồ đang hiện, từ cùng các thông điệp ([Hud]).
 * [big] = false: dải chỉ dẫn đè lên bản đồ (như trang bản đồ của đồng hồ).
 * [big] = true: màn mũi tên lớn nền đen (như màn chính của đồng hồ).
 */
class HudView(context: Context, private val hud: Hud) : View(context) {
    var big = false
        set(value) {
            field = value
            invalidate()
        }
    /** Các biển báo sắp tới, gần trước, từ gói nạp thêm; chỉ có trên điện thoại, đồng hồ không hiện. */
    var signs: List<SignAhead> = emptyList()
    /** Phần bị thanh trạng thái và thanh điều hướng che. */
    var insetTop = 0
    var insetBottom = 0

    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)

    private val mark = CameraMark(context)
    private val signMark = SignMark(context)
    private val zero = Rect()
    private val face: Typeface = Kit.bold(context)

    private fun dp(v: Float) = v * density

    override fun onDraw(c: Canvas) {
        if (big) drawBig(c) else if (hud.guiding || hud.driving) drawOverMap(c)
        if (hud.over) {
            stroke.color = RED
            stroke.strokeWidth = dp(10f)
            c.drawRect(dp(5f), dp(5f), width - dp(5f), height - dp(5f), stroke)
        }
    }

    private fun drawOverMap(c: Canvas) {
        val w = width.toFloat()
        if (hud.guiding) {
            // Tấm biển chỉ đường: nền xanh, viền trắng lùi vào trong.
            val plate = RectF(dp(8f), insetTop + dp(6f), w - dp(8f), insetTop + stripHeight() - dp(4f))
            fill.color = Kit.SIGN
            c.drawRoundRect(plate, dp(12f), dp(12f), fill)
            stroke.color = Color.WHITE
            stroke.strokeWidth = dp(2.5f)
            plate.inset(dp(5f), dp(5f))
            c.drawRoundRect(plate, dp(8f), dp(8f), stroke)
            val cy = plate.centerY()
            arrow(c, hud.maneuver, dp(62f), cy, dp(0.72f))
            val left = dp(114f)
            val room = plate.right - dp(12f) - left
            if (hud.stepM < 0) label(c, "Đang tới", left, cy - dp(17f), 34f, Color.WHITE, Paint.Align.LEFT, room)
            else label(c, Format.distanceText(hud.stepM), left, cy - dp(17f), 40f, Color.WHITE, Paint.Align.LEFT, room)
            label(c, hud.road, left, cy + dp(21f), 22f, Color.WHITE, Paint.Align.LEFT, room)
        }
        val top = panelTop()
        if (hud.driving) {
            sign(c, dp(48f), top, dp(34f))
            if (hud.speedKmh >= 0) {
                fill.color = if (hud.over) RED else Color.BLACK
                val box = speedBox()
                val y = box.centerY()
                c.drawRoundRect(box, dp(12f), dp(12f), fill)
                label(c, "${hud.speedKmh}", dp(48f), y - dp(6f), 28f, Color.WHITE, Paint.Align.CENTER, dp(66f))
                label(c, "km/h", dp(48f), y + dp(17f), 12f, LIGHT, Paint.Align.CENTER, dp(66f))
            }
        }
        if (hud.cameraM >= 0 || hud.maybeCameraM >= 0) {
            fill.color = Color.BLACK
            c.drawRoundRect(cameraBox(), dp(12f), dp(12f), fill)
            camera(c, w - dp(56f), top - dp(4f), dp(1.15f))
        }
        signs.forEachIndexed { i, (s, m) ->
            val box = signBox(i)
            fill.color = Color.BLACK
            c.drawRoundRect(box, dp(12f), dp(12f), fill)
            signMark.draw(c, box.left + dp(27f), box.centerY(), dp(18f), s)
            val left = box.left + dp(54f)
            val room = box.right - dp(8f) - left
            label(c, signName(s), left, box.centerY() - dp(11f), 15f, Color.WHITE, Paint.Align.LEFT, room)
            label(c, Format.distanceText(m), left, box.centerY() + dp(12f), 17f, CameraMark.YELLOW, Paint.Align.LEFT, room)
        }
    }

    private fun signName(s: RoadSign) = (if (s.kind == SignKind.SPEED) "Biển ${s.kmh} km/h" else s.kind.label) + if (s.conditional) " (có biển phụ)" else ""

    fun stripHeight() = dp(126f)

    private fun panelTop() = insetTop + (if (hud.guiding) stripHeight() else dp(76f)) + dp(44f)
    private fun speedBox() = (panelTop() + (if (hud.limit > 0) dp(76f) else 0f)).let { RectF(dp(14f), it - dp(28f), dp(82f), it + dp(28f)) }
    private fun cameraBox() = panelTop().let { RectF(width - dp(98f), it - dp(38f), width - dp(14f), it + dp(38f)) }

    /** Dưới ô camera, sát mép phải, biển sau ở dưới biển trước; rộng theo tên biển nhưng không lấn sang ô tốc độ. */
    private fun signBox(i: Int): RectF {
        text.textSize = dp(15f)
        text.typeface = face
        val wide = (dp(66f) + text.measureText(signName(signs[i].sign))).coerceIn(dp(130f), width - dp(110f))
        val top = (if (hud.cameraM >= 0 || hud.maybeCameraM >= 0) cameraBox().bottom + dp(8f) else cameraBox().top) + i * dp(62f)
        return RectF(width - dp(14f) - wide, top, width - dp(14f), top + dp(56f))
    }

    /** Các ô đang đè lên bản đồ, để tên đường tránh ra. */
    fun panels(): List<RectF> = listOfNotNull(
        if (hud.driving && hud.limit > 0) panelTop().let { RectF(dp(14f), it - dp(34f), dp(82f), it + dp(34f)) } else null,
        if (hud.driving && hud.speedKmh >= 0) speedBox() else null,
        if (hud.cameraM >= 0 || hud.maybeCameraM >= 0) cameraBox() else null,
    ) + signs.indices.map(::signBox)

    private fun summary() = Format.clock(hud.etaMin) + if (hud.remainM >= 0) ", còn ${Format.distanceText(hud.remainM)}" else ""

    /** Khung vuông giữa màn hình, tỉ lệ các phần lấy từ GnavView.mc. */
    private fun drawBig(c: Canvas) {
        c.drawColor(Color.BLACK)
        val side = min(width.toFloat(), (height - insetTop - insetBottom).toFloat())
        val cx = width / 2f
        val y0 = insetTop + (height - insetTop - insetBottom - side) * 0.35f
        val u = side / 454f
        fun y(part: Float) = y0 + side * part
        stroke.strokeWidth = 8 * u
        stroke.color = if (hud.over) RED else RING
        c.drawCircle(cx, y(0.5f), side / 2 - 8 * u, stroke)
        val sp = u / density // để cỡ chữ theo khung, không theo sp
        when {
            hud.guiding -> {
                label(c, summary(), cx, y(0.115f), 27 * sp, LIGHT, Paint.Align.CENTER, side * 0.6f)
                arrow(c, hud.maneuver, cx, y(0.28f), u)
                if (hud.stepM < 0) label(c, "Đang tới", cx, y(0.50f), 52 * sp, Color.WHITE, Paint.Align.CENTER, side * 0.6f)
                else label(c, Format.distanceText(hud.stepM), cx, y(0.50f), 70 * sp, Color.WHITE, Paint.Align.CENTER, side * 0.58f)
                val lines = wrap(hud.road, 36 * sp, side * 0.70f)
                lines.forEachIndexed { i, s -> label(c, s, cx, y(0.66f) + i * 44 * u, 36 * sp, Color.WHITE, Paint.Align.CENTER, side * 0.70f) }
                if (hud.driving && hud.speedKmh >= 0)
                    label(c, "${hud.speedKmh} km/h", cx, y(0.90f), 27 * sp, if (hud.over) RED else LIGHT, Paint.Align.CENTER, side * 0.4f)
            }
            hud.driving -> {
                label(c, "${hud.speedKmh.coerceAtLeast(0)}", cx, y(0.40f), 120 * sp, if (hud.over) RED else Color.WHITE, Paint.Align.CENTER, side * 0.6f)
                label(c, "km/h", cx, y(0.57f), 30 * sp, LIGHT, Paint.Align.CENTER, side * 0.5f)
                label(c, hud.hereRoad, cx, y(0.72f), 32 * sp, Color.WHITE, Paint.Align.CENTER, side * 0.68f)
            }
            else -> label(c, "Chưa dẫn đường", cx, y(0.5f), 36 * sp, Color.WHITE, Paint.Align.CENTER, side * 0.7f)
        }
        sign(c, cx - side * 0.385f, y(0.50f), 34 * u)
        if (hud.cameraM >= 0 || hud.maybeCameraM >= 0) camera(c, cx + side * 0.375f, y(0.48f), 1.1f * u)
    }

    private fun wrap(s: String, size: Float, maxW: Float): List<String> {
        text.textSize = size * density
        text.typeface = face
        val n = text.breakText(s, true, maxW, null)
        if (n >= s.length) return listOf(s)
        val cut = s.lastIndexOf(' ', n).let { if (it <= 0) n else it }
        return listOf(s.substring(0, cut), s.substring(cut).trim())
    }

    private fun label(c: Canvas, s: String, x: Float, cy: Float, sizeDp: Float, color: Int, align: Paint.Align, maxW: Float) {
        text.textSize = sizeDp * density
        text.typeface = face
        text.color = color
        text.textAlign = align
        val fit = TextUtils.ellipsize(s, text, maxW, TextUtils.TruncateAt.END).toString()
        text.getTextBounds("0", 0, 1, zero) // canh giữa theo chữ số, vì phông biển báo có phần dưới dài hơn phần trên
        c.drawText(fit, x, cy + zero.height() / 2f, text)
    }

    private fun sign(c: Canvas, x: Float, y: Float, r: Float) {
        if (hud.limit <= 0) return
        fill.color = if (hud.over || hud.confirmed) RED else DARK
        c.drawCircle(x, y, r, fill)
        fill.color = if (hud.over) RED else Color.WHITE
        c.drawCircle(x, y, r * 0.78f, fill)
        label(c, "${hud.limit}", x, y, r * (if (hud.limit >= 100) 0.75f else 0.95f) / density,
            if (hud.over) Color.WHITE else Color.BLACK, Paint.Align.CENTER, r * 2)
    }

    private fun camera(c: Canvas, x: Float, y: Float, s: Float) {
        val kind = if (hud.cameraM >= 0) CameraMark.Kind.SURE else if (hud.isSpot) CameraMark.Kind.SPOT else CameraMark.Kind.MAYBE
        mark.body(c, x, y, s, kind)
        val m = if (kind == CameraMark.Kind.SURE) hud.cameraM else hud.maybeCameraM
        label(c, Format.distanceText(m), x, y + 21 * s, 17 * s / density, if (kind == CameraMark.Kind.MAYBE) LIGHT else CameraMark.YELLOW, Paint.Align.CENTER, 74 * s)
    }

    /** Cùng hình với watch/source/Arrows.mc: khung toạ độ khoảng -50..50 nhân hệ số s. */
    private fun arrow(c: Canvas, code: String, cx: Float, cy: Float, s: Float) {
        c.save()
        c.translate(cx, cy)
        c.scale(s, s)
        stroke.strokeWidth = 12f
        stroke.color = Color.WHITE
        fill.color = Color.WHITE
        when (code) {
            "S" -> { c.drawLine(0f, 45f, 0f, -24f, stroke); head(c, 0f, -46f, 0, -1) }
            "R", "L" -> {
                c.scale(if (code == "R") 1f else -1f, 1f)
                val p = Path().apply { moveTo(-20f, 45f); lineTo(-20f, 0f); arcTo(-20f, -25f, 30f, 25f, 180f, 90f, false); lineTo(28f, -25f) }
                c.drawPath(p, stroke)
                head(c, 50f, -25f, 1, 0)
            }
            "U" -> {
                val p = Path().apply { moveTo(20f, 45f); lineTo(20f, -10f); arcTo(-20f, -30f, 20f, 10f, 0f, -180f, false); lineTo(-20f, 12f) }
                c.drawPath(p, stroke)
                head(c, -20f, 36f, 0, 1)
            }
            "O" -> {
                stroke.color = DIM
                stroke.strokeWidth = 8f
                c.drawCircle(0f, -5f, 20f, stroke)
                stroke.color = Color.WHITE
                stroke.strokeWidth = 12f
                val p = Path().apply { moveTo(0f, 45f); lineTo(0f, 15f); arcTo(-20f, -25f, 20f, 15f, 90f, -90f, false); lineTo(28f, -5f) }
                c.drawPath(p, stroke)
                head(c, 50f, -5f, 1, 0)
            }
            "M" -> {
                stroke.color = DIM
                c.drawLine(-34f, 42f, 8f, 2f, stroke)
                stroke.color = Color.WHITE
                c.drawLine(8f, 45f, 8f, -24f, stroke)
                head(c, 8f, -46f, 0, -1)
            }
            "C" -> {
                c.drawLine(-26f, 45f, 0f, 8f, stroke)
                c.drawLine(26f, 45f, 0f, 8f, stroke)
                c.drawLine(0f, 8f, 0f, -24f, stroke)
                head(c, 0f, -46f, 0, -1)
            }
            "D" -> {
                c.drawCircle(0f, -14f, 25f, fill)
                c.drawPath(Path().apply { moveTo(-21f, 0f); lineTo(21f, 0f); lineTo(0f, 42f); close() }, fill)
                fill.color = Color.BLACK
                c.drawCircle(0f, -14f, 9f, fill)
            }
            else -> label(c, "?", 0f, 0f, 70f / density, Color.WHITE, Paint.Align.CENTER, 100f)
        }
        c.restore()
    }

    private fun head(c: Canvas, tx: Float, ty: Float, dx: Int, dy: Int) {
        val bx = tx - dx * 24
        val by = ty - dy * 24
        c.drawPath(Path().apply {
            moveTo(tx, ty)
            lineTo(bx - dy * 21, by + dx * 21)
            lineTo(bx + dy * 21, by - dx * 21)
            close()
        }, fill)
    }

    private companion object {
        val RED = Color.rgb(0xE5, 0x1C, 0x23)
        val LIGHT = Color.rgb(0xBD, 0xBD, 0xBD)
        val DARK = Color.rgb(0x61, 0x61, 0x61)
        val DIM = Color.rgb(0x6E, 0x6E, 0x6E)
        val RING = Color.rgb(0x26, 0x26, 0x26)
    }
}
