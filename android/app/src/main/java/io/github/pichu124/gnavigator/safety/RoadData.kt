package io.github.pichu124.gnavigator.safety

import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

enum class Vehicle(val label: String) { MOTORCYCLE("Xe máy"), CAR("Ô tô") }

/** Cấm rẽ tại nút (lat, lon, độ x 1e6): từ đường [from] sang đường [to]; [only]: chỉ được đi hướng này. */
class TurnRule(val from: Int, val latE6: Int, val lonE6: Int, val to: Int, val only: Boolean, val car: Boolean, val motorcycle: Boolean)

/** Vùng nền: hồ, sông, công viên. */
class Ground(val isWater: Boolean, val latE6: IntArray, val lonE6: IntArray)

/**
 * [sure] = false: mới có trong danh sách dự kiến, hoặc vị trí chỉ ước được; vẽ khác đi.
 * [heading]: chiều đi bị ghi hình (độ, 0 = bắc); null nếu nguồn không nói, coi như cả hai chiều.
 */
class Camera(val id: Int, val lat: Double, val lon: Double, val isSpeed: Boolean, val sure: Boolean, val name: String, val heading: Double? = null,
    /** Chỗ hay phạt tốc độ theo thông báo của công an, không phải camera cố định. */
    val isSpot: Boolean = false)

/**
 * Dữ liệu đường và camera, đọc từ roads.bin (định dạng: tools/gnavtools/roadsdb.py).
 * Nằm gọn trong mảng số và có chỉ mục lưới, để tra mỗi giây một lần không tốn pin.
 */
