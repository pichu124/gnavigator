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

    /**
     * Xe đứng yên hoặc bò từng chút, hướng GPS không tin được: vẫn trên con đường của [last], chỉ dịch theo vị trí mới.
     * Bò sang khúc kế tiếp thì tìm theo hướng của con đường.
     */
    fun stay(last: Match, fix: Fix): Match? {
        var best = RADIUS_M
        var segment = -1
        var at = 0.0
        data.forEachSegmentNear(fix.lat, fix.lon, RADIUS_M) { i, dist, t, _ ->
            if (data.pointWay[i] != last.way || dist >= best) return@forEachSegmentNear
            best = dist
            segment = i
            at = t
        }
        // Hình chiếu ở đúng đầu đường nghĩa là có thể đã sang khúc sau.
        val leaving = if (last.forward) segment + 1 == data.lastPoint(last.way) && at == 1.0 else segment == data.firstPoint(last.way) && at == 0.0
        if (segment >= 0 && !leaving) return Match(last.way, last.limit, last.road, last.forward, segment, at)
        val s = last.segment
        val (x, y) = Geo.offset(data.latE6[s] / 1e6, data.lonE6[s] / 1e6, data.latE6[s + 1] / 1e6, data.lonE6[s + 1] / 1e6)
        return match(fix, if (last.forward) Geo.bearing(x, y) else Geo.bearing(-x, -y))
    }

    private companion object {
        const val RADIUS_M = 25.0
        const val MAX_TURN = 50.0
        const val UNSURE_M = 6.0
        const val ON_ROUTE_M = 15.0
    }
}
