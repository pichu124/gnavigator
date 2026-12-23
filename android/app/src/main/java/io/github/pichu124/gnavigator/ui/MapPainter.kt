package io.github.pichu124.gnavigator.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import io.github.pichu124.gnavigator.safety.RoadData
import kotlin.math.abs
import kotlin.math.atan2

/** Toạ độ phẳng tính bằng mét; càng xa vĩ tuyến 21 càng méo theo chiều ngang, nhiều nhất khoảng 2% ở miền Bắc. Trục y hướng xuống nam, như màn hình. */
object Flat {
    private const val KX = 111_320 * 0.93358 // cos 21 độ
    private const val KY = 111_320.0
    fun x(lon: Double) = (lon - 105.8) * KX
    fun y(lat: Double) = (21.0 - lat) * KY
    fun lon(x: Double) = 105.8 + x / KX
    fun lat(y: Double) = 21.0 - y / KY
}

class Palette(val land: Int, val water: Int, val park: Int, val casing: Int, val small: Int, val main: Int, val big: Int,
              val text: Int, val halo: Int) {
    companion object {
        private fun c(rgb: Long) = (0xFF000000 or rgb).toInt()
        val DAY = Palette(c(0xF1EEE8), c(0xA8D4EE), c(0xCBE7BE), c(0xC9C4BA), c(0xFFFFFF), c(0xFDE9A9), c(0xF7C46C), c(0x3C3C3C), c(0xFFFFFF))
        val NIGHT = Palette(c(0x1B1F26), c(0x16324A), c(0x1D3327), c(0x11141A), c(0x3A414C), c(0x56604F), c(0x7A6438), c(0xD6D9DE), c(0x14171C))
    }
}

/** Tên đường đặt tại một điểm; [angle] độ, theo chiều kim đồng hồ trên bản đồ hướng bắc. */
class MapLabel(val text: String, val x: Double, val y: Double, val angle: Float, val rank: Int)

/** Ảnh nền đã vẽ xong, hướng bắc, tâm ([x], [y]) mét, [mpp] mét mỗi pixel ảnh. */
class MapFrame(val bitmap: Bitmap, val x: Double, val y: Double, val mpp: Double, val labels: List<MapLabel>) {
    val radiusM get() = bitmap.width / 2 * mpp
}

/** Vẽ nền bản đồ (đường, hồ, công viên) vào ảnh; gọi ở luồng nền vì có thể mất vài trăm ms. */
class MapPainter(private val data: RoadData) {
    private class Lines {
        var a = FloatArray(4096)
        var n = 0
        fun add(x1: Float, y1: Float, x2: Float, y2: Float) {
            if (n + 4 > a.size) a = a.copyOf(a.size * 2)
            a[n++] = x1; a[n++] = y1; a[n++] = x2; a[n++] = y2
        }
    }

    private class Named(val text: String, val rank: Int, val x: Double, val y: Double, val angle: Float, val len: Double)

    private val bigWays by lazy { (0 until data.wayCount).filter { data.roadClass(it) <= WIDE_CLASS }.toIntArray() }

    /** [scale]: pixel ảnh mỗi dp, để nét đường dày như nhau trên mọi máy. */
    fun paint(x: Double, y: Double, mpp: Double, side: Int, scale: Float, colors: Palette): MapFrame {
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.RGB_565)
        val c = Canvas(bitmap)
        c.drawColor(colors.land)
        val half = side / 2 * mpp
        val minX = x - half
        val minY = y - half
        grounds(c, minX, minY, mpp, side, colors)