class RoadData private constructor(
    val note: String,
    private val names: Array<String>,
    private val wayName: IntArray,
    private val wayFlags: ByteArray,
    private val wayClass: ByteArray,
    private val wayLayer: ByteArray,
    private val wayLimits: ByteArray, // 6 byte mỗi đường: như trong tệp
    val pointWay: IntArray,   // đường chứa điểm này
    val latE6: IntArray,
    val lonE6: IntArray,
    private val ownCameras: List<Camera>,
    val turnRules: List<TurnRule>,
    val grounds: List<Ground>,
    private val placeName: IntArray,
    val placeLatE6: IntArray,
    val placeLonE6: IntArray,
    private val lightPoints: Set<Long>, // các điểm của đường có đèn giao thông
) {
    val wayCount get() = wayName.size
    /** Camera của roads.bin, rồi tới camera của gói nạp thêm. */
    @Volatile var cameras: List<Camera> = ownCameras; private set
    /** Biển báo của gói nạp thêm; chưa nạp thì rỗng. */
    @Volatile var signs: List<RoadSign> = emptyList(); private set
    private val wayStart = IntArray(wayName.size + 1).also { s ->
        for (w in pointWay) s[w + 1]++
        for (i in 1 until s.size) s[i] += s[i - 1]
    }
    private val minLat = latE6.minOrNull() ?: 0
    private val minLon = lonE6.minOrNull() ?: 0
    private val rows = ((latE6.maxOrNull() ?: 0) - minLat) / CELL_E6 + 1
    private val cols = ((lonE6.maxOrNull() ?: 0) - minLon) / CELL_E6 + 1
    private val cellStart = IntArray(rows * cols + 1)
    private val cellSegments: IntArray

    init {
        forEachSegmentCell { cell, _ -> cellStart[cell + 1]++ }
        for (i in 1..rows * cols) cellStart[i] += cellStart[i - 1]
        cellSegments = IntArray(cellStart[rows * cols])
        val next = cellStart.copyOf()
        forEachSegmentCell { cell, seg -> cellSegments[next[cell]++] = seg }
    }

    private inline fun forEachSegmentCell(action: (cell: Int, segment: Int) -> Unit) {
        for (i in 0 until latE6.size - 1) {
            if (pointWay[i] != pointWay[i + 1]) continue
            val r0 = (min(latE6[i], latE6[i + 1]) - minLat) / CELL_E6
            val r1 = (max(latE6[i], latE6[i + 1]) - minLat) / CELL_E6
            val c0 = (min(lonE6[i], lonE6[i + 1]) - minLon) / CELL_E6
            val c1 = (max(lonE6[i], lonE6[i + 1]) - minLon) / CELL_E6
            for (r in r0..r1) for (c in c0..c1) action(r * cols + c, i)
        }
    }

    /**
     * Thêm (hoặc với null: gỡ) gói biển báo. Camera của gói chỉ thấy trong ảnh, không rõ có phạt không, nên luôn là
     * chưa chắc, và bỏ nếu chỗ đó app đã có camera. Một biển đứng lẻ không đổi giới hạn của đường: đo trên đường có sẵn số
     * thì phần lớn không khớp, vì biển hay thuộc một làn, nhánh ra hoặc đường bên cạnh. Chỉ [SignPack.limits] mới đổi.
     */
    fun use(pack: SignPack?) {
        val more = pack?.cameras.orEmpty().filter { (lat, lon) ->
            ownCameras.none { c ->
                kotlin.math.abs(c.lat - lat) < 0.001 && Geo.offset(lat, lon, c.lat, c.lon).let { (x, y) -> Geo.hypot(x, y) } < TWIN_M
            }
        }
        cameras = ownCameras + more.mapIndexed { i, (lat, lon) -> Camera(ownCameras.size + i, lat, lon, isSpeed = false, sure = false, name = "") }
        signs = pack?.signs.orEmpty()
        val wanted = pack?.limits.orEmpty().associateBy { listOf(it.firstLatE6, it.firstLonE6, it.lastLatE6, it.lastLonE6, it.points) }
        val starts = wanted.values.mapTo(HashSet()) { key(it.firstLatE6, it.firstLonE6) }
        val found = HashMap<Int, SignLimit>()
        if (starts.isNotEmpty()) for (w in 0 until wayCount) {
            val a = firstPoint(w)
            val b = lastPoint(w)
            if (b < a || key(latE6[a], lonE6[a]) !in starts) continue
            wanted[listOf(latE6[a], lonE6[a], latE6[b], lonE6[b], b - a + 1)]?.let { found[w] = it }
        }
        signLimits = found
    }

    /** Đường có giới hạn lấy từ gói nạp thêm. */
    @Volatile private var signLimits: Map<Int, SignLimit> = emptyMap()
    val signLimitCount get() = signLimits.size

    /** Các điểm (lat, lon) của một đường, theo chiều vẽ. */
    fun path(way: Int): List<Pair<Double, Double>> =
        (wayStart[way] until wayStart[way + 1]).map { latE6[it] / 1e6 to lonE6[it] / 1e6 }

    fun firstPoint(way: Int) = wayStart[way]
    fun lastPoint(way: Int) = wayStart[way + 1] - 1

    fun name(way: Int): String = names[wayName[way]]
    fun isOneway(way: Int) = wayFlags[way].toInt() and 1 != 0
    fun isMinor(way: Int) = wayFlags[way].toInt() and 8 != 0
    /** Đường chỉ dành cho người có việc ở đó; tuyến đường tránh đi xuyên qua. */
    fun isRestricted(way: Int) = wayFlags[way].toInt() and 16 != 0
    fun isRoundabout(way: Int) = wayFlags[way].toInt() and 32 != 0
    fun isAlley(way: Int) = wayFlags[way].toInt() and 64 != 0

    /** Cấp đường, 0 (cao tốc) tới 13 (đường nội bộ); xem CLASSES trong roadsdb.py. */
    fun roadClass(way: Int) = wayClass[way].toInt()
    fun isHighway(way: Int) = roadClass(way) == 0
    fun isLink(way: Int) = roadClass(way).let { it < 10 && it % 2 == 1 }
    fun layer(way: Int) = wayLayer[way].toInt()
    /** Đường có đèn ngay tại điểm này không; toạ độ phải lấy đúng từ [latE6], [lonE6]. */
    fun hasLight(latE6: Int, lonE6: Int) = key(latE6, lonE6) in lightPoints

    /** Mỗi ngã tư có đèn một chỗ (lat, lon), ở giữa các cột đèn. */
    val lights: List<Pair<Double, Double>> by lazy {
        val rest = lightPoints.mapTo(ArrayList()) { (it shr 32).toInt() / 1e6 to it.toInt() / 1e6 }.apply { sortBy { it.first } }
        val used = BooleanArray(rest.size)
        rest.indices.mapNotNull { i ->
            if (used[i]) return@mapNotNull null
            val group = ArrayList<Pair<Double, Double>>()
            var j = i
            while (j < rest.size && rest[j].first - rest[i].first < CROSSING_M / 111_320) {
                val near = Geo.offset(rest[i].first, rest[i].second, rest[j].first, rest[j].second).let { (x, y) -> Geo.hypot(x, y) } <= CROSSING_M
                if (!used[j] && near) { used[j] = true; group.add(rest[j]) }
                j++
            }
            group.sumOf { it.first } / group.size to group.sumOf { it.second } / group.size
        }
    }

    val placeCount get() = placeName.size
    fun placeName(i: Int) = names[placeName[i]]
    fun allows(way: Int, v: Vehicle) = wayFlags[way].toInt() and (if (v == Vehicle.MOTORCYCLE) 2 else 4) == 0

    fun limit(way: Int, v: Vehicle, forward: Boolean): Limit {
        signLimits[way]?.let { if (forward) it.forward else it.backward }
            // Như roadsdb.py: xe máy tối đa 70 nếu không có biển riêng, nên biển trên 70 chỉ dùng cho ô tô.
            ?.takeIf { it > 0 && (v == Vehicle.CAR || it <= MOTORCYCLE_MAX) }?.let { return Limit(it, 2) }
        val moto = if (v == Vehicle.MOTORCYCLE) 1 else 0
        val kmh = wayLimits[way * 6 + moto * 2 + (if (forward) 0 else 1)].toInt() and 0xFF
        return if (kmh == 0) Limit.UNKNOWN else Limit(kmh, wayLimits[way * 6 + 4 + moto].toInt())
    }

    /** Gọi [action] với từng đoạn thẳng trong [radiusM] mét quanh điểm (có thể lặp lại một đoạn). */
    fun forEachNear(lat: Double, lon: Double, radiusM: Double, action: (way: Int, distM: Double, bearing: Double) -> Unit) =
        forEachSegmentNear(lat, lon, radiusM) { i, d, _, bearing -> action(pointWay[i], d, bearing) }

    /** Như trên nhưng cho biết đoạn nào (từ điểm i tới i + 1) và vị trí gần nhất trên đoạn, t từ 0 tới 1. */
    fun forEachSegmentNear(lat: Double, lon: Double, radiusM: Double,
                           action: (i: Int, distM: Double, t: Double, bearing: Double) -> Unit) {
        val kx = M_PER_E6 * cos(lat * PI / 180)
        val latE = lat * 1e6
        val lonE = lon * 1e6
        val r0 = cell(latE - radiusM / M_PER_E6, minLat).coerceAtLeast(0)
        val r1 = cell(latE + radiusM / M_PER_E6, minLat).coerceAtMost(rows - 1)
        val c0 = cell(lonE - radiusM / kx, minLon).coerceAtLeast(0)
        val c1 = cell(lonE + radiusM / kx, minLon).coerceAtMost(cols - 1)
        for (r in r0..r1) for (c in c0..c1) {
            for (k in cellStart[r * cols + c] until cellStart[r * cols + c + 1]) {
                val i = cellSegments[k]
                val ax = (lonE6[i] - lonE) * kx
                val ay = (latE6[i] - latE) * M_PER_E6
                val dx = (lonE6[i + 1] - lonE6[i]) * kx
                val dy = (latE6[i + 1] - latE6[i]) * M_PER_E6
                val len2 = dx * dx + dy * dy
                val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
                val d = Geo.hypot(ax + t * dx, ay + t * dy)
                if (d <= radiusM) action(i, d, t, Geo.bearing(dx, dy))
            }
        }
    }

    /** Gọi [action] với các đoạn trong khung (độ x 1e6); một đoạn dài có thể được gọi nhiều lần. */
    fun forEachSegmentIn(minLatE6: Int, minLonE6: Int, maxLatE6: Int, maxLonE6: Int, action: (i: Int) -> Unit) {
        val r0 = ((minLatE6 - minLat) / CELL_E6).coerceAtLeast(0)
        val r1 = ((maxLatE6 - minLat) / CELL_E6).coerceAtMost(rows - 1)
        val c0 = ((minLonE6 - minLon) / CELL_E6).coerceAtLeast(0)
        val c1 = ((maxLonE6 - minLon) / CELL_E6).coerceAtMost(cols - 1)
        for (r in r0..r1) for (c in c0..c1) {
            for (k in cellStart[r * cols + c] until cellStart[r * cols + c + 1]) action(cellSegments[k])
        }
    }

    private fun cell(e6: Double, origin: Int) = floor((e6 - origin) / CELL_E6).toInt()

    companion object {
        private const val CELL_E6 = 4000 // khoảng 400 m
        private const val M_PER_E6 = 0.11132
        const val VERSION = 2
        private const val MOTORCYCLE_MAX = 70
        private const val TWIN_M = 60.0 // như CAMERA_TWIN_M trong roadsdb.py
        /** Các cột đèn cách nhau chừng này là của cùng một ngã tư. */
        const val CROSSING_M = 50.0

        private fun key(latE6: Int, lonE6: Int) = latE6.toLong() shl 32 or (lonE6.toLong() and 0xFFFFFFFFL)

        fun parse(bytes: ByteArray): RoadData {
            val b = ByteBuffer.wrap(bytes)
            val magic = ByteArray(4).also { b.get(it) }
            require(String(magic, Charsets.US_ASCII) == "GNRD") { "không phải roads.bin" }
            val version = b.short.toInt()
            require(version == VERSION) { "roads.bin phiên bản $version, app cần $VERSION" }
            val note = b.string()
            val names = Array(b.int) { b.string() }
            val n = b.int
            val wayName = IntArray(n)
            val flags = ByteArray(n)
            val limits = ByteArray(n * 6)
            val classes = ByteArray(n)
            val layers = ByteArray(n)
            // Lượt 1: đếm điểm để cấp mảng vừa đủ.
            val start = b.position()
            var total = 0
            for (w in 0 until n) {
                b.position(b.position() + 13)
                val count = b.short.toInt() and 0xFFFF
                total += count
                b.position(b.position() + 8 + (count - 1) * 4)
            }
            b.position(start)
            val pointWay = IntArray(total)
            val lat = IntArray(total)
            val lon = IntArray(total)
            var p = 0
            for (w in 0 until n) {
                wayName[w] = b.int
                flags[w] = b.get()
                layers[w] = b.get()
                classes[w] = b.get()
                b.get(limits, w * 6, 6)
                val count = b.short.toInt() and 0xFFFF
                for (i in 0 until count) {
                    lat[p] = if (i == 0) b.int else lat[p - 1] + b.short
                    lon[p] = if (i == 0) b.int else lon[p - 1] + b.short
                    pointWay[p++] = w
                }
            }
            val cameras = List(b.int) { id ->
                val la = b.int / 1e6
                val lo = b.int / 1e6
                val kind = b.get().toInt() and 0xFF
                Camera(id, la, lo, kind and 1 != 0, kind and 2 == 0, names[b.int],
                    heading = if (kind and 4 != 0) (kind shr 3) * 11.25 else null, isSpot = kind and 12 == 8)
            }
            val rules = List(b.int) {
                val from = b.int
                val la = b.int
                val lo = b.int
                val to = b.int
                val f = b.get().toInt()
                TurnRule(from, la, lo, to, f and 1 != 0, f and 2 != 0, f and 4 != 0)
            }
            val grounds = List(b.int) {
                val water = b.get().toInt() == 0
                val la = IntArray(b.short.toInt() and 0xFFFF)
                val lo = IntArray(la.size)
                for (i in la.indices) {
                    la[i] = b.int
                    lo[i] = b.int
                }
                Ground(water, la, lo)
            }
            val places = b.int
            val pn = IntArray(places)
            val pa = IntArray(places)
            val po = IntArray(places)
            for (i in 0 until places) {
                pn[i] = b.int
                pa[i] = b.int
                po[i] = b.int
            }
            // Tệp dựng từ trước 31/12/2026 chưa có phần đèn.
            val lights = HashSet<Long>()
            if (b.hasRemaining()) repeat(b.int) { lights.add(key(b.int, b.int)) }
            return RoadData(note, names, wayName, flags, classes, layers, limits, pointWay, lat, lon, cameras,
                rules, grounds, pn, pa, po, lights)
        }

        private fun ByteBuffer.string(): String {
            val raw = ByteArray(short.toInt() and 0xFFFF)
            get(raw)
            return String(raw, Charsets.UTF_8)
        }
    }
}

