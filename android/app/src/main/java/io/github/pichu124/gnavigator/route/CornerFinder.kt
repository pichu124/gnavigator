package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.safety.Geo
import io.github.pichu124.gnavigator.safety.Vehicle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

/**
 * Tìm trên bản đồ góc rẽ mà Google Maps đang nói tới ("còn 200 m rẽ phải vào phố X").
 *
 * Đi dọc con đường đang chạy tới khoảng mét đó, xét mọi nhánh rẽ đúng phía mà xe được phép vào, ưu tiên nhánh
 * trùng tên. Hai nhánh hợp như nhau thì không đoán: vẽ sai góc tệ hơn là không vẽ.
 */
class CornerFinder(private val graph: RoadGraph, private val vehicle: Vehicle) {
    private val data = graph.data

    /** Góc rẽ: ở mét thứ mấy tính từ chỗ bắt đầu, nhánh rẽ, và đường đi tới đó. */
    class Corner internal constructor(internal val exit: Branch, internal val leg: Leg, internal val angle: Double, val atM: Double, val named: Boolean)

    /** Rời điểm [p] theo chiều [dir] trên đường chứa nó. */
    internal class Branch(val p: Int, val dir: Int)

    /** Một khúc giữa hai nút: rời nút theo [branch], tới nút [end] khi đã đi [atM] mét. */
    internal class Leg(val branch: Branch, val end: Int, val atM: Double, val detour: Double, val before: Leg?)

    /** [segment], [forward], [toEndM]: đang ở đoạn nào, đi chiều nào, còn mấy mét tới điểm cuối đoạn. */
    class Start(val segment: Int, val forward: Boolean, val toEndM: Double)

    /** [right]: rẽ phải hay trái; [names]: các tên Google ghi; null nếu không thấy hoặc không chắc. */
    fun find(from: Start, right: Boolean, distanceM: Double, names: Set<String>): Corner? {
        val farthest = distanceM + TOLERANCE_M
        val dir = if (from.forward) 1 else -1
        val branch = Branch(if (from.forward) from.segment else from.segment + 1, dir)
        val first = leg(branch, from.toEndM - length(branch.p, branch.p + dir), 0.0, null)
        val open = ArrayDeque(listOf(first))
        val best = HashMap<Long, Double>() // nút đã qua -> mức lệch thấp nhất
        val found = ArrayList<Pair<Double, Corner>>()
        while (open.isNotEmpty()) {
            val leg = open.removeLast()
            if (leg.atM > farthest) continue
            val key = leg.end.toLong() * 2 + (if (leg.branch.dir > 0) 1 else 0)
            if ((best[key] ?: Double.MAX_VALUE) <= leg.detour) continue
            best[key] = leg.detour
            val ways = exits(leg)
            val straightest = ways.minOfOrNull { abs(it.second) } ?: continue
            val road = data.name(data.pointWay[leg.end])
            for ((exit, angle) in ways) {
                val off = abs(leg.atM - distanceM)
                val turn = if (right) angle else -angle
                if (off <= TOLERANCE_M && turn in MIN_TURN..MAX_TURN) {
                    val name = key(data.name(data.pointWay[exit.p]))
                    val direct = name in names
                    val named = direct || (names.isNotEmpty() && leadsTo(exit, names))
                    val cost = off + leg.detour + if (direct) 0.0 else if (named) CONNECTOR_COST else if (name.isEmpty() || names.isEmpty()) 25.0 else 40.0
                    found.add(cost to Corner(exit, leg, angle, leg.atM, named))
                }
                val sameRoad = road.isNotEmpty() && data.name(data.pointWay[exit.p]) == road
                if (abs(angle) <= MAX_BEND || sameRoad || ways.size == 1) {
                    val detour = if (ways.size == 1 || abs(angle) <= straightest + 5) 0.0 else if (sameRoad) 5.0 else 15.0
                    open.add(leg(exit, leg.atM, leg.detour + detour, leg))
                }
            }
        }
        return choose(found, names.isNotEmpty())
    }

    private fun choose(found: List<Pair<Double, Corner>>, given: Boolean): Corner? {
        // Google có ghi tên phố mà không nhánh nào trùng tên thì thôi: đoán theo khoảng cách sai khoảng 1/3 số lần.
        val pool = (if (given) found.filter { it.second.named } else found).sortedBy { it.first }
        val (cost, best) = pool.firstOrNull() ?: return null
        for ((c, other) in pool.drop(1)) {
            if (c - cost >= (if (best.named) CLEAR_M else UNNAMED_CLEAR_M)) break
            if (!same(best, other)) return null
        }
        return best
    }