        val perDp = mpp * scale
        val lowest = when { // cấp đường thấp nhất còn vẽ ở mức phóng này
            perDp < 5 -> 13
            perDp < 11 -> 11
            perDp < 30 -> 9
            perDp < 90 -> 7
            perDp < 300 -> 5
            else -> 3
        }
        val lines = Array(14) { Lines() }
        val names = HashMap<String, Named>()
        val la0 = (Flat.lat(y + half) * 1e6).toInt()
        val la1 = (Flat.lat(y - half) * 1e6).toInt()
        val lo0 = (Flat.lon(x - half) * 1e6).toInt()
        val lo1 = (Flat.lon(x + half) * 1e6).toInt()
        fun segment(w: Int, cls: Int, i: Int, j: Int) {
            val ax = Flat.x(data.lonE6[i] / 1e6)
            val ay = Flat.y(data.latE6[i] / 1e6)
            val bx = Flat.x(data.lonE6[j] / 1e6)
            val by = Flat.y(data.latE6[j] / 1e6)
            lines[cls].add(((ax - minX) / mpp).toFloat(), ((ay - minY) / mpp).toFloat(),
                ((bx - minX) / mpp).toFloat(), ((by - minY) / mpp).toFloat())
            val name = data.name(w)
            if (name.isNotEmpty() && !data.isLink(w)) {
                val len = abs(bx - ax) + abs(by - ay)
                val mx = (ax + bx) / 2
                val my = (ay + by) / 2
                // Đường dài: mỗi ô lớn một tên.
                val key = name + "|" + Math.floor(mx / (LABEL_CELL_DP * perDp)).toInt() + "|" + Math.floor(my / (LABEL_CELL_DP * perDp)).toInt()
                val old = names[key]
                if (old == null || len > old.len) {
                    names[key] = Named(name, cls, mx, my, Math.toDegrees(atan2(by - ay, bx - ax)).toFloat(), len)
                }
            }
        }
        if (lowest > WIDE_CLASS) data.forEachSegmentIn(la0, lo0, la1, lo1) { i ->
            val w = data.pointWay[i]
            val cls = data.roadClass(w)
            if (cls <= lowest) segment(w, cls, i, i + 1)
        } else for (w in bigWays) {
            // Nhìn rộng: chỉ xét đường lớn, và bỏ các điểm sát nhau dưới một pixel.
            val cls = data.roadClass(w)
            if (cls > lowest) continue
            val end = data.lastPoint(w)
            val step = (mpp / 0.11132).toInt()
            var i = data.firstPoint(w)
            for (j in i + 1..end) {
                val la = data.latE6[j]
                val lo = data.lonE6[j]
                if (j < end && abs(la - data.latE6[i]) < step && abs(lo - data.lonE6[i]) < step) continue
                if (maxOf(la, data.latE6[i]) >= la0 && minOf(la, data.latE6[i]) <= la1 &&
                    maxOf(lo, data.lonE6[i]) >= lo0 && minOf(lo, data.lonE6[i]) <= lo1) segment(w, cls, i, j)
                i = j
            }
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        for (cls in 13 downTo 0) {
            paint.color = colors.casing
            paint.strokeWidth = (width(cls, perDp) + 1.6f) * scale
            c.drawLines(lines[cls].a, 0, lines[cls].n, paint)
        }
        for (cls in 13 downTo 0) {
            paint.color = if (cls < 4) colors.big else if (cls < 10) colors.main else colors.small
            paint.strokeWidth = width(cls, perDp) * scale
            c.drawLines(lines[cls].a, 0, lines[cls].n, paint)
        }
        return MapFrame(bitmap, x, y, mpp, choose(names.values, perDp))
    }

    /** Bề rộng nét (dp): đường lớn dày hơn, phóng to thì dày thêm. */
    private fun width(cls: Int, perDp: Double): Float {
        val base = when {
            cls < 4 -> 7f
            cls < 6 -> 6.5f
            cls < 8 -> 5.5f
            cls < 10 -> 5f
            cls < 12 -> 3.6f
            else -> 2.2f
        }
        val zoom = when {
            perDp < 1.2 -> 2.0f
            perDp < 2.5 -> 1.4f
            perDp < 5 -> 1f
            perDp < 11 -> 0.7f
            perDp < 30 -> 0.55f
            else -> 0.4f
        }
        return base * zoom
    }

    /** Bỏ bớt tên đứng quá gần nhau; đường lớn được ưu tiên. */
    private fun choose(all: Collection<Named>, perDp: Double): List<MapLabel> {
        // Nhìn rộng thì chỉ ghi tên đường lớn, và thưa hơn.
        val wide = perDp >= 11
        val gap = LABEL_GAP_DP * perDp * (if (wide) 1.7 else 1.0)
        val out = ArrayList<MapLabel>()
        for (n in all.sortedWith(compareBy<Named> { it.rank }.thenByDescending { it.len })) {
            if (wide && n.rank >= (if (perDp >= 30) 6 else 8)) break
            if (out.none { abs(it.x - n.x) < gap && abs(it.y - n.y) < gap * 0.6 }) out.add(MapLabel(n.text, n.x, n.y, n.angle, n.rank))
            if (out.size >= 150) break
        }
        return out
    }

    private fun grounds(c: Canvas, minX: Double, minY: Double, mpp: Double, side: Int, colors: Palette) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val path = Path()
        for (pass in 0..1) for (g in data.grounds) { // công viên trước, hồ đè lên
            if (g.isWater != (pass == 1)) continue
            var x0 = Float.MAX_VALUE
            var y0 = Float.MAX_VALUE
            var x1 = -Float.MAX_VALUE
            var y1 = -Float.MAX_VALUE
            path.rewind()
            for (i in g.latE6.indices) {
                val px = ((Flat.x(g.lonE6[i] / 1e6) - minX) / mpp).toFloat()
                val py = ((Flat.y(g.latE6[i] / 1e6) - minY) / mpp).toFloat()
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                x0 = minOf(x0, px); x1 = maxOf(x1, px)
                y0 = minOf(y0, py); y1 = maxOf(y1, py)
            }
            if (x1 < 0 || y1 < 0 || x0 > side || y0 > side) continue
            path.close()
            paint.color = if (g.isWater) colors.water else colors.park
            c.drawPath(path, paint)
        }
    }

    private companion object {
        const val WIDE_CLASS = 7
        const val LABEL_CELL_DP = 260
        const val LABEL_GAP_DP = 90
    }
}
