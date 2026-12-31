package io.github.pichu124.gnavigator.safety

import kotlin.math.PI
import kotlin.math.cos

/**
 * Tuyến xe đang theo: đường gấp khúc, và đang ở mét thứ mấy. [toEnd]: tuyến kết thúc ở nơi đến;
 * false: chỉ biết một khúc ngắn, hết khúc thì xe còn đi tiếp theo đường đó.
 */
class Planned(
    val lat: DoubleArray, val lon: DoubleArray, val way: IntArray, val metersAt: DoubleArray, val progressM: Double, val toEnd: Boolean,
) {
    /** Đoạn (từ điểm i tới i + 1) đang đi. */
    val at: Int = metersAt.binarySearch(progressM).let { if (it < 0) -it - 2 else it }.coerceIn(0, way.size - 1)

    /** Hướng của đoạn đang đi. */
    val bearing: Double get() = Geo.offset(lat[at], lon[at], lat[at + 1], lon[at + 1]).let { (x, y) -> Geo.bearing(x, y) }

    /** Các đường xe đang hoặc sắp đi: ngay sau lưng một chút, vì GPS chậm hơn xe. */
    val waysNow: Set<Int> = HashSet<Int>().also { s ->
        for (i in way.indices) if (metersAt[i + 1] >= progressM - 30 && metersAt[i] <= progressM + 30) s.add(way[i])
    }
}

/**
 * Con đường phía trước xe: đi dọc đường đang chạy, tới ngã thì theo nhánh thẳng nhất (ưu tiên cùng tên).
 * Dùng để biết camera có nằm trên đường mình sắp đi không, kể cả khi đường cong, và không nhầm với đường bên cạnh.
 */
class RoadAhead(private val data: RoadData, private val vehicle: Vehicle) {
    // Mét, tính từ chỗ xe; at: quãng đường từ xe tới điểm đó.
    private val x = DoubleArray(MAX_POINTS)
    private val y = DoubleArray(MAX_POINTS)
    private val at = DoubleArray(MAX_POINTS)
    private var size = 0
    private var lat0 = 0.0
    private var lon0 = 0.0
    private var kx = 0.0

    fun clear() { size = 0 }

    /** Chưa biết xe đi đâu: đoán theo đường đang chạy. */
    fun follow(m: Match, lat: Double, lon: Double, maxM: Double) {
        begin(lat, lon)
        val s = m.segment
        add(px(s) + (px(s + 1) - px(s)) * m.t, py(s) + (py(s + 1) - py(s)) * m.t)
        guess(m.way, if (m.forward) s + 1 else s, if (m.forward) 1 else -1, maxM)
    }

    /** Biết tuyến: theo đúng tuyến, qua cả các chỗ rẽ. */
    fun follow(r: Planned, lat: Double, lon: Double, maxM: Double) {
        begin(lat, lon)
        val i = r.at
        val t = ((r.progressM - r.metersAt[i]) / (r.metersAt[i + 1] - r.metersAt[i]).coerceAtLeast(0.01)).coerceIn(0.0, 1.0)
        fun x(k: Int) = (r.lon[k] - lon0) * kx
        fun y(k: Int) = (r.lat[k] - lat0) * 111_320
        add(x(i) + (x(i + 1) - x(i)) * t, y(i) + (y(i + 1) - y(i)) * t)
        for (k in i + 1 until r.lat.size) {
            add(x(k), y(k))
            if (size == MAX_POINTS || at[size - 1] >= maxM) return
        }
        if (r.toEnd) return
        val last = r.lat.size - 1
        val way = r.way[last - 1]
        val going = Geo.bearing(x(last) - x(last - 1), y(last) - y(last - 1))
        var next = -1
        var step = 0
        data.forEachSegmentNear(r.lat[last], r.lon[last], 2.0) { s, _, _, b ->
            if (data.pointWay[s] != way) return@forEachSegmentNear
            step = if (Geo.angle(going, b) <= 90) 1 else -1
            next = if (step > 0) s + 1 else s
        }
        if (next >= 0) guess(way, next, step, maxM)
    }

    private fun begin(lat: Double, lon: Double) {
        size = 0
        lat0 = lat
        lon0 = lon
        kx = 111_320 * cos(lat * PI / 180)
    }

    private fun guess(startWay: Int, startPoint: Int, startStep: Int, maxM: Double) {
        var way = startWay
        var step = startStep
        var p = startPoint
        while (true) {
            add(px(p), py(p))
            if (size == MAX_POINTS || at[size - 1] >= maxM) return
            val end = if (step > 0) data.lastPoint(way) else data.firstPoint(way)
            if (p != end) p += step
            else {
                val next = next(p, way, Geo.bearing(px(p) - px(p - step), py(p) - py(p - step)))
                if (next == 0) return
                step = if (next > 0) 1 else -1
                p = if (next > 0) next else -next
                way = data.pointWay[p]
            }
        }
    }

