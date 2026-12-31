package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.Protocol
import io.github.pichu124.gnavigator.safety.Fix
import io.github.pichu124.gnavigator.safety.Geo
import io.github.pichu124.gnavigator.safety.Match
import io.github.pichu124.gnavigator.safety.Planned
import io.github.pichu124.gnavigator.safety.RoadMatcher
import io.github.pichu124.gnavigator.safety.Vehicle

/**
 * Khi Google Maps dẫn đường: tự vẽ đường xanh qua góc rẽ sắp tới lên bản đồ của đồng hồ.
 *
 * Google chỉ cho biết phía rẽ, khoảng cách và tên phố, không cho hình tuyến, nên [CornerFinder] tìm góc đó
 * trên bản đồ trong máy. Chỉ vẽ khi hai lần tìm liền nhau ra cùng một góc; không chắc thì không vẽ.
 * Không phụ thuộc Android để kiểm thử được bằng cách phát lại chuyến đi.
 */
class GoogleLine(
    graph: RoadGraph,
    vehicle: Vehicle,
    private val emit: (Map<String, Any>) -> Unit,
    private val count: (Event) -> Unit = {},
) {
    /** Để tự chấm điểm sau mỗi chuyến; chỉ là số đếm. */
    enum class Event(val label: String) {
        SEEN("chỗ rẽ trái, phải"), DRAWN("đã vẽ"), PASSED("đi đúng đường đã vẽ"), LEFT("đi khác đường đã vẽ")
    }

    private val data = graph.data
    private val finder = CornerFinder(graph, vehicle)
    private val matcher = RoadMatcher(data, vehicle)

    private var fix: Fix? = null
    private var heading: Double? = null
    private var match: Match? = null

    private var step = ""
    private var stepM = 0
    private var stepAt: Fix? = null      // ở đâu khi Google chuyển sang bước này
    private var lastTry: Fix? = null
    private var lastCorner: CornerFinder.Corner? = null
    private var seen = false

    private var drawn: CornerFinder.Corner? = null
    private var drawnStep = ""
    private var passed = false
    private var guide: RouteGuide? = null
    private var id = FIRST_ID

    /** Đường đang vẽ, nếu có. */
    val route: Route? get() = guide?.route
    val spot: RouteGuide.Spot? get() = guide?.spot
    /** Khúc đường qua góc rẽ sắp tới, cho phần cảnh báo; null khi chưa vẽ gì. */
    val planned: Planned? get() = guide?.planned(toEnd = false)

    fun onFix(f: Fix) {
        if (f.accuracyM > MAX_ACCURACY_M) return
        if ((f.speedMps ?: 0.0) >= MIN_HEADING_MPS && f.bearing != null) heading = f.bearing
        val h = heading ?: return
        fix = f
        match = matcher.match(f, h)
        val g = guide ?: return
        g.onFix(f)
        val r = g.route
        val cornerM = r.steps[0].atM
        val pastM = g.progressM - cornerM
        val newRoadM = r.lengthM - cornerM // ngõ cụt có thể ngắn hơn quãng định vẽ
        val m = match
        if (!passed && m != null && pastM > minOf(PASSED_M, newRoadM / 2) && (r.indexAt(cornerM + 0.1) until r.size - 1).any { r.segmentWay[it] == m.way }) {
            passed = true
            count(Event.PASSED)
        }
        if (g.offRoute || pastM > minOf(PAST_M, newRoadM * 0.8)) clear()
    }

    /** [code]: trường m của thông điệp g; [distanceM]: null khi Google không ghi khoảng cách (đang tới nơi). */
    fun onGuidance(code: String, distanceM: Int?, names: Set<String>, nowMs: Long) {
        val key = "$code|$names"
        val d = distanceM ?: 0
        if (key != step || d > stepM + NEW_STEP_JUMP_M) {
            step = key
            stepAt = fix
            seen = false
            lastTry = null
            lastCorner = null
            // Còn xa mới tới góc đã vẽ mà Google đã đổi chỉ dẫn: có đường khác, đường vẽ không còn đúng.
            if (guide?.let { it.progressM < it.route.steps[0].atM - CHANGED_M } == true) clear(counted = false)
        }
        stepM = d
        if (distanceM == null || d > AHEAD_M || (code != "L" && code != "R")) return
        val f = fix ?: return
        val m = match ?: return
        if (!seen) {
            seen = true
            count(Event.SEEN)
        }
        if (nowMs - f.timeMs > MAX_AGE_MS) return
        // Đã vào phố đó rồi mà Google chưa kịp sang bước mới: nhánh rẽ kế tiếp không phải góc này.
        if (d < LATE_M && (names.isEmpty() || CornerFinder.key(m.road) in names)) return
        // Google chuyển bước ngay khi xe còn trong ngã tư cũ: đợi rẽ xong rồi mới tìm góc kế tiếp.
        val g = guide
        // Rẽ xong mà Google chưa kịp sang bước mới: đừng tìm thêm một góc nữa cho bước cũ.
        if (g != null && (drawnStep == step) == (g.progressM > g.route.steps[0].atM + SETTLE_M)) return
        if (near(stepAt, f, SETTLE_M) || near(lastTry, f, MOVE_M)) return
        lastTry = f
        val from = CornerFinder.Start(m.segment, m.forward, toEnd(m))
        val corner = finder.find(from, code == "R", d.toDouble(), names)
        val before = lastCorner
        lastCorner = corner
        if (corner == null || before == null || !finder.same(before, corner)) return
        if (drawnStep == step && drawn?.let { finder.same(it, corner) } == true) return
        if (drawnStep != step) count(Event.DRAWN)
        drawn = corner
        drawnStep = step
        passed = false
        val line = finder.line(from, corner, AFTER_M, names)
        guide = RouteGuide(line).also { it.onFix(f) }
        RouteGuide.shapeMessages(line, ++id).forEach(emit)
    }

    /** Google đang tìm lại đường, hoặc đã đi qua góc: xoá đường đang vẽ. [counted]: false khi bấm Dừng giữa chừng. */
    fun clear(counted: Boolean = true) {
        val had = guide != null
        if (had && counted && !passed) count(Event.LEFT)
        dropLine()
        if (had) emit(mapOf("v" to Protocol.VERSION, "k" to "r", "id" to ++id, "i" to 0, "of" to 1, "q" to emptyList<Int>()))
    }

    /** Hết dẫn đường, hoặc app tự dẫn: đồng hồ đã được báo bằng thông điệp khác, chỉ cần quên. */
    fun forget() {
        dropLine()
        step = ""
    }

    private fun dropLine() {
        guide = null
        drawn = null
        drawnStep = ""
        lastTry = null
        lastCorner = null
    }

    private fun toEnd(m: Match): Double {
        val a = m.segment
        val length = Geo.offset(data.latE6[a] / 1e6, data.lonE6[a] / 1e6, data.latE6[a + 1] / 1e6, data.lonE6[a + 1] / 1e6)
            .let { (x, y) -> Geo.hypot(x, y) }
        return length * if (m.forward) 1 - m.t else m.t
    }

    private fun near(a: Fix?, b: Fix, m: Double) =
        a != null && Geo.offset(a.lat, a.lon, b.lat, b.lon).let { (x, y) -> Geo.hypot(x, y) } < m

    private companion object {
        const val FIRST_ID = 100_000 // không trùng số hiệu tuyến của NavSession
        const val MAX_ACCURACY_M = 35.0
        const val MIN_HEADING_MPS = 2.0
        const val MAX_AGE_MS = 3_000L
        const val NEW_STEP_JUMP_M = 80
        const val AHEAD_M = 300
        const val AFTER_M = 300.0
        const val SETTLE_M = 15.0
        const val MOVE_M = 8.0
        const val CHANGED_M = 50.0
        const val LATE_M = 30
        const val PASSED_M = 40.0
        const val PAST_M = 100.0
    }
}
