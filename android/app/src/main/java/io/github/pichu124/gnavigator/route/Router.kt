package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.safety.Geo
import io.github.pichu124.gnavigator.safety.RoadData
import io.github.pichu124.gnavigator.safety.Vehicle
import java.util.BitSet
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

/**
 * Tìm tuyến nhanh nhất (ước tính, không biết kẹt xe) bằng A* ngay trên điện thoại.
 *
 * Trạng thái là "vừa tới điểm p theo chiều d" chứ không chỉ "ở điểm p", để tính được phí rẽ và cấm rẽ.
 * Tôn trọng: một chiều, đường cấm loại xe, cấm rẽ có trong OSM. Tránh đi xuyên đường nội bộ.
 */
class Router(private val graph: RoadGraph, private val vehicle: Vehicle) {
    private val data = graph.data
    private val lat = data.latE6
    private val lon = data.lonE6
    private val speeds = if (vehicle == Vehicle.CAR) CAR_KMH else MOTORCYCLE_KMH
    private val alleyKmh = if (vehicle == Vehicle.CAR) 5.0 else 10.0
    private val topSpeed = maxOf(speeds.max(), if (vehicle == Vehicle.CAR) MOTORWAY_MAX_KMH else 0.0, speeds.slice(2..LAST_MAIN_CLASS).max() * OPEN_ROAD) / 3.6

    private class Snap(val segment: Int, val t: Double, val distM: Double, val bearing: Double)
    private class Goal(var cost: Float, var from: Int, var snap: Snap?) // from: trạng thái trước đoạn cuối, -1 nếu cùng đoạn đầu

    fun route(fromLat: Double, fromLon: Double, heading: Double?, toLat: Double, toLon: Double, name: String): Route? {
        val starts = snaps(fromLat, fromLon)
        val goals = snaps(toLat, toLon)
        if (starts.isEmpty() || goals.isEmpty()) return null
        // Đi xa: ở quãng giữa chỉ xét đường chính, nhanh hơn nhiều mà gần như không đổi tuyến.
        val far = Geo.offset(fromLat, fromLon, toLat, toLon).let { (x, y) -> Geo.hypot(x, y) } > LONG_TRIP_M
        val ends = if (far) Ends(fromLat, fromLon, toLat, toLon) else null
        return search(starts, goals, ends, heading, toLat, toLon, name)
            ?: if (far) search(starts, goals, null, heading, toLat, toLon, name) else null
    }

    /** Hai đầu chuyến đi; đường nhỏ chỉ được xét khi ở gần một trong hai. */
    private inner class Ends(la1: Double, lo1: Double, la2: Double, lo2: Double) {
        private val laE = doubleArrayOf(la1 * 1e6, la2 * 1e6)
        private val loE = doubleArrayOf(lo1 * 1e6, lo2 * 1e6)
        fun near(p: Int) = (0..1).any { i ->
            abs(lat[p] - laE[i]) * M_PER_E6 < SMALL_ROADS_M && abs(lon[p] - loE[i]) * M_PER_E6 * cosLat < SMALL_ROADS_M
        }
    }

    /** Số liệu của từng trạng thái, cấp theo trang khi cần: tuyến ngắn chỉ đụng tới vài trang. */
    private class States(size: Int) {
        private val costs = arrayOfNulls<FloatArray>((size shr PAGE_BITS) + 1)
        private val before = arrayOfNulls<IntArray>(costs.size)
        fun cost(s: Int) = costs[s shr PAGE_BITS]?.get(s and PAGE_MASK) ?: Float.POSITIVE_INFINITY
        fun previous(s: Int) = before[s shr PAGE_BITS]!![s and PAGE_MASK]
        fun set(s: Int, cost: Float, previous: Int) {
            val page = s shr PAGE_BITS
            val c = costs[page] ?: FloatArray(PAGE_MASK + 1).also {
                it.fill(Float.POSITIVE_INFINITY)
                costs[page] = it
                before[page] = IntArray(PAGE_MASK + 1)
            }
            c[s and PAGE_MASK] = cost
            before[page]!![s and PAGE_MASK] = previous
        }

        private companion object {
            const val PAGE_BITS = 11
            const val PAGE_MASK = (1 shl PAGE_BITS) - 1
        }
    }

