package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.Protocol
import io.github.pichu124.gnavigator.safety.Fix
import io.github.pichu124.gnavigator.safety.Geo
import io.github.pichu124.gnavigator.safety.Planned
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * Bám theo tuyến: đang ở mét thứ mấy, bước kế tiếp, còn bao xa, có đi lệch không.
 * [before]: tuyến đang theo dở, khi vừa tìm lại đường; chỗ rẽ trước mặt vẫn là chỗ đó thì giữ số cũ, để đồng hồ không rung lại.
 */
class RouteGuide(val route: Route, before: RouteGuide? = null) {
    var progressM = 0.0; private set
    var offRoute = false; private set
    /** Đã tới nơi: hai vị trí liên tiếp ở cuối tuyến, và chưa đi xa khỏi đó. */
    var arrived = false; private set
    /** Xe đang ở mét [m] của tuyến, cách tuyến [offM] mét. */
    class Spot(val m: Double, val offM: Double)
    /** Chỗ vẽ xe trên tuyến theo vị trí gần nhất; null khi xe ở xa tuyến tới mức không nên kéo về. */
    var spot: Spot? = null; private set
    private val firstStep = RouteIds.take(route.steps.size)
    private val kept = before?.let { old ->
        val was = old.nextStep()
        // Chỉ xét chỗ rẽ đầu tiên, ngay trước mặt: lỡ chỗ rẽ rồi vòng lại thì tới nơi phải rung lần nữa.
        route.steps.firstOrNull { it.code !in QUIET }?.takeIf { it.code == was.code && it.atM <= KEEP_M && apart(it, old, was) <= SAME_PLACE_M }?.let { it to old.number(was) }
    }
    private var misses = 0
    private var passedM = 0.0 // đã đi qua tới mét nào; GPS trôi lùi vài mét thì giữ nguyên

    fun onFix(fix: Fix) {
        val speed = fix.speedMps ?: 0.0
        val tolerance = OFF_ROUTE_M + fix.accuracyM.coerceAtMost(20.0)
        val fromEnd = Geo.offset(route.lat.last(), route.lon.last(), fix.lat, fix.lon).let { (x, y) -> Geo.hypot(x, y) }
        if (arrived && fromEnd > AWAY_M) arrived = false
        // Xe gần như đứng yên thì không thể nhảy cả trăm mét tới trước: GPS lệch sang chiều bên kia của đường đôi thì bỏ qua.
        val near = (if (speed < 2) project(fix, progressM - 30, progressM + 30)?.takeIf { it.second <= tolerance } else null)
            ?: project(fix, progressM - 30, progressM + 200 + speed * 5)
        // Có thể đã đi tắt tới một khúc sau của tuyến.
        val hit = near?.takeIf { it.second <= tolerance }
            // Nơi đến ngay chỗ đang đứng: tuyến ngắn tới mức không có gì để bám.
            ?: (route.lengthM to fromEnd).takeIf { route.lengthM <= ARRIVE_M && fromEnd <= tolerance }
            ?: project(fix, 0.0, route.lengthM)?.takeIf { it.second <= 20 }
        spot = hit?.takeIf { it.second <= SPOT_M }?.let { Spot(it.first, it.second) }
        if (hit == null) {
            // Đứng yên thì GPS có thể trôi; chỉ tính khi đang đi.
            if ((fix.speedMps ?: 0.0) >= 2 && ++misses >= MISSES) offRoute = true
            return
        }
        misses = 0
        offRoute = false
        val leftBefore = route.lengthM - progressM
        progressM = hit.first
        passedM = if (progressM < passedM - BACK_M) progressM else maxOf(passedM, progressM)
        // Một vị trí lạc tới cuối tuyến chưa phải là tới nơi: vị trí trước cũng phải ở gần đó.
        if (route.lengthM - progressM <= ARRIVE_M && leftBefore <= ARRIVE_M + speed * 2) arrived = true
    }

    /** Tuyến phía trước cho phần cảnh báo; null khi đi lệch. [toEnd]: tuyến kết thúc ở nơi đến. */
    fun planned(toEnd: Boolean = true): Planned? =
        if (offRoute) null else Planned(route.lat, route.lon, route.segmentWay, route.metersAt, progressM, toEnd)

