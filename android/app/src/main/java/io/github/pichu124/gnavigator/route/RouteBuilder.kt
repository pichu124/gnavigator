package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.safety.Geo
import io.github.pichu124.gnavigator.safety.Vehicle
import kotlin.math.abs
import kotlin.math.roundToInt

/** Đổi chuỗi điểm A* tìm được thành tuyến có hình và chỉ dẫn rẽ. */
internal class RouteBuilder(
    private val graph: RoadGraph,
    private val vehicle: Vehicle,
    private val speed: (way: Int, dir: Int) -> Double,
) {
    private val data = graph.data

    private lateinit var lat: DoubleArray
    private lateinit var lon: DoubleArray
    private lateinit var way: IntArray   // đường của đoạn i -> i + 1
    private lateinit var node: IntArray  // điểm trong dữ liệu đường; -1 ở hai đầu tuyến
    private lateinit var meters: DoubleArray

    /** [states]: các trạng thái (điểm * 2 + chiều) từ sau đoạn đầu tới trước đoạn cuối. */
    fun build(startSegment: Int, startT: Double, states: List<Int>, endSegment: Int, endT: Double, name: String, wish: Wish = Wish()): Route {
        val n = states.size + 2
        lat = DoubleArray(n)
        lon = DoubleArray(n)
        way = IntArray(n - 1)
        node = IntArray(n) { -1 }
        lat[0] = between(data.latE6, startSegment, startT)
        lon[0] = between(data.lonE6, startSegment, startT)
        lat[n - 1] = between(data.latE6, endSegment, endT)
        lon[n - 1] = between(data.lonE6, endSegment, endT)
        val seconds = DoubleArray(n)
        meters = DoubleArray(n)
        for (i in 1 until n) {
            val dir: Int
            if (i < n - 1) {
                val p = states[i - 1] shr 1
                node[i] = p
                lat[i] = data.latE6[p] / 1e6
                lon[i] = data.lonE6[p] / 1e6
                way[i - 1] = data.pointWay[p]
                dir = if (states[i - 1] and 1 == 1) 1 else -1
            } else {
                way[i - 1] = data.pointWay[endSegment]
                dir = 1
            }
            val (x, y) = Geo.offset(lat[i - 1], lon[i - 1], lat[i], lon[i])
            meters[i] = meters[i - 1] + Geo.hypot(x, y)
            seconds[i] = seconds[i - 1] + (meters[i] - meters[i - 1]) / speed(way[i - 1], dir)
        }
        return Route(lat, lon, way, seconds, steps(name), name, wish)
    }

    private fun between(e6: IntArray, i: Int, t: Double) = (e6[i] + (e6[i + 1] - e6[i]) * t) / 1e6

    private fun steps(destination: String): List<Step> {
        val out = ArrayList<Step>()
        val turns = ArrayList<Double>() // góc của từng bước trong out, để gộp quay đầu
        var lastEnd = 0.0     // chỗ rẽ gần nhất kết thúc ở mét nào
        var corner = 0        // góc rẽ thật gần nhất, không kể các nút chỉ hơi chếch quanh nó
        var roadBefore = way[0] // đường đang đi trước chỗ rẽ gần nhất
        var k = 1
        while (k < lat.size - 1) {
            if (!graph.isJunction(node[k])) {
                k++
                continue
            }
            if (data.isRoundabout(way[k]) && !data.isRoundabout(way[k - 1])) {
                var e = k + 1
                var exits = 1
                while (e < lat.size - 1 && data.isRoundabout(way[e])) {
                    if (hasExit(e)) exits++
                    e++
                }
                val leaves = e < lat.size - 1
                val road = roadName(if (leaves) e else k)
                out.add(Step("O", meters[k], if (leaves) "Lối ra $exits: $road" else road, if (leaves) ringAngle(k, e) else null))
                turns.add(0.0)
                k = e + 1
                continue
            }
            val angle = Router.signedAngle(bearingBefore(k), bearingAfter(k))
            val code = codeAt(k, angle)
            if (code != null) {
                val last = out.lastOrNull()
                val before = turns.lastOrNull() ?: 0.0
                val sum = before + angle
                val gap = meters[k] - lastEnd
                val near = last != null && last.code in SIDES && gap < SAME_TURN_M && !twoTurns(corner, k, gap, before, angle, roadBefore)
                // Một nút giao rộng gồm nhiều nút sát nhau trên bản đồ: rẽ cùng phía liên tiếp, hoặc hơi
                // chếch rồi mới rẽ, chỉ là một lần rẽ; đủ 150 độ (qua dải phân cách) là quay đầu.
                // Rẽ trái rồi rẽ phải ngay thì vẫn là hai lần.
                if (last != null && near && (before * angle > 0 || abs(before) < TURN_DEG || abs(angle) < TURN_DEG)) {
                    if (abs(sum) < STRAIGHT_DEG) {
                        out.removeAt(out.size - 1)
                        turns.removeAt(turns.size - 1)
                    } else {
                        out[out.size - 1] = Step(if (abs(sum) > 150) "U" else if (sum > 0) "R" else "L", last.atM, roadName(k))
                        turns[turns.size - 1] = sum
                        if (abs(before) < TURN_DEG || (abs(angle) >= TURN_DEG && !bends(k, angle))) corner = k
                    }
                } else {
                    out.add(Step(code, meters[k], roadName(k)))
                    turns.add(angle)
                    roadBefore = way[k - 1]
                    corner = k
                }
                lastEnd = meters[k]
            }
            k++
        }
        out.add(Step("D", meters.last(), destination))
        return out
    }

    /**
     * Hai góc cùng phía ở nút [a] và [k] là hai lần rẽ (vào phố này rồi rẽ tiếp vào phố kia), hay một nút giao rộng?
     * Vẫn là một khi hai góc sát nhau, khi sang chiều bên kia của chính con đường đang đi, khi đi qua nhánh nối, và khi
     * con phố vừa rẽ vào tự uốn thêm. Khoảng cách tính từ góc thật: nút phụ nằm giữa không làm hai góc gần nhau hơn.
     */
    private fun twoTurns(a: Int, k: Int, gap: Double, before: Double, angle: Double, roadBefore: Int): Boolean {
        val sum = abs(before + angle)
        val corners = abs(before) >= TURN_DEG && abs(angle) >= TURN_DEG
        if ((if (corners) meters[k] - meters[a] else gap) < MEDIAN_M) return false
        if (sum > 150) return !otherCarriageway(roadBefore, way[k])
        if (!corners) return false
        if (bends(k, angle)) return false
        return !(a until k).all { data.isLink(way[it]) || (sum < SLIP_DEG && isSlip(way[it], roadBefore, way[k])) }
    }

    /** Vẫn trên con phố có tên đó, chỉ là nó uốn ở nút [k]. */
    private fun bends(k: Int, angle: Double) =
        abs(angle) < BEND_DEG && data.name(way[k]).let { it.isNotEmpty() && it == data.name(way[k - 1]) }

    /** Làn rẽ một chiều, bản đồ không ghi là nhánh nối: không tên, hoặc mang tên của đường nó nối. */
    private fun isSlip(w: Int, from: Int, to: Int) =
        data.isOneway(w) && data.name(w).let { it.isEmpty() || it == data.name(from) || it == data.name(to) }

    /** Hai chiều của một đường đôi: cùng tên, hoặc cùng không tên mà cùng cấp và đều một chiều. */
    private fun otherCarriageway(a: Int, b: Int) = data.name(a) == data.name(b) &&
        (data.name(a).isNotEmpty() || (data.isOneway(a) && data.isOneway(b) && data.roadClass(a) == data.roadClass(b)))

    private fun codeAt(k: Int, angle: Double): String? {
        val side = if (angle > 0) "R" else "L"
        val sameWay = way[k] == way[k - 1]
        val minorOnly = sideRoads(k).let { roads -> roads.isEmpty() || roads.all { data.isMinor(it) } }
        if (abs(angle) > 150) return "U"
        if (abs(angle) >= TURN_DEG) {
            // Đường tự uốn cong, chỉ có ngõ nhỏ nhập vào: không phải chỗ rẽ.
            return if (minorOnly && (sameWay || data.name(way[k]).let { it.isNotEmpty() && it == data.name(way[k - 1]) })) null else side
        }
        // Ngã ba chữ Y: phải nói rõ khi có nhánh khác thẳng hơn, hoặc khi rời đường chính vào nhánh nối.
        val rival = otherExits(k).filter { !data.isMinor(it.first) || data.isMinor(way[k]) }
            .map { it.second }.minByOrNull { abs(it) } ?: return null
        if (abs(rival) > 45) return null
        val leaving = !sameWay && data.isLink(way[k]) && !data.isLink(way[k - 1])
        val straighter = abs(angle) > 12 && abs(rival) < abs(angle) - 8
        return if (leaving || straighter) (if (angle > rival) "R" else "L") else null
    }

    /** Đường khác chạm vào nút k, không kể đoạn vừa đi và đoạn sắp đi. */
    private fun sideRoads(k: Int): List<Int> {
        val out = ArrayList<Int>()
        graph.forEachBranch(node[k]) { q, d -> if (!onRoute(k, q + d)) out.add(data.pointWay[q]) }
        return out
    }

    /** Lối khác được phép đi ở nút k: đường và góc so với hướng đang đi. */
    private fun otherExits(k: Int): List<Pair<Int, Double>> {
        val before = bearingBefore(k)
        val out = ArrayList<Pair<Int, Double>>()
        graph.forEachBranch(node[k]) { q, d ->
            val w = data.pointWay[q]
            if (!onRoute(k, q + d) && (d > 0 || !data.isOneway(w)) && data.allows(w, vehicle)) {
                // Nhìn xa khoảng 15 m theo nhánh đó, như với chính tuyến.
                var end = q + d
                while (graph.hasNext(end, d) && distance(q, end) < LOOK_M) end += d
                out.add(w to Router.signedAngle(before, bearing(q, end)))
            }
        }
        return out
    }

    private fun hasExit(k: Int): Boolean {
        var found = false
        graph.forEachBranch(node[k]) { q, d ->
            val w = data.pointWay[q]
            if (!data.isRoundabout(w) && !data.isMinor(w) && (d > 0 || !data.isOneway(w)) && data.allows(w, vehicle)) found = true
        }
        return found
    }

    private fun onRoute(k: Int, p: Int): Boolean = samePlace(p, k - 1) || samePlace(p, k + 1) ||
        // Hai đầu tuyến nằm giữa một đoạn: so theo đường.
        (node[k - 1] < 0 && data.pointWay[p] == way[k - 1] && !aheadOnSameWay(k, p)) ||
        (node[k + 1] < 0 && data.pointWay[p] == way[k])

    private fun aheadOnSameWay(k: Int, p: Int) = way[k] == way[k - 1] && samePlace(p, k + 1)

    private fun samePlace(p: Int, k: Int) =
        node[k] >= 0 && data.latE6[p] == data.latE6[node[k]] && data.lonE6[p] == data.lonE6[node[k]]

    /** Tên đường sau chỗ rẽ; đường không tên thì lấy đường có tên kế tiếp trên tuyến. */
    private fun roadName(k: Int): String {
        for (i in k until way.size) {
            if (meters[i] - meters[k] > NAME_AHEAD_M) break
            val name = data.name(way[i])
            if (name.isNotEmpty()) return name
        }
        return if (data.isLink(way[k])) "nhánh rẽ" else "đường nhỏ"
    }

    /**
     * Ra khỏi vòng xuyến về hướng nào so với hướng vào. Sát vòng thì đường thường toè ra hoặc uốn theo vòng, nên nhìn đoạn
     * cách vòng [RING_NEAR_M] tới [RING_FAR_M], không vượt qua chỗ rẽ nào khác.
     */
    private fun ringAngle(k: Int, e: Int): Int {
        var a = k - 1
        while (a > 0 && meters[k] - meters[a] < RING_FAR_M && !(meters[k] - meters[a] > RING_NEAR_M && turnsAt(a))) a--
        var b = e + 1
        while (b < lat.size - 1 && meters[b] - meters[e] < RING_FAR_M && !(meters[b] - meters[e] > RING_NEAR_M && turnsAt(b))) b++
        val inFrom = maxOf(meters[a], meters[k] - RING_FAR_M)
        val outTo = minOf(meters[b], meters[e] + RING_FAR_M)
        val inTo = if (meters[k] - inFrom > 1.5 * RING_NEAR_M) meters[k] - RING_NEAR_M else meters[k]
        val outFrom = if (outTo - meters[e] > 1.5 * RING_NEAR_M) meters[e] + RING_NEAR_M else meters[e]
        val angle = Router.signedAngle(bearingAlong(inFrom, inTo), bearingAlong(outFrom, outTo))
        // Ngược hẳn lại: đi gần hết vòng là quay đầu (-180), mới chớm vào đã ra là ngoặt phải (180).
        val swept = -(k + 1 until e).sumOf { Router.signedAngle(bearingAt(it - 1), bearingAt(it)) }
        return when {
            angle > RING_BACK_DEG && swept > 180 -> -180
            angle < -RING_BACK_DEG && swept < 90 -> 180
            else -> angle.roundToInt()
        }
    }

    private fun turnsAt(i: Int) = data.isRoundabout(way[i]) || data.isRoundabout(way[i - 1]) ||
        (graph.isJunction(node[i]) && abs(Router.signedAngle(bearingBefore(i), bearingAfter(i))) >= TURN_DEG)

    private fun bearingAt(i: Int) = bearingAlong(meters[i], meters[i + 1])

    /** Hướng từ mét [from] tới mét [to] của tuyến. */
    private fun bearingAlong(from: Double, to: Double): Double {
        fun at(m: Double): Pair<Double, Double> {
            val i = meters.binarySearch(m).let { if (it < 0) -it - 2 else it }.coerceIn(0, lat.size - 2)
            val t = (m - meters[i]) / (meters[i + 1] - meters[i]).coerceAtLeast(0.01)
            return lat[i] + (lat[i + 1] - lat[i]) * t to lon[i] + (lon[i + 1] - lon[i]) * t
        }
        val (a, b) = at(from) to at(to)
        return Geo.offset(a.first, a.second, b.first, b.second).let { (x, y) -> Geo.bearing(x, y) }
    }

    private fun bearingBefore(k: Int): Double {
        var i = k - 1
        while (i > 0 && meters[k] - meters[i] < LOOK_M) i--
        return Geo.offset(lat[i], lon[i], lat[k], lon[k]).let { (x, y) -> Geo.bearing(x, y) }
    }

    private fun bearingAfter(k: Int): Double {
        var i = k + 1
        while (i < lat.size - 1 && meters[i] - meters[k] < LOOK_M) i++
        return Geo.offset(lat[k], lon[k], lat[i], lon[i]).let { (x, y) -> Geo.bearing(x, y) }
    }

    private fun offset(a: Int, b: Int) =
        Geo.offset(data.latE6[a] / 1e6, data.lonE6[a] / 1e6, data.latE6[b] / 1e6, data.lonE6[b] / 1e6)

    private fun distance(a: Int, b: Int) = offset(a, b).let { (x, y) -> Geo.hypot(x, y) }
    private fun bearing(a: Int, b: Int) = offset(a, b).let { (x, y) -> Geo.bearing(x, y) }

    private companion object {
        const val TURN_DEG = 35.0
        const val LOOK_M = 15.0
        const val SAME_TURN_M = 60.0
        const val MEDIAN_M = 25.0
        const val BEND_DEG = 60.0
        const val SLIP_DEG = 120.0
        const val STRAIGHT_DEG = 20.0
        val SIDES = setOf("L", "R", "U")
        const val NAME_AHEAD_M = 400.0
        const val RING_NEAR_M = 20.0
        const val RING_FAR_M = 60.0
        const val RING_BACK_DEG = 120.0
    }
}