    private fun search(starts: List<Snap>, goals: List<Snap>, ends: Ends?, heading: Double?, toLat: Double, toLon: Double, name: String): Route? {
        val nearestGoal = goals.minOf { it.distM }
        val goalSegments = BitSet()
        val goalSnaps = HashMap<Int, Snap>()
        for (g in goals) {
            goalSegments.set(g.segment)
            goalSnaps[g.segment] = g
        }

        val states = States(lat.size * 2)
        val done = BitSet()
        val startOf = HashMap<Int, Snap>()
        val best = Goal(Float.POSITIVE_INFINITY, NONE, null)
        var bestStart: Snap? = null
        val heap = Heap()
        val toLatE = toLat * 1e6
        val toLonE = toLon * 1e6
        val kx = M_PER_E6 * cos(toLat * PI / 180)
        fun ahead(p: Int) = (Geo.hypot((lon[p] - toLonE) * kx, (lat[p] - toLatE) * M_PER_E6) / topSpeed * 0.999).toFloat()

        for (s in starts) for (dir in intArrayOf(1, -1)) {
            val way = data.pointWay[s.segment]
            if (dir < 0 && data.isOneway(way)) continue
            val bearing = if (dir > 0) s.bearing else (s.bearing + 180) % 360
            val turnBack = when {
                heading == null || Geo.angle(heading, bearing) <= 100 -> 0.0
                data.isOneway(way) -> WRONG_CARRIAGEWAY_S // đường đôi: xe đang ở chiều bên kia
                else -> TURN_BACK_S
            }
            val base = s.distM * OFFROAD_S_PER_M + turnBack
            val full = length(s.segment) / speed(way, dir)
            val g = goalSnaps[s.segment]
            if (g != null && (g.t - s.t) * dir >= 0) {
                val c = (base + abs(g.t - s.t) * full + (g.distM - nearestGoal) * FAR_SIDE_S_PER_M).toFloat()
                if (c < best.cost) {
                    best.cost = c
                    best.from = NONE
                    best.snap = g
                    bestStart = s
                }
            }
            val p = if (dir > 0) s.segment + 1 else s.segment
            val state = p * 2 + (if (dir > 0) 1 else 0)
            val c = (base + (if (dir > 0) 1 - s.t else s.t) * full).toFloat()
            if (c < states.cost(state)) {
                states.set(state, c, NONE)
                startOf[state] = s
                heap.push(c + ahead(p), state)
            }
        }

        while (heap.size > 0) {
            val f = heap.topKey()
            val state = heap.pop()
            if (f >= best.cost) break
            if (done[state]) continue
            done.set(state)
            val p = state shr 1
            val dir = if (state and 1 == 1) 1 else -1
            val way = data.pointWay[p]
            val base = states.cost(state)

            fun go(q: Int, d: Int, turn: Double) {
                val w = data.pointWay[q]
                val segment = if (d > 0) q else q - 1
                val seconds = length(segment) / speed(w, d)
                if (goalSegments[segment]) {
                    val g = goalSnaps[segment]!!
                    val c = (base + turn + (if (d > 0) g.t else 1 - g.t) * seconds + (g.distM - nearestGoal) * FAR_SIDE_S_PER_M).toFloat()
                    if (c < best.cost) {
                        best.cost = c
                        best.from = state
                        best.snap = g
                    }
                }
                val n = q + d
                val next = n * 2 + (if (d > 0) 1 else 0)
                if (done[next]) return
                val c = (base + turn + seconds).toFloat()
                if (c < states.cost(next)) {
                    states.set(next, c, state)
                    heap.push(c + ahead(n), next)
                }
            }

            if (!graph.isJunction(p)) {
                if (graph.hasNext(p, dir)) go(p, dir, 0.0)
                continue
            }
            val rules = graph.rulesAt(p)?.filter { it.from == way && if (vehicle == Vehicle.CAR) it.car else it.motorcycle }
            val inBearing = bearing(p - dir, p)
            graph.forEachBranch(p) { q, d ->
                val w = data.pointWay[q]
                val back = q == p && d == -dir
                if (!back && (d > 0 || !data.isOneway(w)) && data.allows(w, vehicle) &&
                    (ends == null || w == way || data.roadClass(w) <= LAST_MAIN_CLASS || ends.near(p)) &&
                    (rules.isNullOrEmpty() || rules.none { if (it.only) it.to != w else it.to == w && w != way })
                ) {
                    val turn = signedAngle(inBearing, bearing(q, q + d))
                    if (!(rules != null && abs(turn) > 150 && rules.any { !it.only && it.to == way })) go(q, d, turnCost(turn))
                }
            }
        }

        val end = best.snap ?: return null
        val path = ArrayList<Int>()
        var s = best.from
        while (s != NONE) {
            path.add(s)
            s = states.previous(s)
        }
        path.reverse()
        val start = if (path.isEmpty()) bestStart!! else startOf[path[0]]!!
        return RouteBuilder(graph, vehicle, ::speed).build(
            start.segment, start.t, path, end.segment, end.t, name)
    }

    /** Các đoạn đường gần điểm này: gần nhất và những đoạn chỉ xa hơn một chút, để tránh kẹt ở một ngõ cụt. */
    private fun snaps(la: Double, lo: Double): List<Snap> {
        for (radius in doubleArrayOf(60.0, 200.0, 800.0, 3000.0)) {
            val found = HashMap<Int, Snap>()
            data.forEachSegmentNear(la, lo, radius) { i, d, t, b ->
                if (data.allows(data.pointWay[i], vehicle)) found[i] = Snap(i, t, d, b)
            }
            if (found.isEmpty()) continue
            val nearest = found.values.minOf { it.distM }
            return found.values.filter { it.distM <= nearest + 30 }
        }
        return emptyList()
    }

