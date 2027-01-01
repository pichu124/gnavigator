package io.github.pichu124.gnavigator.safety

import io.github.pichu124.gnavigator.Protocol
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

data class SignAhead(val sign: RoadSign, val m: Int)

/**
 * Lớp an toàn: từ vị trí GPS suy ra giới hạn tốc độ, đang vượt hay không, camera phía trước,
 * rồi phát thông điệp `s` (trạng thái và vị trí), `a` (rung) và `p` (camera quanh đây) cho đồng hồ.
 * Không cần điểm đến. Không phụ thuộc Android để kiểm thử được bằng cách phát lại chuyến đi.
 */
class SafetyEngine(
    private val data: RoadData,
    val vehicle: Vehicle,
    private val emit: (Map<String, Any>) -> Unit,
) {
    private val matcher = RoadMatcher(data, vehicle)
    private val ahead = RoadAhead(data, vehicle)

    var limit = Limit.UNKNOWN; private set
    var road = ""; private set
    var over = false; private set
    var speedKmh = 0; private set
    var cameraM = -1; private set
    /** Mét tới camera chưa chắc chắn; chỉ có khi phía trước không có camera nào chắc chắn. */
    var maybeCameraM = -1; private set
    /** Thứ ở [maybeCameraM] là chỗ hay phạt tốc độ, không phải camera. */
    var isSpot = false; private set

    /** Các biển báo sắp tới, gần trước; chỉ có khi đã nạp gói biển báo. Chỉ hiện trên điện thoại, không rung. */
    var signs: List<SignAhead> = emptyList(); private set
    /** Biển vừa đi qua của mỗi loại: biển cùng loại đứng ngay sau nó coi như đã báo. */
    private val passed = ArrayList<RoadSign>()

    /** Tuyến đang theo, nếu đang dẫn đường và xe không đi lệch: camera và tên đường được tìm dọc theo nó. */
    var planned: Planned? = null

    /** Hướng đang đi (độ, 0 = bắc); đứng yên thì giữ hướng cũ. */
    var heading: Double? = null; private set
    private var speed = 0.0
    private var speedAt = NEVER
    private var candidate = Limit.UNKNOWN
    private var candidateCount = 0
    private var lastKnownAt = 0L
    private var overSince = -1L
    private var lastOverAlert = NEVER
    /** Đường nhận ra lần gần nhất lúc còn chạy, để đứng đèn đỏ vẫn biết đang ở đường nào. */
    private var lastMatch: Match? = null
    /** Đang không có vị trí dùng được, xem [lostFix]. */
    private var lost = false
    // Nhớ theo chỗ chứ không theo số thứ tự: gói biển thay giữa chuyến thì số thứ tự đổi nghĩa.
    private val alertedCameras = HashMap<Camera, Long>()
    private val spokenCameras = HashMap<Camera, Long>()
    /** Nhận câu cần đọc khi sắp tới camera; khác với rung, câu này không đợi tới lúc chạy quá tốc độ. */
    var speak: ((CameraCall) -> Unit)? = null
    /** Đọc cả camera chưa chắc chắn. */
    var speaksMaybe = true
    private var lastState: Map<String, Any>? = null
    private var lastStateAt = NEVER
    private var movedAt = NEVER
    private var pointsAt: Fix? = null
    private var points: Set<Camera> = emptySet() // những camera đã gửi lần gần nhất
    /** Gửi một tin sang đồng hồ mất bao lâu. */
    var linkMs: () -> Long = { 0 }
    private var shownAt: Fix? = null

    fun onFix(fix: Fix) {
        if (fix.accuracyM > MAX_ACCURACY_M) return
        lost = false
        // Vị trí theo Wi-Fi (lúc GPS mất trong hầm) không kèm tốc độ: giữ tốc độ vừa biết một lúc, đừng hiện 0 km/h.
        if (fix.speedMps != null || fix.timeMs - speedAt > SPEED_HOLD_MS) {
            speed = fix.speedMps ?: 0.0
            speedAt = fix.timeMs
        }
        speedKmh = (speed * 3.6).roundToInt()
        // Đứng yên thì hướng GPS quay lung tung; giữ hướng cũ.
        if (speed >= MIN_HEADING_MPS && fix.bearing != null) heading = fix.bearing
        // Vị trí không kèm tốc độ lệch cả chục mét: đủ để đo tới camera, không đủ để đổi sang đường khác.
        val moving = heading != null && fix.speedMps != null && speed >= MIN_HEADING_MPS
        // Chưa chạy hẳn (mới bấm Bắt đầu, đang kẹt xe) mà có tuyến thì lấy hướng của tuyến, để đã thấy giới hạn tốc độ.
        val toward = if (moving) heading else if (fix.speedMps != null) planned?.bearing else null
        val seen = if (toward != null) matcher.match(fix, toward, planned?.waysNow ?: emptySet()) else null
        if (toward != null) updateLimit(seen, fix.timeMs)
        // Đứng yên mà bỏ con đường đang đi thì camera, biển phía trước biến mất, camera phố khác lại hiện lên.
        val m = if (toward == null && fix.speedMps != null) lastMatch?.let { matcher.stay(it, fix) } else seen
        if (fix.speedMps != null) lastMatch = m
        updateOver(fix.timeMs)
        updateCamera(fix, m)
        updateSign(fix, onRoad = planned != null || m != null)
        sendState(fix)
        sendCamerasNearby(fix)
    }

    /** Quá lâu không có vị trí dùng được: xoá số cũ để không màn nào hiện tốc độ, camera như đang còn đúng. */
    fun lostFix(nowMs: Long) {
        lost = true
        speed = 0.0
        speedAt = NEVER
        speedKmh = 0
        over = false
        overSince = -1
        limit = Limit.UNKNOWN
        candidate = Limit.UNKNOWN
        candidateCount = 0
        cameraM = -1
        maybeCameraM = -1
        isSpot = false
        signs = emptyList()
        lastMatch = null // có lại vị trí thì xe đã ở chỗ khác
        sendState(shownAt, nowMs)
    }

    private fun updateLimit(m: Match?, now: Long) {
        if (m != null) road = m.road
        val seen = m?.limit ?: Limit.UNKNOWN
        if (seen == candidate) candidateCount++ else {
            candidate = seen
            candidateCount = 1
        }
        if (seen.kmh > 0) {
            // Hai lần liền nhau mới đổi biển, để không chớp khi qua nút giao.
            if (seen == limit || candidateCount >= 2) {
                limit = seen
                lastKnownAt = now
            }
        } else if (now - lastKnownAt > KEEP_LIMIT_MS) {
            limit = Limit.UNKNOWN
        }
    }

    private fun updateOver(now: Long) {
        val l = limit.warnAbove
        if (l == 0 || speedKmh <= l) {
            over = false
            overSince = -1
            return
        }
        if (speedKmh >= l + OVER_BY_KMH) {
            if (overSince < 0) overSince = now
            if (now - overSince >= OVER_FOR_MS) over = true
        } else if (!over) {
            overSince = -1
        }
        if (over && now - lastOverAlert >= OVER_REPEAT_MS) {
            lastOverAlert = now
            alert("V")
        }
    }

    /** Đang chạy càng nhanh thì tìm càng xa và báo càng sớm. */
    private fun updateCamera(fix: Fix, m: Match?) {
        cameraM = -1
        maybeCameraM = -1
        isSpot = false
        val h = heading ?: return
        val within = max(CAMERA_AHEAD_M, speed * CAMERA_AHEAD_S)
        val route = planned
        if (route != null) ahead.follow(route, fix.lat, fix.lon, within)
        else if (m != null) ahead.follow(m, fix.lat, fix.lon, within) else ahead.clear()
        val onRoad = route != null || m != null
        val found = ArrayList<Pair<Camera, Double>>()
        for (c in data.cameras) {
            if (abs(c.lat - fix.lat) * 111_320 > within + CAMERA_SIDE_M) continue // gần cả nước bị loại ngay ở đây
            val (x, y) = Geo.offset(fix.lat, fix.lon, c.lat, c.lon)
            if (abs(x) > within + CAMERA_SIDE_M) continue
            val d = if (onRoad) ahead.distanceTo(c.lat, c.lon, CAMERA_SIDE_M) else straight(x, y, h)
            if (d <= 0 || d > within) continue
            // Camera chỉ nhìn một chiều đường: đi chiều kia thì thôi.
            if (c.heading != null && Geo.angle(if (onRoad) ahead.headingAt(d) else h, c.heading) > CAMERA_TURN) continue
            if (onRoad && ofOtherRoad(c, ahead.sideM, ahead.headingAt(d))) continue
            found.add(c to d)
        }
        found.sortBy { it.second }
        val shown = found.firstOrNull { it.first.sure } ?: found.firstOrNull()
        if (shown != null) {
            if (shown.first.sure) cameraM = shown.second.roundToInt() else maybeCameraM = shown.second.roundToInt()
            isSpot = !shown.first.sure && shown.first.isSpot
        }
        // Chưa chạy thì chưa rung, chưa đọc: để dành tới lúc chạy, kẻo lần tới gần thật lại im.
        // Mất tốc độ (chỉ còn vị trí theo Wi-Fi) khi vừa đang chạy thì vẫn rung.
        val moving = speed >= MIN_HEADING_MPS
        if (moving) movedAt = fix.timeMs else if (fix.speedMps != null || fix.timeMs - movedAt > MOVED_HOLD_MS) return
        // Camera phạt nguội có ở hầu hết nút lớn: chỉ rung khi đang vượt tốc độ (docs/plan.md).
        // Camera chưa chắc chắn cũng rung như vậy (đợt 2 đã vận hành từ 7/2026), màn hình vẫn vẽ dấu hỏi.
        val near = max(CAMERA_ALERT_M, speed * CAMERA_ALERT_S)
        // Chỗ hay phạt chỉ biết theo số km, có thể lệch vài trăm mét: báo ngay khi vừa thấy.
        val close = found.filter { (c, d) -> d <= if (c.isSpot) within else near }
        var due = false
        for (f in close) if ((f.first.isSpeed || (over && f === shown)) && firstTime(alertedCameras, f.first, fix.timeMs)) due = true
        if (due) alert("K")
        // Mỗi lần một câu, gần trước; cái đã đọc hoặc đang tắt đọc thì nhường cái sau.
        if (moving) close.any { (c, d) -> speakOnce(c, d.roundToInt(), fix.timeMs) }
    }

    /**
     * Camera cách đường mình khá xa mà gần hẳn một đường khác chạy song song cùng chiều (cao tốc cạnh đường gom) là của
     * đường đó. Trong [CAMERA_OURS_M] mét thì luôn coi là của mình, vì toạ độ camera và đường đều lệch. Đường trên cao,
     * hầm không giành: camera ở nút dưới đất hay nằm ngay dưới cầu vượt. Camera đèn đỏ ở nút giao là của cả nút.
     * Máy đo tốc độ ghi đúng trên tim đường cao tốc là của cao tốc, nên đường nhánh, lối chui sát bên cũng không nhận.
     */
    private fun ofOtherRoad(c: Camera, sideM: Double, heading: Double): Boolean {
        if (c.isSpeed && sideM > HIGHWAY_CAMERA_SIDE_M && onHighway(c)) return true
        if (sideM <= CAMERA_OURS_M || (!c.isSpeed && atJunction(c, heading))) return false
        var other = false
        data.forEachNear(c.lat, c.lon, sideM - CAMERA_NEARER_M) { way, _, b ->
            val turn = Geo.angle(b, heading).let { if (data.isOneway(way)) it else minOf(it, 180 - it) }
            if (turn <= CAMERA_PARALLEL && data.layer(way) == 0 && !data.isMinor(way) && !data.isAlley(way)) other = true
        }
        return other
    }

    private fun onHighway(c: Camera): Boolean {
        var on = false
        data.forEachNear(c.lat, c.lon, HIGHWAY_CAMERA_ON_M) { way, _, _ -> if (data.isHighway(way)) on = true }
        return on
    }

    /** Có đường khác cắt ngang [heading] ngay chỗ camera. */
    private fun atJunction(c: Camera, heading: Double): Boolean {
        var cross = false
        data.forEachNear(c.lat, c.lon, CAMERA_SIDE_M) { way, _, b ->
            val turn = Geo.angle(b, heading).let { minOf(it, 180 - it) }
            if (turn >= CROSSING && data.layer(way) == 0 && !data.isLink(way) && !data.isMinor(way) && !data.isAlley(way)) cross = true
        }
        return cross
    }

    /** Gọi sau [updateCamera], vì dùng chung con đường phía trước. Không rõ đang ở đường nào thì không báo. */
    private fun updateSign(fix: Fix, onRoad: Boolean) {
        signs = emptyList()
        if (heading == null || !onRoad) return
        val within = max(SIGN_AHEAD_M, speed * SIGN_AHEAD_S).coerceAtMost(CAMERA_AHEAD_M)
        val reach = (within + SIGN_SIDE_M) / 111_320
        val found = ArrayList<Pair<RoadSign, Double>>()
        for (s in data.signs) {
            if (abs(s.lat - fix.lat) > reach || abs(s.lon - fix.lon) > reach * 1.2 || !s.appliesTo(vehicle)) continue
            val d = ahead.distanceTo(s.lat, s.lon, SIGN_SIDE_M)
            if (d <= 0 || d > within || Geo.angle(ahead.headingAt(d), s.travel) > SIGN_TURN) continue
            if (nearerToOtherRoad(s, ahead.sideM) || (planned != null && notOurTurn(s, d))) continue
            found.add(s to d)
        }
        found.sortBy { it.second }
        val shown = ArrayList<SignAhead>()
        for ((s, d) in found) {
            // Hai bên đường, hoặc mấy cột ở cùng một nút, thường có cùng một biển: báo một lần.
            if (shown.any { it.sign.sameAs(s) && it.sign.metersTo(s) < SAME_SIGN_M }) continue
            val before = passed.firstOrNull { it.sameAs(s) }
            if (before != null && before !== s && before.metersTo(s) < SAME_SIGN_M) continue
            if (d <= max(SIGN_PASSING_M, speed * 1.5)) {
                passed.remove(before)
                passed.add(s)
            }
            shown.add(SignAhead(s, d.roundToInt()))
        }
        signs = shown.take(SIGNS_SHOWN)
    }

    /** Biển sát hẳn một đường khác cùng chiều (đường gom, đường bên cạnh) là của đường đó. */
    private fun nearerToOtherRoad(s: RoadSign, sideM: Double): Boolean {
        if (sideM <= OTHER_ROAD_M) return false
        var other = false
        data.forEachNear(s.lat, s.lon, sideM - OTHER_ROAD_M) { way, _, b ->
            val turn = Geo.angle(b, s.travel).let { if (data.isOneway(way)) it else minOf(it, 180 - it) }
            if (turn <= SIGN_TURN && !data.isMinor(way)) other = true
        }
        return other
    }

    /** Biển cấm rẽ hướng mà tuyến không rẽ. */
    private fun notOurTurn(s: RoadSign, d: Double): Boolean {
        val bans = s.kind.bans
        return bans.isNotEmpty() && ahead.turn((d - TURN_BEFORE_M).coerceAtLeast(0.0), d + TURN_AFTER_M).none { it in bans }
    }

    private fun speakOnce(c: Camera, m: Int, now: Long): Boolean {
        val out = speak ?: return false
        if ((!c.sure && !c.isSpot && !speaksMaybe) || !firstTime(spokenCameras, c, now)) return false
        out(CameraCall(c, m, over, if (limit.kmh == limit.warnAbove) limit.kmh else 0))
        return true
    }

    /**
     * Mỗi chỗ báo một lần: một nút thường có vài camera sát nhau. Riêng máy đo tốc độ đứng cạnh camera phạt nguội đã báo
     * thì vẫn báo, vì là chuyện khác.
     */
    private fun firstTime(told: HashMap<Camera, Long>, c: Camera, now: Long): Boolean {
        told.values.removeAll { now - it > CAMERA_REPEAT_MS }
        val known = told.keys.any {
            (it.isSpeed || !c.isSpeed) && Geo.offset(it.lat, it.lon, c.lat, c.lon).let { (x, y) -> Geo.hypot(x, y) } < SAME_CAMERA_M
        }
        if (!known) told[c] = now
        return !known
    }

    /** Không rõ đang ở đường nào: coi như đường thẳng theo hướng đi. */
    private fun straight(x: Double, y: Double, heading: Double): Double {
        val hx = sin(heading * PI / 180)
        val hy = cos(heading * PI / 180)
        return if (abs(x * hy - y * hx) > CAMERA_SIDE_M) -1.0 else x * hx + y * hy
    }

    private fun sendState(fix: Fix) {
        // Đứng yên thì GPS vẫn xê dịch vài mét: giữ chỗ cũ để khỏi gửi đi gửi lại.
        val at = shownAt?.takeIf { distance(it, fix) < STILL_M } ?: fix
        shownAt = at
        sendState(at, fix.timeMs)
    }

    /** [at] null: từ đầu chuyến chưa có vị trí nào. */
    private fun sendState(at: Fix?, now: Long) {
        val cam = rounded(cameraM)
        val maybe = rounded(maybeCameraM)
        val msg = mapOf<String, Any>(
            "v" to Protocol.VERSION, "k" to "s", "lim" to limit.kmh, "c" to limit.confidence,
            "o" to over, "cam" to cam, "cu" to maybe, "kmh" to (if (lost) -1 else speedKmh), "rn" to road,
            "h" to (heading?.let { it.roundToInt() % 360 } ?: -1),
        ) + (if (at != null) mapOf("y" to (at.lat * 1e5).roundToInt(), "x" to (at.lon * 1e5).roundToInt()) else emptyMap()) + (if (isSpot) mapOf("cs" to true) else emptyMap())
        val last = lastState
        if (msg == last) return
        val urgent = last == null || URGENT.any { last[it] != msg[it] } || (last["cam"] == -1) != (cam == -1) ||
            (last["cu"] == -1) != (maybe == -1)
        if (!urgent && !lost && now - lastStateAt < STATE_EVERY_MS) return
        lastState = msg
        lastStateAt = now
        emit(msg)
    }

    private fun rounded(m: Int) = when {
        m < 0 -> -1
        m > 100 -> m / 50 * 50
        else -> m / 10 * 10
    }

    /**
     * Camera quanh đây cho trang bản đồ, gần quãng xe sắp đi trước. Gửi lại khi sắp tới camera mà đồng hồ chưa có: đường
     * truyền chậm thì phải gửi từ sớm. Bản đồ của đồng hồ chỉ có một kiểu ghim nên không gửi camera chưa chắc chắn, để
     * không nhầm với camera thật.
     */
    private fun sendCamerasNearby(fix: Fix) {
        val at = pointsAt
        val moved = if (at == null) Double.MAX_VALUE else distance(at, fix)
        if (moved < POINTS_MOVE_M) return
        val run = if (heading == null) 0.0 else min(speed * linkMs() / 1000 * POINTS_TURNS, POINTS_RADIUS_M)
        val h = Math.toRadians(heading ?: 0.0)
        val near = data.cameras.filter { it.sure }
            .map { c ->
                val (x, y) = Geo.offset(fix.lat, fix.lon, c.lat, c.lon)
                val along = (x * sin(h) + y * cos(h)).coerceIn(0.0, run)
                c to Geo.hypot(x - along * sin(h), y - along * cos(h))
            }
            .filter { it.second <= POINTS_RADIUS_M }
            .sortedBy { it.second }
            .take(POINTS_MAX)
        if (moved < POINTS_FAR_M && near.none { (c, m) -> m <= POINTS_SOON_M && c !in points }) return
        val now = near.mapTo(HashSet()) { it.first }
        if (at != null && now == points) return
        pointsAt = fix
        points = now
        val q = ArrayList<Int>()
        for ((c, _) in near) {
            q.add((c.lat * 1e5).roundToInt())
            q.add((c.lon * 1e5).roundToInt())
        }
        emit(mapOf("v" to Protocol.VERSION, "k" to "p", "q" to q))
    }

    private fun distance(a: Fix, b: Fix) = Geo.offset(a.lat, a.lon, b.lat, b.lon).let { (x, y) -> Geo.hypot(x, y) }

    private fun alert(pattern: String) = emit(mapOf("v" to Protocol.VERSION, "k" to "a", "p" to pattern))

    private companion object {
        const val NEVER = Long.MIN_VALUE / 2
        const val MAX_ACCURACY_M = 35.0
        const val SPEED_HOLD_MS = 10_000L
        private const val MOVED_HOLD_MS = 120_000L
        const val MIN_HEADING_MPS = 2.0
        const val KEEP_LIMIT_MS = 8_000L
        const val OVER_BY_KMH = 5
        const val OVER_FOR_MS = 2_000L
        const val OVER_REPEAT_MS = 15_000L
        const val CAMERA_AHEAD_M = 500.0
        const val CAMERA_SIDE_M = 40.0
        const val CAMERA_AHEAD_S = 20.0
        // Chọn theo số đo trên roads.bin, lấy tên đường ghi trong tên camera làm chuẩn: bỏ nhầm 8 trong 1.815 cặp camera và đường.
        const val CAMERA_OURS_M = 25.0
        const val CAMERA_NEARER_M = 20.0
        const val CAMERA_PARALLEL = 25.0
        const val CROSSING = 50.0
        const val HIGHWAY_CAMERA_ON_M = 3.0
        const val HIGHWAY_CAMERA_SIDE_M = 12.0
        const val CAMERA_TURN = 60.0
        const val CAMERA_ALERT_M = 300.0
        const val CAMERA_ALERT_S = 15.0
        const val SIGN_AHEAD_M = 250.0
        const val SIGN_AHEAD_S = 15.0
        const val SIGN_SIDE_M = 25.0
        const val SIGN_TURN = 45.0
        const val SIGNS_SHOWN = 2
        const val SIGN_PASSING_M = 15.0
        const val SAME_SIGN_M = 80.0
        const val OTHER_ROAD_M = 8.0
        const val TURN_BEFORE_M = 10.0
        const val TURN_AFTER_M = 60.0
        const val SAME_CAMERA_M = 80.0
        const val CAMERA_REPEAT_MS = 300_000L
        const val STATE_EVERY_MS = 900L // GPS cho một vị trí mỗi giây, có khi sớm hơn vài chục ms
        const val STILL_M = 4.0
        val URGENT = listOf("lim", "c", "o", "rn")
        const val POINTS_MOVE_M = 250.0 // chưa đi được chừng này thì đừng gửi lại, để dành lượt cho bản đồ
        const val POINTS_FAR_M = 1_000.0 // nhìn rộng thì thấy cả camera ở xa
        const val POINTS_SOON_M = 700.0
        const val POINTS_TURNS = 8 // từ lúc phát tới lúc sang tới nơi thường mất bằng chừng mấy tin
        const val POINTS_RADIUS_M = 2_000.0
        const val POINTS_MAX = 24
    }
}