/**
 * Giới hạn tốc độ. confidence: 0 không rõ, 1 mặc định theo Thông tư 38 hoặc chưa chắc đang ở đường nào,
 * 2 theo OSM hoặc theo cặp biển trong gói nạp thêm. Khi chưa chắc: [kmh] là mức thấp để hiện, [warnAbove] là mức cao để cảnh báo.
 */
data class Limit(val kmh: Int, val confidence: Int, val warnAbove: Int = kmh) {
    companion object { val UNKNOWN = Limit(0, 0) }
}

object Geo {
    fun hypot(x: Double, y: Double) = kotlin.math.sqrt(x * x + y * y)

    /** Hướng của vectơ (đông, bắc), độ, 0 = bắc, theo chiều kim đồng hồ. */
    fun bearing(east: Double, north: Double): Double {
        val deg = kotlin.math.atan2(east, north) * 180 / PI
        return if (deg < 0) deg + 360 else deg
    }

    /** Góc lệch nhỏ nhất giữa hai hướng, 0..180. */
    fun angle(a: Double, b: Double): Double {
        val d = kotlin.math.abs(a - b) % 360
        return if (d > 180) 360 - d else d
    }

    /** Vectơ (đông, bắc) tính bằng mét từ điểm 1 tới điểm 2; đủ chính xác trong vài km. */
    fun offset(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Pair<Double, Double> =
        (lon2 - lon1) * 111_320 * cos(lat1 * PI / 180) to (lat2 - lat1) * 111_320
}
