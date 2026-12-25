package io.github.pichu124.gnavigator.safety

import io.github.pichu124.gnavigator.Protocol
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Lớp an toàn: từ vị trí GPS suy ra giới hạn tốc độ, đang vượt hay không, camera phía trước,
 * rồi phát thông điệp `s` (trạng thái và vị trí), `a` (rung) và `p` (camera quanh đây) cho đồng hồ.
 * Không cần điểm đến. Không phụ thuộc Android để kiểm thử được bằng cách phát lại chuyến đi.
 */
class SafetyEngine(
    private val data: RoadData,
    vehicle: Vehicle,
    private val emit: (Map<String, Any>) -> Unit,
) {
    private val matcher = RoadMatcher(data, vehicle)

    var limit = Limit.UNKNOWN; private set
    var road = ""; private set
    var over = false; private set
    var speedKmh = 0; private set
    var cameraM = -1; private set
    /** Mét tới camera chưa chắc chắn; chỉ có khi phía trước không có camera nào chắc chắn. */
    var maybeCameraM = -1; private set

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
        if (heading != null && fix.speedMps != null && speed >= MIN_HEADING_MPS) updateLimit(matcher.match(fix, heading), fix.timeMs)
        updateOver(fix.timeMs)
        updateCamera(fix)
        sendState(fix)
        sendCamerasNearby(fix)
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

    private fun updateCamera(fix: Fix) {
        cameraM = -1
        maybeCameraM = -1
        val h = heading ?: return
        val hx = sin(h * PI / 180)
        val hy = cos(h * PI / 180)
        var best: Camera? = null
        var bestAhead = Double.MAX_VALUE
        var maybeAhead = Double.MAX_VALUE
        for (c in data.cameras) {
            val (x, y) = Geo.offset(fix.lat, fix.lon, c.lat, c.lon)
            val ahead = x * hx + y * hy
            val side = abs(x * hy - y * hx)
            if (ahead <= 0 || ahead > CAMERA_AHEAD_M || side > CAMERA_SIDE_M) continue
            if (!c.sure) maybeAhead = minOf(maybeAhead, ahead)
            else if (ahead < bestAhead) {
                best = c
                bestAhead = ahead
            }
        }
        if (best == null && maybeAhead < Double.MAX_VALUE) maybeCameraM = maybeAhead.roundToInt()
        val cam = best ?: return
        cameraM = bestAhead.roundToInt()
        // Camera phạt nguội có ở hầu hết nút lớn: chỉ rung khi đang vượt tốc độ (docs/plan.md).
        if ((cam.isSpeed || over) && cameraM <= CAMERA_ALERT_M &&
            fix.timeMs - (alertedCameras[cam.id] ?: NEVER) > CAMERA_REPEAT_MS
        ) {
            alertedCameras[cam.id] = fix.timeMs
            alert("K")
        }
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
        )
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
        const val CAMERA_ALERT_M = 300
        const val CAMERA_REPEAT_MS = 300_000L
        const val STATE_EVERY_MS = 900L // GPS cho một vị trí mỗi giây, có khi sớm hơn vài chục ms
        const val STILL_M = 4.0
        val URGENT = listOf("lim", "c", "o", "rn")
        const val POINTS_MOVE_M = 500.0
        const val POINTS_RADIUS_M = 2_000.0
        const val POINTS_MAX = 12
    }
}