    /** Cùng một chỗ rẽ: hai nút sát nhau của một ngã ba, vào cùng một phố, cùng hướng. Một ngõ có thể có hai lối vào cách nhau vài chục mét. */
    fun same(a: Corner, b: Corner): Boolean = length(a.leg.end, b.leg.end) < SAME_M &&
        data.name(data.pointWay[a.exit.p]) == data.name(data.pointWay[b.exit.p]) &&
        Geo.angle(bearingAfter(a.exit), bearingAfter(b.exit)) < 60

    /** Tuyến ngắn để vẽ: từ vị trí hiện tại, qua góc rẽ, rồi [aheadM] mét trên phố mới. */
    fun line(from: Start, corner: Corner, aheadM: Double, names: Set<String>): Route {
        val lat = ArrayList<Double>()
        val lon = ArrayList<Double>()
        val way = ArrayList<Int>()
        fun add(p: Int) {
            lat.add(data.latE6[p] / 1e6)
            lon.add(data.lonE6[p] / 1e6)
        }
        fun follow(b: Branch, end: Int) {
            var p = b.p
            while (p != end) {
                way.add(data.pointWay[b.p])
                p += b.dir
                add(p)
            }
        }
        val legs = generateSequence(corner.leg) { it.before }.toList().reversed()
        val b0 = legs[0].branch
        val next = b0.p + b0.dir
        val t = (from.toEndM / length(b0.p, next).coerceAtLeast(0.01)).coerceIn(0.0, 1.0)
        lat.add((data.latE6[next] + (data.latE6[b0.p] - data.latE6[next]) * t) / 1e6)
        lon.add((data.lonE6[next] + (data.lonE6[b0.p] - data.lonE6[next]) * t) / 1e6)
        way.add(data.pointWay[b0.p])
        add(next)
        follow(Branch(next, b0.dir), legs[0].end)
        for (l in legs.drop(1)) follow(l.branch, l.end)
        val cornerAt = lat.size - 1
        var leg: Leg? = leg(corner.exit, 0.0, 0.0, null)
        while (leg != null) {
            follow(leg.branch, leg.end)
            leg = if (leg.atM >= aheadM) null else onward(leg, names)
        }
        // Cắt đúng ở mét cuối: đoạn cuối trong dữ liệu có thể dài cả cây số.
        val whole = Route(lat.toDoubleArray(), lon.toDoubleArray(), way.toIntArray(), DoubleArray(lat.size), emptyList(), "")
        val atM = whole.metersAt[cornerAt]
        val i = whole.indexAt(atM + aheadM).coerceAtMost(whole.size - 2)
        val u = ((atM + aheadM - whole.metersAt[i]) / (whole.metersAt[i + 1] - whole.metersAt[i]).coerceAtLeast(0.01)).coerceIn(0.0, 1.0)
        val la = whole.lat.copyOf(i + 2).also { it[i + 1] = it[i] + (it[i + 1] - it[i]) * u }
        val lo = whole.lon.copyOf(i + 2).also { it[i + 1] = it[i] + (it[i + 1] - it[i]) * u }
        val step = Step(if (corner.angle > 0) "R" else "L", atM, "")
        return Route(la, lo, whole.segmentWay.copyOf(i + 1), DoubleArray(i + 2), listOf(step), "")
    }

    /** Đi tiếp trên phố mới: theo tên Google ghi, rồi theo phố đang đi, rồi nhánh thẳng nhất. */
    private fun onward(leg: Leg, names: Set<String>): Leg? {
        val road = data.name(data.pointWay[leg.end])
        val ways = exits(leg)
        fun straightest(maxAngle: Double, ok: (String) -> Boolean) =
            ways.filter { abs(it.second) <= maxAngle && ok(data.name(data.pointWay[it.first.p])) }.minByOrNull { abs(it.second) }
        val on = key(road) in names
        val next = (if (on) null else straightest(100.0) { key(it) in names })
            ?: straightest(80.0) { road.isNotEmpty() && it == road } ?: straightest(MAX_BEND) { true } ?: return null
        return leg(next.first, leg.atM, 0.0, leg)
    }

