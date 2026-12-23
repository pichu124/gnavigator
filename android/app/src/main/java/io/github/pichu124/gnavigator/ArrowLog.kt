package io.github.pichu124.gnavigator

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.provider.MediaStore
import io.github.pichu124.gnavigator.gmaps.GuidanceMessage
import io.github.pichu124.gnavigator.gmaps.Maneuver
import io.github.pichu124.gnavigator.ui.Kit
import java.io.File

/**
 * Giữ lại hình mũi tên của Google Maps chưa có trong bảng, để bổ sung sau. Chỉ có hình và cách app đã hiểu;
 * không có vị trí, tên đường hay giờ giấc.
 */
object ArrowLog {
    class Entry(val hash: String, val maneuver: Maneuver, val file: File)

    private const val MAX = 40
    private const val COLUMNS = 3
    private const val CELL = 240
    private const val ROW = 260

    private fun dir(context: Context) = File(context.filesDir, "arrows")

    fun keep(context: Context, hash: String, png: ByteArray, m: Maneuver) {
        val dir = dir(context).apply { mkdirs() }
        val name = "$hash-${m.name}.png"
        val names = dir.list() ?: return
        // Cùng một hình có thể lúc nhận ra, lúc không (điểm đến nhận theo quãng còn lại): giữ lần nhận ra.
        val old = names.firstOrNull { it.startsWith(hash) }
        if (old != null && (old == name || m == Maneuver.UNKNOWN)) return
        if (old != null) File(dir, old).delete() else if (names.size >= MAX) return
        File(dir, name).writeBytes(png)
    }

    fun entries(context: Context): List<Entry> = dir(context).listFiles().orEmpty().sortedBy { it.name }.mapNotNull { f ->
        val (hash, name) = f.nameWithoutExtension.split('-').takeIf { it.size == 2 } ?: return@mapNotNull null
        Maneuver.entries.firstOrNull { it.name == name }?.let { Entry(hash, it, f) }
    }.sortedBy { it.maneuver != Maneuver.UNKNOWN }

    fun label(m: Maneuver) = when (m) {
        Maneuver.STRAIGHT -> "đi thẳng"
        Maneuver.LEFT -> "bên trái"
        Maneuver.RIGHT -> "bên phải"
        Maneuver.U_TURN -> "quay đầu"
        Maneuver.ROUNDABOUT -> "vòng xuyến"
        Maneuver.MERGE -> "nhập làn"
        Maneuver.CONTINUE -> "đi tiếp"
        Maneuver.DESTINATION -> "nơi đến"
        Maneuver.UNKNOWN -> "chưa nhận ra"
    }

    /** Mọi hình trên một tấm ảnh, dưới mỗi hình ghi app đã hiểu là gì. */
    fun sheet(context: Context, list: List<Entry>): Bitmap {
        val out = Bitmap.createBitmap(COLUMNS * CELL, (list.size + COLUMNS - 1) / COLUMNS * ROW, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Kit.SIGN)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Kit.regular(context)
        for ((i, e) in list.withIndex()) {
            val x = i % COLUMNS * CELL
            val y = i / COLUMNS * ROW
            BitmapFactory.decodeFile(e.file.path)?.let { c.drawBitmap(it, null, Rect(x + 48, y + 16, x + 192, y + 160), paint) }
            paint.textSize = 28f
            c.drawText(label(e.maneuver), x + CELL / 2f, y + 200f, paint)
            paint.textSize = 18f
            c.drawText("${GuidanceMessage.code(e.maneuver)} ${e.hash}", x + CELL / 2f, y + 232f, paint)
        }
        return out
    }

    /** Ghi tấm ảnh vào thư mục Ảnh để gửi qua app khác. */
    fun export(context: Context, sheet: Bitmap): Uri? = runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "gnavigator-mui-ten.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/gnavigator")
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        resolver.openOutputStream(uri)?.use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: return null
        uri
    }.getOrNull()
}
