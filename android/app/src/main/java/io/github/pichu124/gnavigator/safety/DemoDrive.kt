package io.github.pichu124.gnavigator.safety

/**
 * Chuyến chạy giả trên đường thật, để thử biển tốc độ, cảnh báo vượt và camera khi ngồi ở nhà.
 * Chọn một camera, đi ngược các đoạn cùng tên về trước ít nhất 1 km, rồi chạy tới camera.
 */
object DemoDrive {
    class Route(val road: String, val limitKmh: Int, val points: List<Pair<Double, Double>>)

    fun route(data: RoadData, vehicle: Vehicle): Route? {
        val endingAt = HashMap<Pair<Double, Double>, MutableList<Int>>()
        for (w in 0 until data.wayCount) {
            if (usable(data, w, vehicle)) endingAt.getOrPut(data.path(w).last()) { ArrayList(1) }.add(w)
        }
        for (cam in data.cameras) {
            if (!cam.sure) continue
            var way = -1
            var best = 25.0
            data.forEachNear(cam.lat, cam.lon, 25.0) { w, d, _ ->
                if (d < best && usable(data, w, vehicle)) {
                    best = d
                    way = w
                }
            }
            if (way < 0) continue
            val limit = data.limit(way, vehicle, true).kmh
            val used = hashSetOf(way)
            var points = data.path(way)
            while (length(points) < MIN_LENGTH_M) {
                val prev = endingAt[points.first()]?.firstOrNull {
                    it !in used && data.name(it) == data.name(way) && data.limit(it, vehicle, true).kmh == limit
                } ?: break
                used.add(prev)
                points = data.path(prev).dropLast(1) + points
            }
            if (length(points) >= MIN_LENGTH_M) return Route(data.name(way), limit, points)
        }
        return null
    }

    private fun usable(data: RoadData, w: Int, v: Vehicle) =
        data.isOneway(w) && !data.isMinor(w) && data.name(w).isNotEmpty() && data.allows(w, v) &&
            data.limit(w, v, true).kmh > 0

    /** Mỗi giây một vị trí: dưới giới hạn, rồi vượt 12 km/h ở khúc giữa, rồi chậm lại. */
    fun fixes(route: Route, startMs: Long): List<Fix> {
        val total = length(route.points)
        val out = ArrayList<Fix>()
        var done = 0.0
        while (done < total) {
            val part = done / total
            val kmh = if (part in 0.35..0.85) route.limitKmh + 12 else route.limitKmh - 8
            val (lat, lon, bearing) = at(route.points, done)
            out.add(Fix(lat, lon, startMs + out.size * 1000L, kmh / 3.6, bearing, 5.0))
            done += kmh / 3.6
        }
        return out
    }

    private fun at(points: List<Pair<Double, Double>>, target: Double): Triple<Double, Double, Double> {
        var left = target
        for (i in 0 until points.size - 1) {
            val (a, b) = points[i] to points[i + 1]
            val (x, y) = Geo.offset(a.first, a.second, b.first, b.second)
            val len = Geo.hypot(x, y)
            if (len > 0 && (left <= len || i == points.size - 2)) {
                val t = (left / len).coerceAtMost(1.0)
                return Triple(a.first + (b.first - a.first) * t, a.second + (b.second - a.second) * t, Geo.bearing(x, y))
            }
            left -= len
        }
        return Triple(points.last().first, points.last().second, 0.0)
    }

    fun length(points: List<Pair<Double, Double>>): Double = points.zipWithNext().sumOf { (a, b) ->
        val (x, y) = Geo.offset(a.first, a.second, b.first, b.second)
        Geo.hypot(x, y)
    }

    private const val MIN_LENGTH_M = 1_000.0
}