    /** Nhánh này là đoạn nối ngắn dẫn vào phố có tên trong [names]. */
    private fun leadsTo(exit: Branch, names: Set<String>): Boolean {
        val l = leg(exit, 0.0, 0.0, null)
        return l.atM < CONNECTOR_M && exits(l).any { key(data.name(data.pointWay[it.first.p])) in names }
    }

    private fun leg(b: Branch, startM: Double, detour: Double, before: Leg?): Leg {
        var p = b.p
        var m = startM
        do {
            m += length(p, p + b.dir)
            p += b.dir
        } while (graph.hasNext(p, b.dir) && !graph.isJunction(p))
        return Leg(b, p, m, detour, before)
    }

    /** Các nhánh xe được phép đi khi tới cuối khúc này (không kể quay lại), kèm góc: dương là sang phải. */
    private fun exits(leg: Leg): List<Pair<Branch, Double>> {
        val p = leg.end
        val way = data.pointWay[p]
        val rules = graph.rulesAt(p)?.filter { it.from == way && if (vehicle == Vehicle.CAR) it.car else it.motorcycle }
        val before = bearing(back(p, -leg.branch.dir), p)
        val out = ArrayList<Pair<Branch, Double>>()
        graph.forEachBranch(p) { q, d ->
            val w = data.pointWay[q]
            if (!(q == p && d == -leg.branch.dir) && (d > 0 || !data.isOneway(w)) && data.allows(w, vehicle) &&
                (rules.isNullOrEmpty() || rules.none { if (it.only) it.to != w else it.to == w && w != way })
            ) {
                val b = Branch(q, d)
                out.add(b to Router.signedAngle(before, bearingAfter(b)))
            }
        }
        return out
    }

    private fun bearingAfter(b: Branch) = bearing(b.p, back(b.p, b.dir))

    /** Điểm cách p khoảng 15 m theo chiều này, để góc không bị lệch vì một đoạn quá ngắn. */
    private fun back(p: Int, dir: Int): Int {
        var e = p
        while (graph.hasNext(e, dir) && (e == p || length(p, e) < LOOK_M)) e += dir
        return e
    }

    private fun cosLat(p: Int) = cos(data.latE6[p] / 1e6 * PI / 180)
    private fun length(a: Int, b: Int) =
        Geo.hypot((data.lonE6[b] - data.lonE6[a]) * M_PER_E6 * cosLat(a), (data.latE6[b] - data.latE6[a]) * M_PER_E6)
    private fun bearing(a: Int, b: Int) = Geo.bearing((data.lonE6[b] - data.lonE6[a]) * cosLat(a), (data.latE6[b] - data.latE6[a]).toDouble())

    companion object {
        private const val M_PER_E6 = 0.11132
        private const val LOOK_M = 15.0
        /** Khoảng cách của Google và vị trí GPS lệch nhau tới chừng này (chuyến ghi thật: GPS lệch 25 m). */
        private const val TOLERANCE_M = 50.0
        private const val CLEAR_M = 20.0
        private const val UNNAMED_CLEAR_M = 100.0
        private const val CONNECTOR_COST = 15.0
        private const val SAME_M = 25.0
        private const val CONNECTOR_M = 60.0
        private const val MIN_TURN = 25.0
        private const val MAX_TURN = 170.0
        private const val MAX_BEND = 45.0
        private val KIND = Regex("\\b(?:duong|pho|d|p)\\b")
        private val ALLEY = Regex("\\bng\\b")
        private val NATIONAL = Regex("\\b(?:quoc lo|ql) ?(?=\\d)")
        private val PROVINCIAL = Regex("\\b(?:tinh lo|duong tinh|tl|dt) ?(?=\\d)")
        private val SPACES = Regex(" +")

        /** "Đ. Láng", "Đường Láng" -> "lang"; "Ng. 5 P. X" -> "ngo 5 x". */
        fun key(name: String): String = PlaceSearch.fold(name).replace(NATIONAL, "ql").replace(PROVINCIAL, "tl")
            .replace(KIND, "").replace(ALLEY, "ngo").replace(SPACES, " ").trim()

        /** Các tên trong một dòng của Google, ví dụ "Phố Huế / Vành Đai 1". */
        fun keys(vararg texts: String?): Set<String> =
            texts.filterNotNull().flatMap { it.split(" / ") }.map(::key).filter { it.isNotEmpty() }.toSet()
    }
}
