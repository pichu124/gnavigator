package io.github.pichu124.gnavigator.safety

/** Một lần định vị GPS. [bearing] và [speedMps] null khi GPS không cho. */
data class Fix(
    val lat: Double,
    val lon: Double,
    val timeMs: Long,
    val speedMps: Double?,
    val bearing: Double?,
    val accuracyM: Double,
)

/** [segment], [t]: đang ở đoạn từ điểm nào tới điểm kế tiếp, và chỗ nào trên đoạn (0..1); [forward]: đi theo chiều vẽ. */
class Match(val way: Int, val limit: Limit, val road: String, val forward: Boolean, val segment: Int, val t: Double)

/**
 * Tìm đường đang đi từ vị trí và hướng đi.
 *
 * Bỏ đường loại xe này không được đi (nên xe máy không bị nhận nhầm lên đường trên cao dành cho ô tô).
 * Ưu tiên đường đang đi ở lần trước để không nhảy qua lại, và đường nằm trên tuyến khi đang dẫn đường. Khi hai đường gần như ngang nhau mà
 * giới hạn khác nhau (đường trên cao, đường gom) thì không đoán: hiện mức thấp, chỉ cảnh báo khi vượt mức cao.
 */
class RoadMatcher(private val data: RoadData, private val vehicle: Vehicle) {
    private var lastWay = -1

    private class Candidate(val way: Int, val raw: Double, val cost: Double, val forward: Boolean, val segment: Int, val t: Double)

    fun match(fix: Fix, heading: Double?, onRoute: Set<Int> = emptySet()): Match? {
        val best = HashMap<Int, Candidate>()
        val lastName = if (lastWay >= 0) data.name(lastWay) else ""
        data.forEachSegmentNear(fix.lat, fix.lon, RADIUS_M + fix.accuracyM.coerceAtMost(15.0)) { i, dist, t, bearing ->
            val way = data.pointWay[i]
            if (!data.allows(way, vehicle)) return@forEachSegmentNear
            var forward = true
            var turn = 0.0
            if (heading != null) {
                turn = Geo.angle(heading, bearing)
                if (!data.isOneway(way) && turn > 90) {
                    turn = 180 - turn
                    forward = false
                }
                if (turn > MAX_TURN) return@forEachSegmentNear
            }
            var raw = dist + turn * 0.25
            if (data.isMinor(way)) raw += 8
            var cost = raw
            if (way == lastWay) cost -= 12
            else if (lastName.isNotEmpty() && data.name(way) == lastName) cost -= 8
            if (way in onRoute) cost -= ON_ROUTE_M
            val c = best[way]
            if (c == null || cost < c.cost) best[way] = Candidate(way, raw, cost, forward, i, t)
        }
        val top = best.values.minByOrNull { it.cost }
        if (top == null) {
            lastWay = -1
            return null
        }
        lastWay = top.way
        val limit = data.limit(top.way, vehicle, top.forward)
        // So bằng khoảng cách thật, không tính phần ưu tiên đường cũ: nếu không, chọn nhầm lúc đầu
        // sẽ được giữ mãi mà vẫn coi là chắc.
        val limits = best.values
            .filter { it.way != top.way && it.raw < top.raw + UNSURE_M }
            .map { data.limit(it.way, vehicle, it.forward).kmh } + limit.kmh
        val shown = when {
            limits.all { it == limit.kmh } -> limit
            limits.any { it == 0 } -> Limit.UNKNOWN
            else -> Limit(limits.min(), 1, limits.max())
        }
        return Match(top.way, shown, data.name(top.way), top.forward, top.segment, top.t)
    }

    private companion object {
        const val RADIUS_M = 25.0
        const val MAX_TURN = 50.0
        const val UNSURE_M = 6.0
        const val ON_ROUTE_M = 15.0
    }
}
