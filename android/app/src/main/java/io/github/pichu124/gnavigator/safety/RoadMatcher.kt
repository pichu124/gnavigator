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

class Match(val way: Int, val limit: Limit, val road: String)

/**
 * Tìm đường đang đi từ vị trí và hướng đi.
 *
 * Bỏ đường loại xe này không được đi (nên xe máy không bị nhận nhầm lên đường trên cao dành cho ô tô).
 * Ưu tiên đường đang đi ở lần trước để không nhảy qua lại. Khi hai đường gần như ngang nhau mà
 * giới hạn khác nhau (đường trên cao và đường bên dưới) thì trả limit không rõ, không đoán.
 */
class RoadMatcher(private val data: RoadData, private val vehicle: Vehicle) {
    private var lastWay = -1

    private class Candidate(val way: Int, var cost: Double, var forward: Boolean)

    fun match(fix: Fix, heading: Double?): Match? {
        val best = HashMap<Int, Candidate>()
        val lastName = if (lastWay >= 0) data.name(lastWay) else ""
        data.forEachNear(fix.lat, fix.lon, RADIUS_M + fix.accuracyM.coerceAtMost(15.0)) { way, dist, bearing ->
            if (!data.allows(way, vehicle)) return@forEachNear
            var forward = true
            var turn = 0.0
            if (heading != null) {
                turn = Geo.angle(heading, bearing)
                if (!data.isOneway(way) && turn > 90) {
                    turn = 180 - turn
                    forward = false
                }
                if (turn > MAX_TURN) return@forEachNear
            }
            var cost = dist + turn * 0.25
            if (data.isMinor(way)) cost += 8
            if (way == lastWay) cost -= 12
            else if (lastName.isNotEmpty() && data.name(way) == lastName) cost -= 8
            val c = best[way]
            if (c == null) best[way] = Candidate(way, cost, forward)
            else if (cost < c.cost) {
                c.cost = cost
                c.forward = forward
            }
        }
        val top = best.values.minByOrNull { it.cost }
        if (top == null) {
            lastWay = -1
            return null
        }
        lastWay = top.way
        val limit = data.limit(top.way, vehicle, top.forward)
        val unsure = best.values.any {
            it.way != top.way && it.cost < top.cost + UNSURE_M &&
                data.limit(it.way, vehicle, it.forward).kmh != limit.kmh
        }
        return Match(top.way, if (unsure) Limit.UNKNOWN else limit, data.name(top.way))
    }

    private companion object {
        const val RADIUS_M = 25.0
        const val MAX_TURN = 50.0
        const val UNSURE_M = 6.0
    }
}
