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
import io.github.pichu124.gnavigator.link.Ring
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
    /** Phần bị thanh trạng thái, thanh điều hướng, tai thỏ và bảng dưới che. */
    var insetTop = 0
    var insetBottom = 0
    var insetLeft = 0
    var insetRight = 0
    /** Đang đi lệch, chưa có tuyến mới: mũi tên và số mét cũ không còn đúng. */
    var offRoute = false
    /** Đang chạy mà không có vị trí: tốc độ, camera cũ không còn đúng. */
    var gpsLost = false
    /** Các nút nổi đang hiện, để thẻ tránh ra: số nút góc trái, và nút về vị trí. */
    var leftButtons = 0
    var recenter = false

    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)

    private val mark = CameraMark(context)
    private val signMark = SignMark(context)
    private val approach = Approach()
    private val plate = Paint(Paint.ANTI_ALIAS_FLAG)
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
            val plate = RectF(insetLeft + dp(8f), insetTop + dp(6f), w - insetRight - dp(8f), insetTop + stripHeight() - dp(4f))
            card(c, plate, Kit.SIGN)
            stroke.color = Color.WHITE
            stroke.strokeWidth = dp(2f)
            plate.inset(dp(5f), dp(5f))
            c.drawRoundRect(plate, dp(11.5f), dp(11.5f), stroke)
            val cy = plate.centerY()
            arrow(c, if (offRoute) "?" else hud.maneuver, insetLeft + dp(62f), cy, dp(0.72f))
            val left = insetLeft + dp(114f)
            val room = roadRoom()
            val lines = roadLines()
            // Hai dòng chữ thì tấm biển cao thêm đúng một dòng, số mét vẫn cách mép trên như cũ.
            val top = plate.top + dp(41f)
            if (hud.stepM < 0 || offRoute) label(c, if (offRoute) "Đi lệch tuyến" else "Đang tới", left, top, 34f, Color.WHITE, Paint.Align.LEFT, room, shrink = true)
            else label(c, Format.distanceText(hud.stepM), left, top, 40f, Color.WHITE, Paint.Align.LEFT, room)
            lines.forEachIndexed { i, s -> label(c, s, left, top + dp(38f + i * LINE_DP), ROAD_DP, Color.WHITE, Paint.Align.LEFT, room, shrink = i > 0) }
        }
        val places = places()
        places.speedBox?.let { b ->
            // Biển giới hạn và tốc độ đang chạy chung một thẻ để so được bằng một cái liếc.
            val box = b.rect()
            val signX = if (places.wide) box.left + dp(40f) else box.centerX()
            val numberX = if (places.wide) box.right - dp(40f) else box.centerX()
            card(c, box, if (hud.over) RED else CARD)
            if (hud.limit > 0) {
                if (hud.over) { // viền trắng để biển không chìm vào thẻ đỏ
                    fill.color = Color.WHITE
                    c.drawCircle(signX, box.top + dp(40f), dp(35f), fill)
                }
                sign(c, signX, box.top + dp(40f), dp(if (hud.over) 32.5f else 33f), invert = false)
            }
            if (showsSpeed()) {
                val y = if (places.wide) box.centerY() - dp(3f) else box.bottom - dp(31f)
                label(c, speedText(), numberX, y - dp(6f), 30f, Color.WHITE, Paint.Align.CENTER, dp(70f))
                label(c, if (gpsLost) "Mất GPS" else "km/h", numberX, y + dp(17f), 12f, if (hud.over) Color.WHITE else LIGHT, Paint.Align.CENTER, dp(74f))
            }
        }
        places.cameraBox?.let { b ->
            val kind = cameraKind()
            val m = cameraM()
            val box = b.rect()
            card(c, box, CARD)
            mark.body(c, box.left + dp(33f), box.centerY() - dp(3f), dp(22f), dp(1f), kind)
            val left = box.left + dp(66f)
            val room = box.right - dp(10f) - left
            label(c, cameraName(kind), left, box.centerY() - dp(18f), 15f, Color.WHITE, Paint.Align.LEFT, room)
            label(c, Format.distanceText(m), left, box.centerY() + dp(9f), 25f, if (kind == CameraMark.Kind.MAYBE) Color.WHITE else CameraMark.YELLOW, Paint.Align.LEFT, room)
            // Thanh ngắn dần khi tới gần, để biết còn bao xa mà không phải đọc số.
            val bar = RectF(box.left + dp(12f), box.bottom - dp(10f), box.right - dp(12f), box.bottom - dp(6f))
            fill.color = TRACK
            c.drawRoundRect(bar, dp(2f), dp(2f), fill)
            bar.right = bar.left + bar.width() * approach.left(m)
            fill.color = if (kind == CameraMark.Kind.MAYBE) LIGHT else CameraMark.YELLOW
            c.drawRoundRect(bar, dp(2f), dp(2f), fill)
        } ?: approach.left(-1)
        places.signBoxes.forEachIndexed { i, b ->
            val (s, m) = signs[i]
            val box = b.rect()
            card(c, box, CARD)
            signMark.draw(c, box.left + dp(29f), box.centerY(), dp(18f), s)
            val left = box.left + dp(56f)
            val room = box.right - dp(10f) - left
            label(c, signName(s), left, box.centerY() - dp(11f), 15f, Color.WHITE, Paint.Align.LEFT, room)
            label(c, Format.distanceText(m), left, box.centerY() + dp(12f), 17f, CameraMark.YELLOW, Paint.Align.LEFT, room)
        }
    }

    private fun card(c: Canvas, box: RectF, color: Int) {
        plate.color = color
        plate.setShadowLayer(dp(5f), 0f, dp(2f), SHADOW)
        c.drawRoundRect(box, dp(16f), dp(16f), plate)
    }

    private fun showsSpeed() = hud.driving && (gpsLost || hud.speedKmh >= 0)
    private fun speedText() = if (gpsLost || hud.speedKmh < 0) "--" else "${hud.speedKmh}"
    private fun hasCamera() = !gpsLost && (hud.cameraM >= 0 || hud.maybeCameraM >= 0)
    private fun cameraKind() = if (hud.cameraM >= 0) CameraMark.Kind.SURE else if (hud.isSpot) CameraMark.Kind.SPOT else CameraMark.Kind.MAYBE
    private fun cameraM() = if (hud.cameraM >= 0) hud.cameraM else hud.maybeCameraM
    private fun cameraName(k: CameraMark.Kind) = when (k) {
        CameraMark.Kind.SURE -> "Camera"
        CameraMark.Kind.MAYBE -> "Có thể có camera"
        CameraMark.Kind.SPOT -> "Hay phạt tốc độ"
    }

    private fun signName(s: RoadSign) = (if (s.kind == SignKind.SPEED) "Biển ${s.kmh} km/h" else s.kind.label) + if (s.conditional) " (có biển phụ)" else ""

    /** Chiều cao tấm biển chỉ đường, kể cả khoảng hở trên dưới; tên đường xuống hai dòng thì cao thêm. */
    fun stripHeight() = dp(126f + if (width > 0 && roadLines().size > 1) LINE_DP else 0f)

    private fun roadRoom() = width - insetLeft - insetRight - dp(25f + 114f)

    private fun roadLines(): List<String> {
        if (offRoute) return listOf("Đang tìm lại đường…")
        text.textSize = dp(ROAD_DP)
        text.typeface = face
        return RoadLine.lines(hud.road, roadRoom(), text::measureText, ::cut)
    }

    private fun cut(s: String, room: Float) = TextUtils.ellipsize(s, text, room, TextUtils.TruncateAt.END).toString()

    /** Chỗ của các thẻ và các nút nổi lúc này. */
    fun places(): HudLayout {
        val top = insetTop + (if (hud.guiding) stripHeight() else dp(76f)) + dp(8f)
        val room = Box(insetLeft.toFloat(), top, (width - insetRight).toFloat(), (height - insetBottom).toFloat())
        return HudLayout(room, density, hud.driving && hud.limit > 0, showsSpeed(),
            if (hasCamera()) cardWidth(cameraName(cameraKind()), dp(80f)) else null,
            if (gpsLost) emptyList() else signs.map { cardWidth(signName(it.sign), dp(68f)) }, leftButtons, recenter)
    }

    /** Thẻ rộng theo tên. */
    private fun cardWidth(name: String, extra: Float): Float {
        text.textSize = dp(15f)
        text.typeface = face
        return extra + text.measureText(name)
    }

    private fun Box.rect() = RectF(left, top, right, bottom)

    /** Các ô đang đè lên bản đồ, để tên đường tránh ra. */
    fun panels(): List<RectF> = places().let { listOfNotNull(it.speedBox, it.cameraBox) + it.signBoxes }.map { it.rect() }

    private fun summary() = Format.clock(hud.etaMin) + if (hud.remainM >= 0) ", còn ${Format.distanceText(hud.remainM)}" else ""

    /** Khung vuông giữa màn hình, tỉ lệ các phần lấy từ GnavView.mc. */
    private fun drawBig(c: Canvas) {
        c.drawColor(Color.BLACK)
        val side = min((width - insetLeft - insetRight).toFloat(), (height - insetTop - insetBottom).toFloat())
        val cx = (insetLeft + width - insetRight) / 2f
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
                arrow(c, if (offRoute) "?" else hud.maneuver, cx, y(0.28f), u)
                if (hud.stepM < 0 || offRoute) label(c, if (offRoute) "Lệch tuyến" else "Đang tới", cx, y(0.50f), 52 * sp, Color.WHITE, Paint.Align.CENTER, side * 0.6f)
                else label(c, Format.distanceText(hud.stepM), cx, y(0.50f), 70 * sp, Color.WHITE, Paint.Align.CENTER, side * 0.58f)
                val lines = wrap(if (offRoute) "Đang tìm lại đường…" else hud.road, 36 * sp, side * 0.70f)
                lines.forEachIndexed { i, s -> label(c, s, cx, y(0.66f) + i * 44 * u, 36 * sp, Color.WHITE, Paint.Align.CENTER, side * 0.70f, shrink = i > 0) }
                if (showsSpeed())
                    label(c, if (gpsLost) "Mất GPS" else "${hud.speedKmh} km/h", cx, y(0.90f), 27 * sp, if (hud.over) RED else LIGHT, Paint.Align.CENTER, side * 0.4f)
            }
            hud.driving -> {
                label(c, speedText(), cx, y(0.40f), 120 * sp, if (hud.over) RED else Color.WHITE, Paint.Align.CENTER, side * 0.6f)
                label(c, if (gpsLost) "Mất GPS" else "km/h", cx, y(0.57f), 30 * sp, LIGHT, Paint.Align.CENTER, side * 0.5f)
                label(c, hud.hereRoad, cx, y(0.72f), 32 * sp, Color.WHITE, Paint.Align.CENTER, side * 0.68f)
            }
            else -> label(c, "Chưa dẫn đường", cx, y(0.5f), 36 * sp, Color.WHITE, Paint.Align.CENTER, side * 0.7f)
        }
        sign(c, cx - side * 0.385f, y(0.50f), 34 * u)
        if (hasCamera()) camera(c, cx + side * 0.375f, y(0.48f), 1.1f * u)
    }

    private fun wrap(s: String, size: Float, maxW: Float): List<String> {
        text.textSize = size * density
        text.typeface = face
        if (RoadLine.hasThen(s)) return RoadLine.lines(s, maxW, text::measureText, ::cut)
        val n = text.breakText(s, true, maxW, null)
        if (n >= s.length) return listOf(s)
        val cut = s.lastIndexOf(' ', n).let { if (it <= 0) n else it }
        return listOf(s.substring(0, cut), s.substring(cut).trim())
    }

    private fun label(c: Canvas, s: String, x: Float, cy: Float, sizeDp: Float, color: Int, align: Paint.Align, maxW: Float,
                      /** Chữ không được cắt: hơi thừa thì viết nhỏ lại. */
                      shrink: Boolean = false) {
        text.textSize = sizeDp * density
        text.typeface = face
        if (shrink) text.measureText(s).let { if (it > maxW) text.textSize *= (maxW / it).coerceAtLeast(0.6f) * 0.99f }
        text.color = color
        text.textAlign = align
        val fit = TextUtils.ellipsize(s, text, maxW, TextUtils.TruncateAt.END).toString()
        text.getTextBounds("0", 0, 1, zero) // canh giữa theo chữ số, vì phông biển báo có phần dưới dài hơn phần trên
        c.drawText(fit, x, cy + zero.height() / 2f, text)
    }

    private fun sign(c: Canvas, x: Float, y: Float, r: Float, invert: Boolean = hud.over) {
        if (hud.limit <= 0) return
        fill.color = if (hud.over || hud.confirmed) RED else DARK
        c.drawCircle(x, y, r, fill)
        fill.color = if (invert) RED else Color.WHITE
        c.drawCircle(x, y, r * 0.78f, fill)
        label(c, "${hud.limit}", x, y, r * (if (hud.limit >= 100) 0.75f else 0.95f) / density,
            if (invert) Color.WHITE else Color.BLACK, Paint.Align.CENTER, r * 2)
    }

    private fun camera(c: Canvas, x: Float, y: Float, s: Float) {
        val kind = cameraKind()
        mark.body(c, x, y - 12 * s, 24 * s, s, kind)
        label(c, Format.distanceText(cameraM()), x, y + 25 * s, 17 * s / density, if (kind == CameraMark.Kind.MAYBE) LIGHT else CameraMark.YELLOW, Paint.Align.CENTER, 74 * s)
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
                val ring = Ring(hud.outDeg)
                c.drawPath(Path().apply { moveTo(0f, 45f); lineTo(0f, 15f); arcTo(-20f, -25f, 20f, 15f, 90f, ring.sweepDeg, false) }, stroke)
                // Nét ra và đầu mũi tên vẽ như khi ra bên phải, rồi xoay quanh tâm vòng.
                c.rotate(ring.exitDeg, 0f, -5f)
                c.drawLine(20f, -5f, 28f, -5f, stroke)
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
        val CARD = Color.rgb(0x14, 0x19, 0x22)
        val TRACK = Color.rgb(0x3A, 0x42, 0x50)
        const val ROAD_DP = 22f
        const val LINE_DP = 27f
        const val SHADOW = 0x59000000
        val RING = Color.rgb(0x26, 0x26, 0x26)
    }
}
