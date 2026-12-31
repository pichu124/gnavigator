package io.github.pichu124.gnavigator.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import io.github.pichu124.gnavigator.safety.RoadSign
import io.github.pichu124.gnavigator.safety.SignKind
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Hình biển báo của gói nạp thêm, dùng cho bản đồ và màn dẫn đường. Chỉ phân nhóm bằng hình; tên biển ghi bằng chữ. */
class SignMark(context: Context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Kit.bold(context); textAlign = Paint.Align.CENTER }

    fun draw(c: Canvas, x: Float, y: Float, r: Float, sign: RoadSign) = when (sign.kind.shape) {
        SignKind.Shape.SPEED -> {
            ring(c, x, y, r)
            label(c, "${sign.kmh}", x, y, r * (if (sign.kmh >= 100) 0.8f else 1.05f), Color.BLACK)
        }
        SignKind.Shape.BAN -> {
            ring(c, x, y, r)
            fill.color = RED
            c.save()
            c.rotate(45f, x, y)
            c.drawRect(x - r * 0.8f, y - r * 0.11f, x + r * 0.8f, y + r * 0.11f, fill)
            c.restore()
        }
        SignKind.Shape.STOP -> {
            fill.color = Color.WHITE
            c.drawPath(octagon(x, y, r * 1.08f), fill)
            fill.color = RED
            c.drawPath(octagon(x, y, r * 0.97f), fill)
            label(c, "STOP", x, y, r * 0.66f, Color.WHITE)
        }
        SignKind.Shape.DANGER -> {
            fill.color = RED
            c.drawPath(triangle(x, y, r * 1.12f), fill)
            fill.color = YELLOW
            c.drawPath(triangle(x, y, r * 0.8f), fill)
            label(c, "!", x, y + r * 0.12f, r, Color.BLACK)
        }
        SignKind.Shape.GIVE_WAY -> {
            c.save()
            c.rotate(180f, x, y)
            fill.color = RED
            c.drawPath(triangle(x, y, r * 1.12f), fill)
            fill.color = Color.WHITE
            c.drawPath(triangle(x, y, r * 0.68f), fill)
            c.restore()
        }
        SignKind.Shape.ORDER -> {
            disc(c, x, y, r, BLUE)
            label(c, "!", x, y, r * 1.2f, Color.WHITE)
        }
        SignKind.Shape.INFO -> {
            fill.color = Color.WHITE
            c.drawRect(x - r, y - r, x + r, y + r, fill)
            fill.color = BLUE
            c.drawRect(x - r * 0.9f, y - r * 0.9f, x + r * 0.9f, y + r * 0.9f, fill)
            label(c, "i", x, y, r * 1.2f, Color.WHITE)
        }
        SignKind.Shape.END -> {
            disc(c, x, y, r, Color.BLACK)
            disc(c, x, y, r * 0.86f, Color.WHITE)
            fill.color = Color.BLACK
            c.save()
            c.rotate(-45f, x, y)
            c.drawRect(x - r * 0.84f, y - r * 0.12f, x + r * 0.84f, y + r * 0.12f, fill)
            c.restore()
        }
    }

    private fun disc(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
        fill.color = Color.WHITE
        c.drawCircle(x, y, r * 1.08f, fill)
        fill.color = color
        c.drawCircle(x, y, r * 0.97f, fill)
    }

    private fun ring(c: Canvas, x: Float, y: Float, r: Float) {
        fill.color = Color.WHITE
        c.drawCircle(x, y, r * 1.08f, fill)
        fill.color = RED
        c.drawCircle(x, y, r, fill)
        fill.color = Color.WHITE
        c.drawCircle(x, y, r * 0.78f, fill)
    }

    private fun octagon(x: Float, y: Float, r: Float) = Path().apply {
        for (i in 0 until 8) {
            val a = (i + 0.5) * PI / 4
            val px = x + r * cos(a).toFloat()
            val py = y + r * sin(a).toFloat()
            if (i == 0) moveTo(px, py) else lineTo(px, py)
        }
        close()
    }

    private fun triangle(x: Float, y: Float, r: Float) = Path().apply {
        moveTo(x, y - r); lineTo(x + r * 0.95f, y + r * 0.7f); lineTo(x - r * 0.95f, y + r * 0.7f); close()
    }

    private fun label(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int) {
        text.textSize = size
        text.color = color
        c.drawText(s, x, y + size * 0.36f, text)
    }

    private companion object {
        val RED = Color.rgb(0xD5, 0x00, 0x00)
        val BLUE = Color.rgb(0x15, 0x5F, 0xB5)
        val YELLOW = Color.rgb(0xFF, 0xD6, 0x00)
    }
}
