package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.safety.Geo
import io.github.pichu124.gnavigator.safety.RoadData
import java.text.Normalizer

class Place(val name: String, val lat: Double, val lon: Double, val distM: Double, val isRoad: Boolean) {
    fun distanceTo(la: Double, lo: Double) = Geo.offset(lat, lon, la, lo).let { (x, y) -> Geo.hypot(x, y) }
}

/** Tìm địa điểm và tên đường ngay trong dữ liệu có sẵn, không cần mạng, gõ không dấu cũng được. */
class PlaceSearch(private val data: RoadData) {
    private val placeKeys = Array(data.placeCount) { fold(data.placeName(it)) }
    private val roads: List<Pair<String, IntArray>>

    init {
        // Phố trùng tên ở hai thành phố là hai kết quả, nên gom theo tên và theo ô khoảng 50 km.
        val byName = HashMap<Pair<String, Int>, MutableList<Int>>()
        for (w in 0 until data.wayCount) {
            val n = data.name(w)
            if (n.isNotEmpty() && !data.isMinor(w)) byName.getOrPut(n to area(w)) { ArrayList() }.add(w)
        }
        roads = byName.map { (n, w) -> n.first to w.toIntArray() }
    }

    private fun area(way: Int) = data.firstPoint(way).let { p -> data.latE6[p] / 500_000 * 1000 + data.lonE6[p] / 500_000 }

    private val roadKeys = roads.map { fold(it.first) }

    fun find(query: String, lat: Double, lon: Double, limit: Int = 25): List<Place> {
        val words = fold(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val whole = words.joinToString(" ")
        val typed = query.trim().lowercase()
        fun score(name: String, key: String, distM: Double, road: Boolean): Double {
            val match = if (key == whole) 0.0 else if (key.startsWith(whole)) 2_000.0 else if (" $key".contains(" $whole")) 4_000.0 else 8_000.0
            // Gõ đúng tên một nơi thì dù xa vẫn phải thấy ngay: "Hạ Long" là thành phố, không phải quán sữa chua gần nhà.
            if (match == 0.0 && !road) return minOf(distM, 3_000.0) + distM * 0.002 - if (name.lowercase() == typed) 500 else 0
            // Xa hơn vài chục km thì khoảng cách không còn quan trọng bằng tên.
            val nearby = if (match == 0.0) 3_000.0 else 20_000.0
            return match + if (distM <= nearby) distM else nearby + (distM - nearby) * 0.05
        }
        val found = ArrayList<Pair<Double, Place>>()
        for (i in placeKeys.indices) {
            if (!matches(placeKeys[i], words)) continue
            val la = data.placeLatE6[i] / 1e6
            val lo = data.placeLonE6[i] / 1e6
            val d = distance(lat, lon, la, lo)
            found.add(score(data.placeName(i), placeKeys[i], d, false) to Place(data.placeName(i), la, lo, d, false))
        }
        for (i in roads.indices) {
            if (!matches(roadKeys[i], words)) continue
            // Đường dài có nhiều đoạn: lấy đoạn gần nhất.
            val p = roads[i].second.map { w -> data.path(w).let { it[it.size / 2] } }
                .minByOrNull { distance(lat, lon, it.first, it.second) } ?: continue
            val d = distance(lat, lon, p.first, p.second)
            found.add(score(roads[i].first, roadKeys[i], d, true) to Place(roads[i].first, p.first, p.second, d, true))
        }
        found.sortBy { it.first }
        // Một nơi có thể được vẽ cả dạng điểm lẫn toà nhà: bỏ bản trùng tên sát nhau.
        val out = ArrayList<Place>()
        for ((_, p) in found) {
            if (out.none { it.name == p.name && distance(it.lat, it.lon, p.lat, p.lon) < 150 }) out.add(p)
            if (out.size == limit) break
        }
        return out
    }

    private fun matches(key: String, words: List<String>) = words.all { w -> key.startsWith(w) || key.contains(" $w") }

    private fun distance(a: Double, b: Double, c: Double, d: Double) = Geo.offset(a, b, c, d).let { (x, y) -> Geo.hypot(x, y) }

    companion object {
        private val MARKS = Regex("\\p{Mn}+")
        private val OTHER = Regex("[^a-z0-9]+")

        /** Bỏ dấu, chữ thường, chỉ còn chữ và số: "Đường Láng" -> "duong lang". */
        fun fold(s: String): String = Normalizer.normalize(s.lowercase().replace('đ', 'd'), Normalizer.Form.NFD)
            .replace(MARKS, "").replace(OTHER, " ").trim()
    }
}
