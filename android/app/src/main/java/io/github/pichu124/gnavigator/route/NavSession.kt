package io.github.pichu124.gnavigator.route

import io.github.pichu124.gnavigator.Protocol
import io.github.pichu124.gnavigator.gmaps.TurnAlerts
import io.github.pichu124.gnavigator.safety.Fix
import io.github.pichu124.gnavigator.safety.Geo

/**
 * Một chuyến dẫn đường theo tuyến tự tính: phát g (chỉ dẫn), a (rung trước lượt rẽ), r (hình tuyến),
 * và xin tính lại tuyến khi đi lệch. Không phụ thuộc Android để kiểm thử được.
 */
class NavSession(
    private val emit: (Map<String, Any>) -> Unit,
    private val secondsOfDay: () -> Int,
    private val requestRoute: (Fix) -> Unit,
) {
    var guide: RouteGuide? = null; private set
    var rerouting = false; private set
    var finished = false; private set
    /** Đang đi lệch tuyến và chưa có tuyến mới. Đã tới nơi rồi tìm chỗ đỗ thì không tính. */
    val lost get() = guide?.let { it.offRoute && !it.arrived } == true
    private var lostTold = false
    private val alerts = TurnAlerts()
    private var routeId = 0
    private var shapeFrom = 0.0
    private var shapeTo = 0.0
    private var last: Map<String, Any>? = null
    private var lastAt = NEVER
    private var askedAt = NEVER
    private var arrivedAt = -1L

    /** Nhận tuyến mới (lúc đầu hoặc sau khi tính lại); null: không tìm được, giữ tuyến cũ và sẽ thử lại. */
    fun setRoute(route: Route?) {
        rerouting = false
        if (route == null || finished) return
        guide = RouteGuide(route)
        lostTold = false
        arrivedAt = -1
        alerts.reset()
        last = null
        send(0, 0.0, force = true)
        sendShape(guide!!)
    }

    /**
     * Đồng hồ chỉ nhận được ít điểm, nên tuyến dài gửi từng khúc: đường xanh vẫn bám sát mặt đường
     * thay vì cắt góc. Khúc sau gửi trước khi đi hết khúc này.
     */
    private fun sendShape(g: RouteGuide) {
        routeId++
        shapeFrom = (g.progressM - SHAPE_BEHIND_M).coerceAtLeast(0.0)
        shapeTo = (g.progressM + SHAPE_AHEAD_M).coerceAtMost(g.route.lengthM)
        RouteGuide.shapeMessages(g.route, routeId, shapeFrom, shapeTo).forEach(emit)
    }

    fun onFix(fix: Fix) {
        val g = guide ?: return
        if (finished || fix.accuracyM > MAX_ACCURACY_M) return
        g.onFix(fix)
        if (g.arrived) {
            if (arrivedAt < 0) arrivedAt = fix.timeMs
            if (fix.timeMs - arrivedAt >= END_AFTER_MS) return stop()
        } else {
            arrivedAt = -1
            if (g.offRoute) tellLost()
            if (g.offRoute && !rerouting && fix.timeMs - askedAt >= REROUTE_EVERY_MS) {
                rerouting = true
                askedAt = fix.timeMs
                requestRoute(fix)
            }
        }
        if (g.offRoute) return
        lostTold = false
        send(fix.timeMs, fix.speedMps ?: 0.0, force = false)
        val runningOut = shapeTo < g.route.lengthM && g.progressM > shapeTo - SHAPE_REFILL_M
        if (runningOut || g.progressM < shapeFrom) sendShape(g)
    }

    /**
     * Mũi tên và số mét cũ giờ là sai, nên thay bằng "?" một lần rồi giữ yên tới khi có tuyến mới hoặc xe về lại tuyến cũ.
     * Không qua [alerts]: dấu "?" này không phải một chỗ rẽ. Giờ đến và quãng còn lại gửi -1 để đồng hồ thôi hiện số cũ.
     */
    private fun tellLost() {
        if (lostTold) return
        lostTold = true
        val msg = mapOf("v" to Protocol.VERSION, "k" to "g", "m" to "?", "d" to -1, "n" to "Đang tìm lại đường", "e" to -1, "rm" to -1)
        last = msg
        emit(msg)
    }

    private fun send(now: Long, speedMps: Double, force: Boolean) {
        val msg = guide!!.message(secondsOfDay())
        alerts.onGuidance(msg, speedMps)?.let(emit)
        val old = last
        if (msg == old) return
        val urgent = old == null || old["m"] != msg["m"] || old["n"] != msg["n"] || (msg["d"] as Int) <= 100
        if (!force && !urgent && now - lastAt < EVERY_MS) return
        last = msg
        lastAt = now
        emit(msg)
    }

    fun stop() {
        if (finished) return
        finished = true
        emit(mapOf("v" to Protocol.VERSION, "k" to "c", "x" to "end"))
    }

    companion object {
        private const val NEVER = Long.MIN_VALUE / 2
        private const val MAX_ACCURACY_M = 50.0
        private const val END_AFTER_MS = 15_000L
        private const val REROUTE_EVERY_MS = 10_000L
        private const val EVERY_MS = 2_000L
        private const val SHAPE_BEHIND_M = 500.0
        private const val SHAPE_AHEAD_M = 20_000.0
        private const val SHAPE_REFILL_M = 5_000.0

        /** Chuyến chạy giả dọc theo tuyến, mỗi giây một vị trí, để xem thử khi ngồi ở nhà. */
        fun simulate(route: Route, startMs: Long, kmh: Double): List<Fix> {
            val step = kmh / 3.6
            val out = ArrayList<Fix>()
            var i = 0
            var done = 0.0
            while (done < route.lengthM) {
                while (i < route.size - 2 && route.metersAt[i + 1] <= done) i++
                val len = route.metersAt[i + 1] - route.metersAt[i]
                val t = if (len == 0.0) 0.0 else (done - route.metersAt[i]) / len
                val (x, y) = Geo.offset(route.lat[i], route.lon[i], route.lat[i + 1], route.lon[i + 1])
                out.add(Fix(route.lat[i] + (route.lat[i + 1] - route.lat[i]) * t, route.lon[i] + (route.lon[i + 1] - route.lon[i]) * t,
                    startMs + out.size * 1000L, step, Geo.bearing(x, y), 5.0))
                done += step
            }
            return out
        }
    }
}
