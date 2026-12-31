package io.github.pichu124.gnavigator.safety

import io.github.pichu124.gnavigator.Protocol
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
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
    private val alertedCameras = HashMap<Int, Long>()
    private val spokenCameras = HashMap<Camera, Long>()
    /** Nhận câu cần đọc khi sắp tới camera; khác với rung, câu này không đợi tới lúc chạy quá tốc độ. */
    var speak: ((CameraCall) -> Unit)? = null
    /** Đọc cả camera chưa chắc chắn. */
    var speaksMaybe = true
    private var lastState: Map<String, Any>? = null
    private var lastStateAt = NEVER
    private var pointsAt: Fix? = null
    private var shownAt: Fix? = null

    fun onFix(fix: Fix) {
        if (fix.accuracyM > MAX_ACCURACY_M) return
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
        val m = if (toward != null) matcher.match(fix, toward, planned?.waysNow ?: emptySet()) else null
        if (toward != null) updateLimit(m, fix.timeMs)
        updateOver(fix.timeMs)
        updateCamera(fix, m)
        updateSign(fix, onRoad = planned != null || m != null)
        sendState(fix)
        sendCamerasNearby(fix)
    }

    /** Quá lâu không có vị trí dùng được: xoá số cũ để không màn nào hiện tốc độ, camera như đang còn đúng. */
    fun lostFix(nowMs: Long) {}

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
        var sure: Camera? = null
        var maybe: Camera? = null
        var sureAt = Double.MAX_VALUE
        var maybeAt = Double.MAX_VALUE
        var radar: Camera? = null // chỗ đo tốc độ gần nhất, kể cả khi màn hình đang hiện một camera khác
        var radarAt = Double.MAX_VALUE
        for (c in data.cameras) {
            val (x, y) = Geo.offset(fix.lat, fix.lon, c.lat, c.lon)
            if (abs(x) > within + CAMERA_SIDE_M || abs(y) > within + CAMERA_SIDE_M) continue
            val d = if (route != null || m != null) ahead.distanceTo(c.lat, c.lon, CAMERA_SIDE_M) else straight(x, y, h)
            if (d <= 0 || d > within) continue
            // Camera chỉ nhìn một chiều đường: đi chiều kia thì thôi.
            if (c.heading != null && Geo.angle(if (route != null) ahead.headingAt(d) else h, c.heading) > CAMERA_TURN) continue
            if (c.isSpeed && d < radarAt) {
                radar = c
                radarAt = d
            }
            if (c.sure && d < sureAt) {
                sure = c
                sureAt = d
            } else if (!c.sure && d < maybeAt) {
                maybe = c
                maybeAt = d
            }
        }
        if (sure != null) cameraM = sureAt.roundToInt() else if (maybe != null) {
            maybeCameraM = maybeAt.roundToInt()
            isSpot = maybe.isSpot
        }
        // Camera phạt nguội có ở hầu hết nút lớn: chỉ rung khi đang vượt tốc độ (docs/plan.md).
        // Camera chưa chắc chắn cũng rung như vậy (đợt 2 đã vận hành từ 7/2026), màn hình vẫn vẽ dấu hỏi.
        val near = max(CAMERA_ALERT_M, speed * CAMERA_ALERT_S)
        val shown = sure ?: maybe
        var due = shown != null && over && (if (sure != null) sureAt else maybeAt) <= near && firstTime(shown, fix.timeMs)
        // Chỗ hay phạt chỉ biết theo số km, có thể lệch vài trăm mét: báo ngay khi vừa thấy.
        if (radar != null && radarAt <= (if (radar.isSpot) within else near) && firstTime(radar, fix.timeMs)) due = true
        if (due) alert("K")
        val call = when {
            radar != null && radarAt <= (if (radar.isSpot) within else near) -> radar to radarAt
            sure != null && sureAt <= near -> sure to sureAt
            sure == null && maybe != null && maybeAt <= near -> maybe to maybeAt
            else -> null
        }
        if (call != null) speakOnce(call.first, call.second.roundToInt(), fix.timeMs)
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

    /** Mỗi chỗ đọc một lần: một nút thường có vài camera sát nhau. */
    private fun speakOnce(c: Camera, m: Int, now: Long) {
        val out = speak ?: return
        if (speed < MIN_HEADING_MPS || (!c.sure && !c.isSpot && !speaksMaybe)) return
        spokenCameras.values.removeAll { now - it > CAMERA_REPEAT_MS }
        if (spokenCameras.keys.any { it === c || Geo.offset(it.lat, it.lon, c.lat, c.lon).let { (x, y) -> Geo.hypot(x, y) } < SAME_CAMERA_M }) return
        spokenCameras[c] = now
        out(CameraCall(c, m, if (over) limit.kmh else 0))
    }

    private fun firstTime(c: Camera, now: Long): Boolean {
        if (now - (alertedCameras[c.id] ?: NEVER) <= CAMERA_REPEAT_MS) return false
        alertedCameras[c.id] = now
        return true
    }

    /** Không rõ đang ở đường nào: coi như đường thẳng theo hướng đi. */
    private fun straight(x: Double, y: Double, heading: Double): Double {
        val hx = sin(heading * PI / 180)
        val hy = cos(heading * PI / 180)
        return if (abs(x * hy - y * hx) > CAMERA_SIDE_M) -1.0 else x * hx + y * hy
    }

    private fun sendState(fix: Fix) {
        val now = fix.timeMs
        // Đứng yên thì GPS vẫn xê dịch vài mét: giữ chỗ cũ để khỏi gửi đi gửi lại.
        val at = shownAt?.takeIf { distance(it, fix) < STILL_M } ?: fix
        shownAt = at
        val cam = rounded(cameraM)
        val maybe = rounded(maybeCameraM)
        val msg = mapOf<String, Any>(
            "v" to Protocol.VERSION, "k" to "s", "lim" to limit.kmh, "c" to limit.confidence,
            "o" to over, "cam" to cam, "cu" to maybe, "kmh" to speedKmh, "rn" to road,
            "y" to (at.lat * 1e5).roundToInt(), "x" to (at.lon * 1e5).roundToInt(), "h" to (heading?.roundToInt() ?: -1),
        ) + (if (isSpot) mapOf("cs" to true) else emptyMap())
        val last = lastState
        if (msg == last) return
        val urgent = last == null || URGENT.any { last[it] != msg[it] } || (last["cam"] == -1) != (cam == -1) ||
            (last["cu"] == -1) != (maybe == -1)
        if (!urgent && now - lastStateAt < STATE_EVERY_MS) return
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
     * Camera quanh đây cho trang bản đồ; gửi lại khi đã đi đủ xa. Bản đồ của đồng hồ chỉ có một kiểu ghim
     * nên không gửi camera chưa chắc chắn, để không nhầm với camera thật.
     */
    private fun sendCamerasNearby(fix: Fix) {
        val at = pointsAt
        if (at != null && distance(at, fix) < POINTS_MOVE_M) return
        pointsAt = fix
        val near = data.cameras.filter { it.sure }
            .map { c -> c to Geo.offset(fix.lat, fix.lon, c.lat, c.lon).let { (x, y) -> Geo.hypot(x, y) } }
            .filter { it.second <= POINTS_RADIUS_M }
            .sortedBy { it.second }
            .take(POINTS_MAX)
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
        const val MIN_HEADING_MPS = 2.0
        const val KEEP_LIMIT_MS = 8_000L
        const val OVER_BY_KMH = 5
        const val OVER_FOR_MS = 2_000L
        const val OVER_REPEAT_MS = 15_000L
        const val CAMERA_AHEAD_M = 500.0
        const val CAMERA_SIDE_M = 40.0
        const val CAMERA_AHEAD_S = 20.0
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
        const val POINTS_MOVE_M = 500.0
        const val POINTS_RADIUS_M = 2_000.0
        const val POINTS_MAX = 12
    }
}
