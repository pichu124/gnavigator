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
class Router(
    private val graph: RoadGraph,
    private val vehicle: Vehicle,
    /** Hỏi định kỳ trong lúc tìm; true thì bỏ dở, coi như không có tuyến. */
    private val cancelled: () -> Boolean = { false },
) {
    enum class Failure {
        /** Một đầu không có đường nào gần đó. */
        OUTSIDE,
        /** Hai đầu đều có đường nhưng không nối với nhau, như từ đất liền ra đảo. */
        ISLAND,
        NONE_FOUND,
    }

    /** Vì sao lần [route] gần nhất trả null; null khi có tuyến. */
    var failure: Failure? = null; private set

    private val data = graph.data
    private val lat = data.latE6
    private val lon = data.lonE6
    private val speeds = if (vehicle == Vehicle.CAR) CAR_KMH else MOTORCYCLE_KMH
    private val alleyKmh = if (vehicle == Vehicle.CAR) 5.0 else 10.0
    private val topSpeed = maxOf(speeds.max(), if (vehicle == Vehicle.CAR) MOTORWAY_MAX_KMH else 0.0, speeds.slice(2..LAST_MAIN_CLASS).max() * OPEN_ROAD) / 3.6 / HIGHWAY_DELAY

    private class Snap(val segment: Int, val t: Double, val distM: Double, val bearing: Double)
    private class Goal(var cost: Float, var from: Int, var snap: Snap?) // from: trạng thái trước đoạn cuối, -1 nếu cùng đoạn đầu

    fun route(fromLat: Double, fromLon: Double, heading: Double?, toLat: Double, toLon: Double, name: String, wish: Wish = Wish()): Route? {
        var starts = snaps(fromLat, fromLon) { true }
        var goals = snaps(toLat, toLon) { true }
        failure = null
        if (starts.isEmpty() || goals.isEmpty()) {
            failure = Failure.OUTSIDE
            return null
        }
        // Đầu nào nằm trên đường nội bộ trơ trọi thì dời sang đường gần nhất đi được. Hai đầu không nối với nhau thì dời
        // đầu nhỏ hơn trước; xong một đầu mà đầu kia cũng trơ trọi thì dời nốt.
        repeat(2) {
            val out = starts.maxOf { reach(it.segment, 1, goals) }
            val into = goals.maxOf { reach(it.segment, -1, starts) }
            if (minOf(out, into) >= ISLAND_POINTS) return@repeat
            if (out < into) starts = snaps(fromLat, fromLon) { reach(it.segment, 1, goals) == ISLAND_POINTS }.ifEmpty { starts }
            else goals = snaps(toLat, toLon) { reach(it.segment, -1, starts) == ISLAND_POINTS }.ifEmpty { goals }
        }
        // Đi xa: ở quãng giữa chỉ xét đường chính, nhanh hơn nhiều mà gần như không đổi tuyến.
        val far = Geo.offset(fromLat, fromLon, toLat, toLon).let { (x, y) -> Geo.hypot(x, y) } > LONG_TRIP_M
        val ends = if (far) Ends(fromLat, fromLon, toLat, toLon) else null
        search(starts, goals, ends, heading, toLat, toLon, name, wish)?.let { return it }
        if (far && failure == null && !cancelled()) search(starts, goals, null, heading, toLat, toLon, name, wish)?.let { return it }
        if (failure == null) failure = if (!cancelled() && apart(starts, goals)) Failure.ISLAND else Failure.NONE_FOUND
        return null
    }

    private fun apart(starts: List<Snap>, goals: List<Snap>): Boolean {
        val regions = graph.regions(vehicle)
        val from = starts.mapTo(HashSet()) { regions[data.pointWay[it.segment]] }
        return goals.none { regions[data.pointWay[it.segment]] in from }
    }

    /**
     * Tối đa hai tuyến khác đáng cân nhắc ngoài [best]: đi đường khác hẳn mà không lâu hơn nhiều. Tuyến có cao tốc
     * thì thử trước một tuyến không đi cao tốc, chấp nhận lâu hơn.
     */
    fun others(best: Route, fromLat: Double, fromLon: Double, heading: Double?, toLat: Double, toLon: Double, name: String): List<Route> {
        val found = ArrayList<Route>()
        fun attempt(wish: Wish, slower: Double) {
            val r = route(fromLat, fromLon, heading, toLat, toLon, name, wish) ?: return
            if (r.seconds > best.seconds * slower + SLOWER_S) return
            // Tuyến lắt léo thì không đáng; đường cũ thay cho cao tốc thì đương nhiên nhiều ngã rẽ hơn.
            if (!wish.noMotorway && r.steps.size > best.steps.size * 1.5 + 5) return
            if (wish.noMotorway && motorwayM(r) > motorwayM(best) / 4) return
            if ((found + best).all { newShare(r, it) >= NEW_SHARE }) found.add(r)
        }
        if (motorwayM(best) > MOTORWAY_M) attempt(Wish(noMotorway = true), 2.5)
        while (found.size < 2) {
            val before = found.size
            attempt(Wish(avoided = (found + best).flatMap(::middle).toSet()), 1.35)
            if (found.size == before) break
        }
        return found
    }

    private fun motorwayM(r: Route) = metersOn(r) { data.roadClass(it) == 0 }
    private fun newShare(r: Route, old: Route) = metersOn(r) { it !in old.ways } / r.lengthM
    private inline fun metersOn(r: Route, ok: (way: Int) -> Boolean): Double {
        var m = 0.0
        for (i in 0 until r.size - 1) if (ok(r.segmentWay[i])) m += r.metersAt[i + 1] - r.metersAt[i]
        return m
    }

    /** Các đường ở quãng giữa tuyến; hai đầu thì tuyến nào cũng phải đi qua. */
    private fun middle(r: Route): List<Int> {
        val end = minOf(END_M, r.lengthM * 0.15)
        return (0 until r.size - 1).filter { r.metersAt[it] >= end && r.metersAt[it + 1] <= r.lengthM - end }.map { r.segmentWay[it] }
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

    private fun search(starts: List<Snap>, goals: List<Snap>, ends: Ends?, heading: Double?, toLat: Double, toLon: Double, name: String, wish: Wish): Route? {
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
            val full = length(s.segment) / speed(way, dir) * wish.factor(data, way)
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

        var steps = 0
        while (heap.size > 0) {
            steps++
            if (steps and 1023 == 0 && cancelled()) return null
            // Tìm mãi chưa thấy thì mới xem hai đầu có nối với nhau không, để tuyến bình thường khỏi phải đợi việc này.
            if (steps == LONG_SEARCH && apart(starts, goals)) {
                failure = Failure.ISLAND
                return null
            }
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
                val seconds = length(segment) / speed(w, d) * wish.factor(data, w)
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
            start.segment, start.t, path, end.segment, end.t, name, wish)
    }

    /** Các đoạn đường gần điểm này mà [ok]: gần nhất và những đoạn chỉ xa hơn một chút, để tránh kẹt ở một ngõ cụt. */
    private fun snaps(la: Double, lo: Double, ok: (Snap) -> Boolean): List<Snap> {
        for (radius in doubleArrayOf(60.0, 200.0, 800.0, 3000.0)) {
            val found = HashMap<Int, Snap>()
            data.forEachSegmentNear(la, lo, radius) { i, d, t, b ->
                if (data.allows(data.pointWay[i], vehicle)) found[i] = Snap(i, t, d, b)
            }
            val sorted = found.values.sortedBy { it.distM }
            val nearest = sorted.firstOrNull(ok) ?: continue
            return sorted.filter { it.distM >= nearest.distM && it.distM <= nearest.distM + 30 && ok(it) }
        }
        return emptyList()
    }

    /**
     * Từ đoạn này đi được tới bao nhiêu điểm ([dir] 1), hoặc bao nhiêu điểm đi được tới đây (-1). Dưới [ISLAND_POINTS] là
     * đường nội bộ trơ trọi: trong sân bay, khu công nghiệp, đường chỉ có lối ra. Gặp đầu bên kia của chuyến đi thì coi như đủ.
     */
    private fun reach(segment: Int, dir: Int, others: List<Snap>): Int {
        val goal = others.mapTo(HashSet()) { it.segment }
        if (segment in goal) return ISLAND_POINTS
        val seen = HashSet<Int>()
        val queue = ArrayDeque<Int>()
        fun step(q: Int, d: Int) {
            val w = data.pointWay[q]
            if ((d * dir > 0 || !data.isOneway(w)) && data.allows(w, vehicle) && seen.add(q + d)) queue.add(q + d)
        }
        step(segment, 1)
        step(segment + 1, -1)
        while (seen.size < ISLAND_POINTS) {
            val p = queue.removeFirstOrNull() ?: return seen.size
            graph.forEachBranch(p) { q, d ->
                step(q, d)
                if ((if (d > 0) q else q - 1) in goal && (q + d) in seen) return ISLAND_POINTS
            }
        }
        return ISLAND_POINTS
    }

    private fun length(i: Int) = Geo.hypot((lon[i + 1] - lon[i]) * M_PER_E6 * cosLat, (lat[i + 1] - lat[i]) * M_PER_E6)

    private fun bearing(a: Int, b: Int) = Geo.bearing((lon[b] - lon[a]) * cosLat, (lat[b] - lat[a]).toDouble())

    /** m/s ước tính khi đi trên đường này, kể cả lúc chậm vì đông xe và đèn đỏ. Chọn đường và tính giờ đến phải dùng chung số này. */
    private fun speed(way: Int, dir: Int): Double {
        var kmh = if (data.isAlley(way)) alleyKmh else speeds[data.roadClass(way)]
        if (data.roadClass(way) in 2..LAST_MAIN_CLASS && !inCity(data, way)) kmh *= OPEN_ROAD
        val limit = data.limit(way, vehicle, dir > 0).kmh
        if (limit > 0) kmh = if (vehicle == Vehicle.CAR && data.roadClass(way) == 0) minOf(limit * 0.8, MOTORWAY_MAX_KMH) else minOf(kmh, limit * 0.85)
        if (data.isRestricted(way)) kmh /= 4
        return kmh / 3.6 / (if (data.roadClass(way) < 4 || !inCity(data, way)) HIGHWAY_DELAY else CITY_DELAY)
    }

    private fun turnCost(turn: Double) = when {
        abs(turn) < 30 -> 0.0
        abs(turn) > 150 -> 90.0
        turn > 0 -> 6.0
        else -> 15.0 // rẽ trái phải cắt dòng xe ngược chiều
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
        private const val LONG_SEARCH = 50_000
        private const val LAST_MAIN_CLASS = 9 // tertiary_link, xem CLASSES trong roadsdb.py
        /** Cao tốc có biển 120: đi trung bình khoảng 96. */
        private const val MOTORWAY_MAX_KMH = 96.0
        private const val TURN_BACK_S = 60.0
        private const val ISLAND_POINTS = 3000
        private const val WRONG_CARRIAGEWAY_S = 600.0
        private const val OFFROAD_S_PER_M = 0.7
        /** Tới đúng phía đường có điểm đến, trừ khi phải vòng quá xa. */
        private const val FAR_SIDE_S_PER_M = 8.0

        /** Tuyến khác phải có ít nhất chừng này phần đường mới, không thì chỉ là một đoạn tránh ngắn. */
        private const val NEW_SHARE = 0.3
        private const val SLOWER_S = 120.0
        private const val MOTORWAY_M = 2_000.0
        private const val END_M = 1_000.0

        /** Tốc độ trung bình ước tính (km/h) theo cấp đường, đã kể đèn đỏ; chưa đo ngoài thực tế. */
        private val CAR_KMH = doubleArrayOf(75.0, 45.0, 42.0, 32.0, 33.0, 26.0, 28.0, 22.0, 23.0, 20.0, 18.0, 13.0, 8.0, 8.0)
        private val MOTORCYCLE_KMH = doubleArrayOf(40.0, 35.0, 40.0, 30.0, 34.0, 27.0, 30.0, 24.0, 26.0, 22.0, 22.0, 18.0, 12.0, 12.0)

        // Chuyến xe máy thật giờ cao điểm trong phố lâu gấp đôi tốc độ ở trên. Mới chỉnh theo một chuyến, cần thêm chuyến thật.
        private const val CITY_DELAY = 1.6
        private const val HIGHWAY_DELAY = 1.2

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