    private fun length(i: Int) = Geo.hypot((lon[i + 1] - lon[i]) * M_PER_E6 * cosLat, (lat[i + 1] - lat[i]) * M_PER_E6)

    private fun bearing(a: Int, b: Int) = Geo.bearing((lon[b] - lon[a]) * cosLat, (lat[b] - lat[a]).toDouble())

    /** m/s ước tính khi đi trên đường này. */
    private fun speed(way: Int, dir: Int): Double {
        var kmh = if (data.isAlley(way)) alleyKmh else speeds[data.roadClass(way)]
        if (data.roadClass(way) in 2..LAST_MAIN_CLASS && !inCity(data, way)) kmh *= OPEN_ROAD
        val limit = data.limit(way, vehicle, dir > 0).kmh
        if (limit > 0) kmh = if (vehicle == Vehicle.CAR && data.roadClass(way) == 0) minOf(limit * 0.8, MOTORWAY_MAX_KMH) else minOf(kmh, limit * 0.85)
        if (data.isRestricted(way)) kmh /= 4
        return kmh / 3.6
    }

    private fun turnCost(turn: Double) = when {
        abs(turn) < 30 -> 0.0
        abs(turn) > 150 -> 60.0
        turn > 0 -> 4.0
        else -> 10.0 // rẽ trái phải cắt dòng xe ngược chiều
    }

    private val cosLat = cos(21.0 * PI / 180)

    /** Hàng đợi ưu tiên bằng mảng, không tạo đối tượng. */
    private class Heap {
        private var keys = FloatArray(4096)
        private var values = IntArray(4096)
        var size = 0; private set

        fun topKey() = keys[0]

        fun push(key: Float, value: Int) {
            if (size == keys.size) {
                keys = keys.copyOf(size * 2)
                values = values.copyOf(size * 2)
            }
            var i = size++
            while (i > 0) {
                val parent = (i - 1) / 2
                if (keys[parent] <= key) break
                keys[i] = keys[parent]
                values[i] = values[parent]
                i = parent
            }
            keys[i] = key
            values[i] = value
        }

        fun pop(): Int {
            val top = values[0]
            size--
            val key = keys[size]
            val value = values[size]
            var i = 0
            while (true) {
                var c = 2 * i + 1
                if (c >= size) break
                if (c + 1 < size && keys[c + 1] < keys[c]) c++
                if (keys[c] >= key) break
                keys[i] = keys[c]
                values[i] = values[c]
                i = c
            }
            keys[i] = key
            values[i] = value
            return top
        }
    }

    companion object {
        private const val NONE = -1
        private const val M_PER_E6 = 0.11132
        private const val LONG_TRIP_M = 30_000.0
        private const val SMALL_ROADS_M = 12_000.0
        private const val LAST_MAIN_CLASS = 9 // tertiary_link, xem CLASSES trong roadsdb.py
        /** Cao tốc có biển 120: đi trung bình khoảng 96. */
        private const val MOTORWAY_MAX_KMH = 96.0
        private const val TURN_BACK_S = 40.0
        private const val WRONG_CARRIAGEWAY_S = 600.0
        private const val OFFROAD_S_PER_M = 0.7
        /** Tới đúng phía đường có điểm đến, trừ khi phải vòng quá xa. */
        private const val FAR_SIDE_S_PER_M = 8.0

        /** Tốc độ trung bình ước tính (km/h) theo cấp đường, đã kể đèn đỏ; chưa đo ngoài thực tế. */
        private val CAR_KMH = doubleArrayOf(75.0, 45.0, 42.0, 32.0, 33.0, 26.0, 28.0, 22.0, 23.0, 20.0, 18.0, 13.0, 8.0, 8.0)
        private val MOTORCYCLE_KMH = doubleArrayOf(40.0, 35.0, 40.0, 30.0, 34.0, 27.0, 30.0, 24.0, 26.0, 22.0, 22.0, 18.0, 12.0, 12.0)

        /** Đường chính ngoài nội thành Hà Nội chạy nhanh hơn chừng này lần; ước tính, chưa đo. */
        private const val OPEN_ROAD = 1.25

        /** Nội thành Hà Nội, nơi đông xe và nhiều đèn đỏ. */
        internal fun inCity(data: RoadData, way: Int): Boolean {
            val p = data.firstPoint(way)
            return data.latE6[p] in 20_920_000..21_120_000 && data.lonE6[p] in 105_700_000..105_950_000
        }

        /** Góc đổi hướng: dương là sang phải, -180..180. */
        fun signedAngle(from: Double, to: Double): Double = ((to - from + 540) % 360) - 180
    }
}
