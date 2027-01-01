package io.github.pichu124.gnavigator.link

import io.github.pichu124.gnavigator.Protocol
import io.github.pichu124.gnavigator.safety.Geo
import io.github.pichu124.gnavigator.safety.Planned
import io.github.pichu124.gnavigator.safety.RoadData
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Cắt mảnh bản đồ quanh xe để gửi sang đồng hồ (thông điệp `b`, protocol/messages.md). Đồng hồ tự vẽ mảnh này
 * theo vị trí điện thoại gửi, vì bản đồ có sẵn của Garmin không chạy theo xe kịp.
 *
 * Mỗi lớp có số điểm tối đa. Chỗ dày đường thì bỏ bớt đường nhỏ ở xa trước, đường lớn được giữ xa hơn.
 * Tâm mảnh đặt lệch về phía trước xe, và chạy nhanh thì mảnh rộng hơn, để mảnh mới tới kịp trước khi hết mảnh cũ.
 * Không phụ thuộc Android để kiểm thử được bằng JUnit.
 *
 * [waiting] cho biết mảnh trước của một lớp đã sang hết chưa: đường truyền chậm mà cứ cắt mảnh mới thì
 * không mảnh nào tới đủ. [linkMs] là thời gian gửi một thông điệp gần đây: chậm thì mảnh gọn lại (bớt đường nhỏ ở
 * xa), để mảnh tới nhanh và vị trí xe còn nhiều lượt gửi. Xe chạy càng xa trong lúc gửi một tin thì tâm mảnh càng lệch
 * tới trước và mảnh sau cắt càng sớm.
 */