    /** Điểm của lần [distanceTo] vừa rồi cách mép đường phía trước bao nhiêu mét; chỉ có nghĩa khi lần đó tìm thấy. */
    var sideM = 0.0; private set

    /** Quãng đường (mét) tới chỗ đường phía trước đi sát điểm này nhất; -1 nếu không đi qua trong [withinM] mét, hoặc đã qua. */
    fun distanceTo(lat: Double, lon: Double, withinM: Double): Double {
        val cx = (lon - lon0) * kx
        val cy = (lat - lat0) * 111_320
        var best = withinM
        var found = -1.0
        for (i in 0 until size - 1) {
            val dx = x[i + 1] - x[i]
            val dy = y[i + 1] - y[i]
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (((cx - x[i]) * dx + (cy - y[i]) * dy) / len2).coerceIn(0.0, 1.0)
            val d = Geo.hypot(cx - x[i] - t * dx, cy - y[i] - t * dy)
            if (d < best) {
                best = d
                found = at[i] + t * (at[i + 1] - at[i])
            }
        }
        sideM = best
        return if (found < PASSED_M) -1.0 else found
    }

    /** Hướng rẽ trong khoảng [fromM] tới [toM] mét phía trước: L trái, R phải, U quay đầu, rỗng nếu đi thẳng. */
    fun turn(fromM: Double, toM: Double): String {
        val before = headingAt(fromM)
        var left = 0.0
        var right = 0.0
        for (i in 0 until size - 1) {
            if (at[i + 1] <= fromM || at[i] > toM) continue
            val d = (Geo.bearing(x[i + 1] - x[i], y[i + 1] - y[i]) - before + 540) % 360 - 180
            if (d < 0) left = maxOf(left, -d) else right = maxOf(right, d)
        }
        return if (maxOf(left, right) >= U_TURN) "U" else (if (left >= TURN) "L" else "") + if (right >= TURN) "R" else ""
    }

    /** Hướng đi ở chỗ cách xe [m] mét dọc theo đường phía trước. */
    fun headingAt(m: Double): Double {
        var i = 0
        while (i < size - 2 && at[i + 1] < m) i++
        return Geo.bearing(x[i + 1] - x[i], y[i + 1] - y[i])
    }

    /**
     * Điểm kế tiếp khi đường [way] hết ở điểm [end]: số dương là đi theo chiều vẽ, số âm là ngược chiều, 0 là hết đường.
     * (Điểm số 0 không bao giờ là điểm kế tiếp theo chiều ngược nên không lẫn, trừ đúng đường đầu tiên trong tệp.)
     */
    private fun next(end: Int, way: Int, heading: Double): Int {
        val la = data.latE6[end]
        val lo = data.lonE6[end]
        var best = 0
        var bestCost = MAX_TURN
        fun consider(p: Int, forward: Boolean) {
            val w = data.pointWay[p]
            val turn = Geo.angle(heading, Geo.bearing((data.lonE6[p] - lo) * kx, (data.latE6[p] - la) * 111_320.0))
            if (turn >= MAX_TURN) return
            var cost = turn
            if (data.name(w) != data.name(way)) cost += OTHER_NAME
            if (data.isLink(w) && !data.isLink(way)) cost += OTHER_NAME
            if (data.isMinor(w) && !data.isMinor(way)) cost += OTHER_NAME
            if (best == 0 || cost < bestCost) {
                bestCost = cost
                best = if (forward) p else -p
            }
        }
        data.forEachSegmentNear(la / 1e6, lo / 1e6, 1.0) { i, _, _, _ ->
            val w = data.pointWay[i]
            if (w == way || !data.allows(w, vehicle)) return@forEachSegmentNear
            if (data.latE6[i] == la && data.lonE6[i] == lo) consider(i + 1, true)
            if (data.latE6[i + 1] == la && data.lonE6[i + 1] == lo && !data.isOneway(w)) consider(i, false)
        }
        return best
    }

    private fun px(p: Int) = (data.lonE6[p] / 1e6 - lon0) * kx
    private fun py(p: Int) = (data.latE6[p] / 1e6 - lat0) * 111_320

    private fun add(px: Double, py: Double) {
        if (size == MAX_POINTS) return
        x[size] = px
        y[size] = py
        at[size] = if (size == 0) 0.0 else at[size - 1] + Geo.hypot(px - x[size - 1], py - y[size - 1])
        size++
    }

    private companion object {
        const val MAX_POINTS = 400
        const val MAX_TURN = 70.0
        const val OTHER_NAME = 15.0
        const val PASSED_M = 1.0
        const val TURN = 35.0
        const val U_TURN = 150.0
    }
}
