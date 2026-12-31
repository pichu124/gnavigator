package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.safety.RoadData
import io.github.pichu124.gnavigator.safety.TurnRule
import io.github.pichu124.gnavigator.safety.Vehicle

/**
 * Nối các đường tại nút chung. OSM dùng chung một nút ở chỗ giao nhau, nên hai điểm trùng toạ độ là một nút;
 * cầu vượt không có nút chung với đường bên dưới nên không bị nối nhầm.
 */
class RoadGraph(val data: RoadData) {
    /** Danh sách vòng các điểm cùng một nút; điểm không giao với ai thì trỏ về chính nó. */
    val nextSame = IntArray(data.latE6.size) { it }
    private val rules = HashMap<Long, MutableList<TurnRule>>()

    init {
        var bits = 16
        while (1 shl bits < nextSame.size + nextSame.size / 3) bits++ // bảng tạm, đầy tối đa 3/4
        val table = IntArray(1 shl bits) { -1 }
        for (p in nextSame.indices) {
            var h = ((data.latE6[p] * 73_856_093) xor (data.lonE6[p] * 19_349_663)).let { (it xor (it ushr 15)) and (table.size - 1) }
            while (true) {
                val q = table[h]
                if (q < 0) {
                    table[h] = p
                    break
                }
                if (data.latE6[q] == data.latE6[p] && data.lonE6[q] == data.lonE6[p]) {
                    nextSame[p] = nextSame[q]
                    nextSame[q] = p
                    break
                }
                h = (h + 1) and (table.size - 1)
            }
        }
        for (r in data.turnRules) rules.getOrPut(key(r.latE6, r.lonE6)) { ArrayList(1) }.add(r)
    }

    fun isJunction(p: Int) = nextSame[p] != p
    fun rulesAt(p: Int): List<TurnRule>? = rules[key(data.latE6[p], data.lonE6[p])]

    /** Gọi [action] với mỗi cách rời nút chứa p: đi từ điểm q sang q + dir (kể cả ngược chiều cấm). */
    inline fun forEachBranch(p: Int, action: (q: Int, dir: Int) -> Unit) {
        var q = p
        do {
            if (hasNext(q, 1)) action(q, 1)
            if (hasNext(q, -1)) action(q, -1)
            q = nextSame[q]
        } while (q != p)
    }

    private val regions = arrayOfNulls<IntArray>(Vehicle.entries.size)

    /**
     * Mỗi đường (way) thuộc vùng nào: hai đường khác vùng thì loại xe này không có cách nào chạy từ đường này sang đường kia,
     * như đất liền với đảo. Tính một lần cho mỗi loại xe, khi cần tới.
     */
    @Synchronized
    fun regions(vehicle: Vehicle): IntArray = regions[vehicle.ordinal] ?: IntArray(data.wayCount) { it }.also { parent ->
        fun root(w: Int): Int {
            var r = w
            while (parent[r] != r) {
                parent[r] = parent[parent[r]]
                r = parent[r]
            }
            return r
        }
        val open = BooleanArray(data.wayCount) { data.allows(it, vehicle) }
        for (p in nextSame.indices) {
            val w = data.pointWay[p]
            if (!open[w]) continue
            var q = nextSame[p]
            while (q != p && !open[data.pointWay[q]]) q = nextSame[q]
            if (q != p) parent[root(data.pointWay[q])] = root(w)
        }
        for (w in parent.indices) parent[w] = root(w)
        regions[vehicle.ordinal] = parent
    }

    fun hasNext(p: Int, dir: Int): Boolean {
        val n = p + dir
        return n >= 0 && n < data.pointWay.size && data.pointWay[n] == data.pointWay[p]
    }

    private fun key(lat: Int, lon: Int) = lat.toLong() shl 32 or (lon.toLong() and 0xFFFFFFFFL)
}