class NearbyMap(
    private val data: RoadData,
    private val waiting: (layer: Int) -> Boolean = { false },
    private val linkMs: () -> Long = { 0 },
    /** Đồng hồ có mức nhìn rộng 5 km (app đồng hồ từ 0.5.0) không. */
    private val far: () -> Boolean = { false },
    /** Lớp mà mức nhìn đang mở trên đồng hồ dùng; null: không biết, hoặc không ai đang xem bản đồ. */
    private val focus: () -> Int? = { null },
    /** Đồng hồ vẽ được từng khối ngay khi tới (bản báo mức nhìn), không đợi đủ mảnh. */
    private val partial: () -> Boolean = { false },
    /** Khối đầu của mảnh trước còn chưa sang không; khối đầu đủ che màn khi [partial]. */
    private val firstWaiting: (layer: Int) -> Boolean = waiting,
    private var id: Int = (System.nanoTime() / 1_000_000 % 1_000_000).toInt(),
) {
    /**
     * Đi [moveM] mét thì cắt lại; tâm mảnh ở [leadM] mét phía trước xe. [lowest]: cấp đường thấp nhất còn gửi,
     * xem [RoadData.roadClass]. [unitM]: toạ độ điểm tính bằng mấy mét, để mảnh rộng vẫn vừa số bit.
     * [screenM]: nửa màn hình đồng hồ rộng mấy mét ở mức nhìn xa nhất của lớp. [turns]: từ lúc cắt tới lúc mảnh sang hết
     * thường mất bằng chừng mấy tin, tính dư để mảnh sau kịp tới trước khi hết mảnh này.
     */
    class Layer(val id: Int, val radiusM: Double, val moveM: Double, val leadM: Double, val toleranceM: Double,
                val maxPoints: Int, val lowest: Int, val screenM: Double, val turns: Int, val unitM: Int = 1) {
        /** Xe ở 0,68 chiều cao màn (LiveMap.mc): thấy chừng này mét phía trước, và chừng kia phía sau. */
        val aheadM get() = 1.36 * screenM
        val behindM get() = 0.64 * screenM
    }

    /** Một mảnh cần cắt: lớp nào, tâm ở đâu, [way] vài chỗ trên quãng xe sắp đi (mét so với tâm), và nhiều nhất mấy khối (0: theo đường truyền). */
    class Cut(val layer: Layer, val lat: Double, val lon: Double, val way: List<Pair<Double, Double>> = listOf(0.0 to 0.0), val chunks: Int = 0)

    private class Last(val cut: Cut, val carLat: Double, val carLon: Double)

    private val last = HashMap<Int, Last>()
    private var fast = false
    private var small = false
    private var rush = false

    /** App đồng hồ vừa mở, chưa có hình gì: gửi trước một mảnh gần nhỏ, sang hết rồi [due] tự cắt mảnh đủ. */
    fun startOver() { small = true }

    /** Những mảnh cần cắt vì xe đã đi đủ xa; gọi mỗi khi có vị trí mới. [heading] null: chưa rõ hướng; [route] null: không biết xe rẽ đâu. */
    fun due(lat: Double, lon: Double, heading: Double?, kmh: Int, route: Planned? = null): List<Cut> {
        // Trong lúc gửi một tin xe chạy được bao nhiêu mét: số này quyết định mảnh có tới kịp không.
        val perMessage = kmh / 3.6 * linkMs() / 1000
        rush = perMessage >= (if (rush) RUSH_END_M else RUSH_M)
        fast = rush || kmh >= (if (fast) SLOW_KMH else FAST_KMH)
        val first = small
        small = false
        val coming = Coming(lat, lon, heading, route)
        /** Xe đi thêm [m] mét nữa thì màn hình có còn nằm trong mảnh không. */
        fun covers(c: Cut, m: Double): Boolean {
            val (x0, y0) = Geo.offset(c.lat, c.lon, lat, lon)
            return (0..2).all { k -> coming.view(m * k / 2, c.layer).let { (x, y, half) -> max(abs(x0 + x), abs(y0 + y)) + half <= c.layer.radiusM } }
        }
        val near = if (first) (if (fast) FAST_FIRST else NEAR_FIRST) else if (fast) NEAR_FAST else NEAR_SLOW
        return listOfNotNull(near, WIDE, if (far()) FAR else null).mapNotNull { layer ->
            val old = last[layer.id]
            val watched = layer.id == focus()
            val chunks = if (!rush) 0 else if (watched && !first) WATCHED_CHUNKS else 1
            val run = perMessage * layer.turns // xe còn chạy chừng này trước khi mảnh cắt bây giờ tới nơi
            val now = when {
                old == null || (first && layer === near) -> true
                // Cắt mảnh mới là huỷ mảnh đang gửi dở: chỉ làm khi mảnh đó có tới cũng không còn che hết màn, hoặc nó
                // đã có khối đầu (vẽ được rồi) mà tới hạn cắt mảnh sau.
                (if (partial()) firstWaiting else waiting)(layer.id) ->
                    !covers(old.cut, 0.0) || (rush && watched && old.cut.chunks == 1)
                !covers(old.cut, run) -> true
                waiting(layer.id) -> false
                // Mỗi lượt gửi đều quý: mảnh còn dùng được thì để nguyên, trừ mảnh thưa ở đúng lớp đang xem.
                rush -> watched && old.cut.chunks == 1
                else -> old.cut.layer !== layer || Geo.offset(old.carLat, old.carLon, lat, lon).let { (x, y) -> Geo.hypot(x, y) } >= layer.moveM
            }
            if (!now) return@mapNotNull null
            // Đẩy tâm tới trước thêm quãng đó, miễn là phía sau xe vẫn còn trong mảnh.
            val lead = if (heading == null) 0.0 else min(layer.leadM + run, max(layer.leadM, layer.radiusM - layer.behindM))
            val (x, y, way) = coming.centre(layer, lead)
            Cut(layer, lat + y / M_PER_DEG, lon + x / (M_PER_DEG * cos(lat * PI / 180)), way, chunks).also { last[layer.id] = Last(it, lat, lon) }
        }
    }

    /** Quãng đường xe sắp đi, mét so với xe: theo tuyến nếu biết, hết tuyến hoặc không biết thì thẳng theo hướng đi. */
    private class Coming(lat: Double, lon: Double, private val heading: Double?, route: Planned?) {
        private val xs = ArrayList<Double>()
        private val ys = ArrayList<Double>()
        private val at = ArrayList<Double>()
        private val stops = route != null && route.toEnd

        init {
            add(0.0, 0.0)
            if (route != null) for (i in route.at + 1 until route.lat.size) {
                if (route.metersAt[i] - route.progressM < SETTLE_M) continue // sát xe thì hướng nối tới đó không đáng tin
                Geo.offset(lat, lon, route.lat[i], route.lon[i]).let { (x, y) -> add(x, y) }
                if (at.last() > MAX_M) break
            }
        }

        private fun add(x: Double, y: Double) {
            at.add(if (at.isEmpty()) 0.0 else at.last() + Geo.hypot(x - xs.last(), y - ys.last()))
            xs.add(x)
            ys.add(y)
        }

        private val onRoute = xs.size > 1

        fun point(m: Double): Pair<Double, Double> {
            if (heading == null && !onRoute) return 0.0 to 0.0
            if (m > at.last() || !onRoute) {
                val h = (if (onRoute) Geo.bearing(xs.last() - xs[xs.size - 2], ys.last() - ys[ys.size - 2]) else heading!!) * PI / 180
                val over = if (onRoute && stops) 0.0 else m - at.last()
                return xs.last() + over * sin(h) to ys.last() + over * cos(h)
            }
            val i = at.binarySearch(m).let { if (it < 0) -it - 2 else it }.coerceIn(0, at.size - 2)
            val t = (m - at[i]) / (at[i + 1] - at[i]).coerceAtLeast(0.01)
            return xs[i] + (xs[i + 1] - xs[i]) * t to ys[i] + (ys[i + 1] - ys[i]) * t
        }

        /** Hướng màn hình khi xe ở mét thứ [m]: hướng đi trong vài chục mét tới, không theo từng khúc gấp nhỏ. */
        private fun bearing(m: Double): Double? {
            if (!onRoute || (m == 0.0 && heading != null)) return heading
            val (x, y) = point(m + 30)
            val (a, b) = point(m - if (stops && m >= at.last() - 30) 30 else 0)
            return Geo.bearing(x - a, y - b)
        }

        /**
         * Màn hình lúc xe ở mét thứ [m]: tâm và nửa cạnh, như covers() của LiveMap.mc. Không có tuyến thì mảnh nằm dọc
         * hướng đi, hai bên luôn đủ rộng: chỉ xét chỗ xa nhất phía trước.
         */
        fun view(m: Double, layer: Layer): Triple<Double, Double, Double> {
            val (x, y) = point(m)
            val h = (bearing(m) ?: return Triple(x, y, 0.0)) * PI / 180
            val half = if (onRoute) layer.screenM else 0.0
            val ahead = layer.aheadM - half
            return Triple(x + ahead * sin(h), y + ahead * cos(h), half)
        }

        /** Tâm mảnh, và vài chỗ trên quãng xe sắp đi so với tâm đó. [lead]: tâm cách xe chừng này nếu đường thẳng. */
        fun centre(layer: Layer, lead: Double): Triple<Double, Double, List<Pair<Double, Double>>> {
            if (!onRoute) {
                val (x, y) = point(lead)
                return Triple(x, y, (0..4).map { k -> point(lead * k / 2).let { (a, b) -> a - x to b - y } })
            }
            // Theo tuyến: gom thêm màn hình ở từng chỗ trên tuyến cho tới khi khung đầy.
            val size = 2 * (lead + layer.behindM)
            var x0 = 0.0
            var x1 = 0.0
            var y0 = 0.0
            var y1 = 0.0
            val way = ArrayList<Pair<Double, Double>>()
            val step = layer.radiusM / 8
            var m = 0.0
            while (m <= 4 * layer.radiusM) { // tuyến vòng vèo một chỗ thì khung không bao giờ đầy
                val p = point(m)
                val (a, b, half) = view(m, layer)
                val a0 = min(x0, a - half)
                val a1 = max(x1, a + half)
                val b0 = min(y0, b - half)
                val b1 = max(y1, b + half)
                if (m > 0 && max(a1 - a0, b1 - b0) > size) break
                x0 = a0
                x1 = a1
                y0 = b0
                y1 = b1
                way.add(p)
                m += step
            }
            val x = (x0 + x1) / 2
            val y = (y0 + y1) / 2
            return Triple(x, y, way.map { (a, b) -> a - x to b - y })
        }

        private companion object {
            const val SETTLE_M = 15.0
            const val MAX_M = 25_000.0
        }
    }

    /** Một mảnh thành nhiều khối nhỏ; đồng hồ đổi mảnh khi đã nhận đủ khối. */
    @Synchronized
    fun messages(cut: Cut): List<Map<String, Any>> {
        val layer = cut.layer
        val y = (cut.lat * 1e5).roundToInt()
        val x = (cut.lon * 1e5).roundToInt()
        val lines = choose(cut, y / 1e5, x / 1e5)
        val whole = partial()
        val chunks = (if (whole) groups(lines, points(cut) / CHUNK).map { encode(it, layer.unitM) } else encode(lines, layer.unitM).chunked(CHUNK)).ifEmpty { listOf(emptyList()) }
        id++
        return chunks.mapIndexed { i, q ->
            mapOf("v" to Protocol.VERSION, "k" to "b", "l" to layer.id, "id" to id, "i" to i, "of" to chunks.size,
                "y" to y, "x" to x, "q" to q) + (if (layer.unitM == 1) emptyMap() else mapOf("u" to layer.unitM)) +
                (if (whole) mapOf("r" to layer.radiusM.toInt()) else emptyMap())
        }
    }

    /** Một nét liền: các điểm (đông, bắc) mét so với tâm mảnh. */
    private class Line(val kind: Int, var xs: DoubleArray, var ys: DoubleArray) {
        val size get() = xs.size
    }

    private fun points(cut: Cut) =
        minOf(if (cut.chunks > 0) cut.chunks * CHUNK else if (linkMs() > SLOW_LINK_MS) SLOW_LINK_POINTS else cut.layer.maxPoints, cut.layer.maxPoints)

    /** Những nét vừa số điểm cho phép, đáng giữ nhất đứng trước. */
    private fun choose(cut: Cut, lat: Double, lon: Double): List<Line> {
        val layer = cut.layer
        val lines = join(clipped(layer, lat, lon)).map { simplify(it, layer.toleranceM) }
        val chosen = ArrayList<Line>()
        var left = points(cut)
        for (line in lines.sortedBy { distance(it, cut) * WEIGHT[it.kind] }) {
            if (line.size > left) continue
            left -= line.size
            chosen.add(line)
        }
        return chosen
    }

    /** Chia nét vào từng khối, khối đầu giữ những nét đáng nhất: khối nào tới cũng vẽ được ngay, không cần khối khác. */
    private fun groups(lines: List<Line>, most: Int): List<List<Line>> {
        val out = ArrayList<MutableList<Line>>()
        val room = ArrayList<Int>()
        for (line in lines.flatMap(::short)) {
            var g = room.indexOfFirst { it >= line.size }
            if (g < 0) {
                if (out.size == most) continue // chỗ thừa lặt vặt ở các khối không đáng thêm một lượt gửi
                g = out.size
                out.add(ArrayList())
                room.add(CHUNK)
            }
            out[g].add(line)
            room[g] -= line.size
        }
        return out
    }

    /** Nét dài hơn một khối thì cắt ra, khúc sau bắt đầu ở điểm cuối của khúc trước. */
    private fun short(l: Line): List<Line> = if (l.size <= CHUNK) listOf(l) else (0 until l.size - 1 step CHUNK - 1).map { a ->
        val b = min(a + CHUNK, l.size)
        Line(l.kind, l.xs.copyOfRange(a, b), l.ys.copyOfRange(a, b))
    }

    private fun encode(lines: List<Line>, unit: Int): List<Int> {
        val out = ArrayList<Int>()
        // Đường nhỏ vẽ trước, đường lớn đè lên.
        for (line in lines.sortedByDescending { it.kind }) for (i in 0 until line.size) {
            out.add(((line.xs[i] / unit).roundToInt() + OFFSET) or (((line.ys[i] / unit).roundToInt() + OFFSET) shl 13) or
                (line.kind shl 26) or (if (i == 0) 1 shl 29 else 0))
        }
        return out
    }

    /** Các đường trong khung vuông quanh tâm, cắt đúng ở mép khung. */
    private fun clipped(layer: Layer, lat: Double, lon: Double): List<Line> {
        val r = layer.radiusM
        val kx = M_PER_E6 * cos(lat * PI / 180)
        val lat0 = lat * 1e6
        val lon0 = lon * 1e6
        val ways = HashSet<Int>()
        data.forEachSegmentIn((lat0 - r / M_PER_E6).toInt(), (lon0 - r / kx).toInt(), (lat0 + r / M_PER_E6).toInt(), (lon0 + r / kx).toInt()) { i ->
            val w = data.pointWay[i]
            if (data.roadClass(w) <= layer.lowest) ways.add(w)
        }
        val out = ArrayList<Line>()
        for (w in ways) {
            val kind = kind(w)
            val xs = ArrayList<Double>()
            val ys = ArrayList<Double>()
            fun flush() {
                if (xs.size >= 2) out.add(Line(kind, xs.toDoubleArray(), ys.toDoubleArray()))
                xs.clear()
                ys.clear()
            }
            for (i in data.firstPoint(w) until data.lastPoint(w)) {
                val ax = (data.lonE6[i] - lon0) * kx
                val ay = (data.latE6[i] - lat0) * M_PER_E6
                val dx = (data.lonE6[i + 1] - data.lonE6[i]) * kx
                val dy = (data.latE6[i + 1] - data.latE6[i]) * M_PER_E6
                var t0 = 0.0
                var t1 = 1.0
                fun edge(p: Double, d: Double) {
                    if (d == 0.0) { if (abs(p) > r) t1 = -1.0 } else {
                        t0 = max(t0, min((-r - p) / d, (r - p) / d))
                        t1 = min(t1, max((-r - p) / d, (r - p) / d))
                    }
                }
                edge(ax, dx)
                edge(ay, dy)
                if (t0 >= t1) {
                    flush()
                    continue
                }
                if (t0 > 0.0) flush()
                if (xs.isEmpty()) {
                    xs.add(ax + t0 * dx)
                    ys.add(ay + t0 * dy)
                }
                xs.add(ax + t1 * dx)
                ys.add(ay + t1 * dy)
                if (t1 < 1.0) flush()
            }
            flush()
        }
        return out
    }

    /** Dữ liệu cắt đường ở mỗi ngã rẽ; nối lại các khúc cùng cấp đi gần thẳng để đỡ tốn điểm. */
    private fun join(lines: List<Line>): List<Line> {
        fun key(kind: Int, x: Double, y: Double) = Triple(kind, (x * 10).roundToInt(), (y * 10).roundToInt())
        val ends = HashMap<Triple<Int, Int, Int>, MutableList<Line>>()
        for (l in lines) {
            ends.getOrPut(key(l.kind, l.xs.first(), l.ys.first())) { ArrayList(4) }.add(l)
            ends.getOrPut(key(l.kind, l.xs.last(), l.ys.last())) { ArrayList(4) }.add(l)
        }
        val used = HashSet<Line>()
        val out = ArrayList<Line>()
        for (first in lines) {
            if (!used.add(first)) continue
            val line = first
            repeat(2) { // nối tiếp ở đầu cuối, rồi lật lại nối ở đầu kia
                while (true) {
                    val n = line.size
                    val x = line.xs[n - 1]
                    val y = line.ys[n - 1]
                    val heading = Geo.bearing(x - line.xs[n - 2], y - line.ys[n - 2])
                    var best: Line? = null
                    var bestTurn = JOIN_TURN
                    for (l in ends[key(line.kind, x, y)].orEmpty()) {
                        if (l in used) continue
                        val fwd = starts(l, x, y)
                        val a = if (fwd) 0 else l.size - 1
                        val b = if (fwd) 1 else l.size - 2
                        val turn = Geo.angle(heading, Geo.bearing(l.xs[b] - l.xs[a], l.ys[b] - l.ys[a]))
                        if (turn < bestTurn) {
                            best = l
                            bestTurn = turn
                        }
                    }
                    val next = best ?: break
                    used.add(next)
                    val fwd = starts(next, x, y)
                    line.xs += (if (fwd) next.xs else next.xs.reversedArray()).drop(1)
                    line.ys += (if (fwd) next.ys else next.ys.reversedArray()).drop(1)
                }
                line.xs = line.xs.reversedArray()
                line.ys = line.ys.reversedArray()
            }
            out.add(line)
        }
        return out
    }

    private fun starts(l: Line, x: Double, y: Double) = abs(l.xs.first() - x) < 0.2 && abs(l.ys.first() - y) < 0.2

    /** Douglas–Peucker: bỏ các điểm lệch dưới [tolerance] mét. */
    private fun simplify(line: Line, tolerance: Double): Line {
        val keep = BooleanArray(line.size)
        keep[0] = true
        keep[line.size - 1] = true
        val stack = ArrayDeque(listOf(0 to line.size - 1))
        while (stack.isNotEmpty()) {
            val (a, b) = stack.removeLast()
            var worst = -1
            var far = tolerance
            for (i in a + 1 until b) {
                val d = toSegment(line.xs[i], line.ys[i], line.xs[a], line.ys[a], line.xs[b], line.ys[b])
                if (d > far) {
                    far = d
                    worst = i
                }
            }
            if (worst < 0) continue
            keep[worst] = true
            stack.addLast(a to worst)
            stack.addLast(worst to b)
        }
        val at = keep.indices.filter { keep[it] }
        return Line(line.kind, DoubleArray(at.size) { line.xs[at[it]] }, DoubleArray(at.size) { line.ys[at[it]] })
    }

    /** Mét từ quãng xe sắp đi tới chỗ gần nhất của nét. */
    private fun distance(l: Line, cut: Cut) = cut.way.minOf { (x, y) ->
        (0 until l.size - 1).minOf { toSegment(x, y, l.xs[it], l.ys[it], l.xs[it + 1], l.ys[it + 1]) }
    }

    private fun toSegment(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Double {
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 == 0.0) 0.0 else (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0.0, 1.0)
        return Geo.hypot(px - ax - t * dx, py - ay - t * dy)
    }

    /** Nhóm để đồng hồ chọn màu và độ dày: 0 cao tốc, quốc lộ … 4 đường khu dân cư, 5 ngõ và đường nội bộ. */
    private fun kind(way: Int) = when {
        data.isAlley(way) -> 5
        else -> when (data.roadClass(way)) {
            in 0..3 -> 0
            in 4..5 -> 1
            in 6..7 -> 2
            in 8..9 -> 3
            in 10..12 -> 4
            else -> 5
        }
    }

    companion object {
        /** Mức nhìn của đồng hồ (LiveMap.mc: 250 m, 450 m, 1,5 km, 5 km) dùng lớp nào. */
        fun layerFor(zoom: Int) = when (zoom) { 0, 1 -> 0; 2 -> 1; else -> 2 }

        // Đồng hồ nhìn được xa nhất 0,5 km phía trước ở lớp gần, 1,5 km ở lớp rộng, 6,8 km ở lớp xa.
        val NEAR_SLOW = Layer(0, radiusM = 900.0, moveM = 300.0, leadM = 250.0, toleranceM = 3.0, maxPoints = 600, lowest = 13, screenM = 450.0, turns = 10)
        val NEAR_FAST = Layer(0, radiusM = 1_700.0, moveM = 700.0, leadM = 800.0, toleranceM = 6.0, maxPoints = 480, lowest = 11, screenM = 450.0, turns = 10)
        val WIDE = Layer(1, radiusM = 2_900.0, moveM = 1_200.0, leadM = 700.0, toleranceM = 12.0, maxPoints = 480, lowest = 9, screenM = 1_500.0, turns = 13)
        val FAR = Layer(2, radiusM = 8_000.0, moveM = 2_500.0, leadM = 1_800.0, toleranceM = 30.0, maxPoints = 360, lowest = 6, screenM = 5_000.0, turns = 26, unitM = 2)
        /** Mảnh gần gọn trong một khối, xem [startOver]. */
        val FAST_FIRST = Layer(0, radiusM = 1_700.0, moveM = 700.0, leadM = 800.0, toleranceM = 12.0, maxPoints = CHUNK, lowest = 11, screenM = 450.0, turns = 2)
        val NEAR_FIRST = Layer(0, radiusM = 900.0, moveM = 300.0, leadM = 350.0, toleranceM = 6.0, maxPoints = CHUNK, lowest = 13, screenM = 450.0, turns = 2)
        private const val FAST_KMH = 60
        private const val SLOW_KMH = 45
        private val WEIGHT = doubleArrayOf(0.2, 0.3, 0.5, 0.7, 1.0, 3.0)
        private const val CHUNK = 120
        private const val SLOW_LINK_MS = 1_000L
        private const val SLOW_LINK_POINTS = 2 * CHUNK
        private const val RUSH_M = 40.0 // 80 km/h ở 1,8 giây một tin, 50 km/h ở 2,9 giây
        private const val RUSH_END_M = 30.0
        private const val WATCHED_CHUNKS = 3
        private const val JOIN_TURN = 50.0
        private const val OFFSET = 4096
        private const val M_PER_DEG = 111_320.0
        private const val M_PER_E6 = M_PER_DEG / 1e6
    }
}