    /** Vị trí trên tuyến gần nhất trong khoảng mét cho trước, cùng chiều đi: (mét, khoảng cách). */
    private fun project(fix: Fix, fromM: Double, toM: Double): Pair<Double, Double>? {
        val kx = 111_320 * cos(fix.lat * PI / 180)
        var best: Pair<Double, Double>? = null
        var bestCost = Double.MAX_VALUE
        val first = route.metersAt.binarySearch(fromM).let { if (it < 0) -it - 2 else it - 1 }.coerceAtLeast(0)
        for (i in first until route.size - 1) {
            if (route.metersAt[i] > toM) break
            val ax = (route.lon[i] - fix.lon) * kx
            val ay = (route.lat[i] - fix.lat) * 111_320
            val dx = (route.lon[i + 1] - route.lon[i]) * kx
            val dy = (route.lat[i + 1] - route.lat[i]) * 111_320
            val len2 = dx * dx + dy * dy
            if (len2 == 0.0) continue
            val moving = (fix.speedMps ?: 0.0) >= 2
            if (moving && fix.bearing != null && Geo.angle(fix.bearing, Geo.bearing(dx, dy)) > 100) continue
            val t = (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val d = Geo.hypot(ax + t * dx, ay + t * dy)
            if (d < bestCost) {
                bestCost = d
                best = route.metersAt[i] + t * Geo.hypot(dx, dy) to d
            }
        }
        return best
    }

    fun nextStep(): Step = route.steps.firstOrNull { it.atM > passedM - 5 } ?: route.steps.last()

    fun remainingSeconds(): Double {
        val i = route.metersAt.binarySearch(progressM).let { if (it < 0) -it - 1 else it }.coerceIn(1, route.size - 1)
        val part = (progressM - route.metersAt[i - 1]) / (route.metersAt[i] - route.metersAt[i - 1]).coerceAtLeast(0.01)
        val at = route.secondsAt[i - 1] + (route.secondsAt[i] - route.secondsAt[i - 1]) * part.coerceIn(0.0, 1.0)
        return route.seconds - at
    }

    /** Số của chỗ rẽ gửi sang đồng hồ (khoá `st`). */
    private fun number(step: Step): Int = kept?.takeIf { it.first === step }?.second ?: (firstStep + route.steps.indexOfFirst { it === step })

    private fun apart(step: Step, old: RouteGuide, was: Step): Double {
        val a = route.indexAt(step.atM)
        val b = old.route.indexAt(was.atM)
        return Geo.offset(route.lat[a], route.lon[a], old.route.lat[b], old.route.lon[b]).let { (x, y) -> Geo.hypot(x, y) }
    }

    /** Thông điệp g, cùng dạng với chỉ dẫn đọc từ Google Maps. */
    fun message(nowSecondsOfDay: Int): Map<String, Any> {
        val step = nextStep()
        val left = (route.lengthM - progressM).coerceAtLeast(0.0)
        val seconds = remainingSeconds()
        return mapOf(
            "v" to Protocol.VERSION, "k" to "g", "m" to step.code,
            "d" to if (arrived) -1 else round(step.atM - progressM),
            "n" to step.name + soonAfter(step),
            "st" to number(step),
            "e" to ((nowSecondsOfDay + seconds) / 60).roundToInt() % 1440,
            "rm" to (left / 100).roundToInt() * 100,
            "rs" to (seconds / 60).roundToInt() * 60,
        ) + (step.outDeg?.let { mapOf("ra" to it) } ?: emptyMap())
    }

    /** Chỗ rẽ kế tiếp ở ngay sau chỗ rẽ này thì phải nói trước, vì rẽ xong mới báo là không kịp. */
    private fun soonAfter(step: Step): String {
        if (step.code !in TURNS) return ""
        val next = route.steps.getOrNull(route.steps.indexOf(step) + 1) ?: return ""
        return if (next.atM - step.atM > SOON_M) "" else THEN[next.code]?.let { ", rồi $it" } ?: ""
    }

    private fun round(m: Double): Int {
        val d = m.coerceAtLeast(0.0)
        val step = if (d >= 1000) 100 else if (d >= 300) 50 else 10
        return (d / step).roundToInt() * step
    }

    companion object {
        private const val OFF_ROUTE_M = 30.0
        private const val SPOT_M = 25.0
        private const val MISSES = 4
        private const val ARRIVE_M = 25.0
        private const val AWAY_M = 80.0
        private const val BACK_M = 30.0
        private const val SOON_M = 80.0
        private const val KEEP_M = 300.0
        private const val SAME_PLACE_M = 25.0
        private val QUIET = setOf("S", "M", "C") // không rung
        private val TURNS = setOf("L", "R", "U")
        private val THEN = mapOf("L" to "rẽ trái", "R" to "rẽ phải", "U" to "quay đầu", "O" to "vòng xuyến", "D" to "tới nơi")

        /** Hình tuyến từ mét [fromM] tới [toM] gửi sang đồng hồ, chia khối; xem protocol/messages.md, thông điệp r. */
        fun shapeMessages(route: Route, id: Int, fromM: Double = 0.0, toM: Double = route.lengthM): List<Map<String, Any>> {
            val last = (route.indexAt(toM) + 1).coerceIn(1, route.size - 1)
            val chunks = route.simplified(MAX_POINTS, route.indexAt(fromM).coerceAtMost(last - 1), last).chunked(CHUNK)
            return chunks.mapIndexed { i, points ->
                val q = ArrayList<Int>(points.size * 2)
                for (p in points) {
                    q.add((route.lat[p] * 1e5).roundToInt())
                    q.add((route.lon[p] * 1e5).roundToInt())
                }
                mapOf("v" to Protocol.VERSION, "k" to "r", "id" to id, "i" to i, "of" to chunks.size, "q" to q)
            }
        }

        private const val MAX_POINTS = 240
        private const val CHUNK = 60
    }
}
