package io.github.pichu124.gnavigator.ui

import io.github.pichu124.gnavigator.route.RouteGuide
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * Chỗ mũi tên đang hiện trên bản đồ. GPS chỉ báo mỗi giây một lần, nên ở giữa mũi tên trượt đều:
 * trên tuyến thì trượt dọc theo tuyến (không cắt góc, không nhảy theo sai số GPS), ngoài tuyến thì trượt thẳng.
 * Thời gian lấy từ ngoài vào để kiểm thử được.
 */
class Glide {
    var x = 0.0; private set
    var y = 0.0; private set
    var heading = 0.0; private set
    /** Xe đã đi tới mét nào của tuyến; phần trước đó không vẽ nữa. */
    var cutM = 0.0; private set
    var ready = false; private set

    private var track: Track? = null
    private var onTrack = false
    private var m0 = 0.0
    private var m1 = 0.0
    private var x0 = 0.0
    private var y0 = 0.0
    private var h0 = 0.0
    private var x1 = 0.0
    private var y1 = 0.0
    private var h1 = 0.0
    private var offX = 0.0
    private var offY = 0.0
    private var offH = 0.0
    private var startMs = 0L
    private var lengthMs = 0L
    private var aimedAt = -1L

    fun isOn(t: Track) = t === track

    /** Vị trí mới từ GPS. [spot]: chỗ tương ứng trên [on]; null khi không đi trên tuyến. [jump]: tới luôn, không trượt. */
    fun aim(px: Double, py: Double, bearing: Double?, speedMps: Double, on: Track?, spot: RouteGuide.Spot?, now: Long, jump: Boolean = false) {
        step(now)
        val gapMs = if (aimedAt < 0) FIRST_MS else (now - aimedAt).coerceIn(MIN_MS, MAX_MS)
        aimedAt = now
        startMs = now
        lengthMs = min((gapMs * STRETCH).toLong(), MAX_MS)
        if (on !== track) {
            track = on
            onTrack = false
            cutM = 0.0
        }
        val wasOn = onTrack
        onTrack = on != null && spot != null
        if (on != null && spot != null) {
            // Vị trí GPS là của lúc này nhưng trượt tới nơi mất một nhịp: ngắm tới chỗ xe sẽ tới sau nhịp đó.
            val ahead = if (spot.offM <= CLOSE_M) min(speedMps * gapMs / 1000, MAX_AHEAD_M) else 0.0
            m1 = min(spot.m + ahead, on.lengthM)
            m0 = if (wasOn) cutM else spot.m
            if (wasOn && m1 < m0 && m0 - m1 < BACK_M) m1 = m0
        } else {
            x0 = x
            y0 = y
            h0 = heading
            x1 = px
            y1 = py
            h1 = bearing ?: heading
        }
        val (tx, ty) = if (onTrack) on!!.at(m1) else px to py
        if (!ready || jump || hypot(tx - x, ty - y) > JUMP_M) {
            ready = true
            lengthMs = 0
            offX = 0.0
            offY = 0.0
            offH = 0.0
        } else if (onTrack) {
            // Đang ở ngoài tuyến thì nhập vào dần, không giật.
            val (sx, sy) = on!!.at(m0)
            offX = x - sx
            offY = y - sy
            offH = turn(on.heading(m0), heading)
        }
        // Đứng yên thì không phải vẽ lại liên tục.
        if (hypot(tx - x, ty - y) < 0.1 && hypot(offX, offY) < 0.1 && abs(offH) < 0.5 &&
            (onTrack || abs(turn(h0, h1)) < 0.5)) lengthMs = 0
        step(now)
    }

    /** Tính chỗ đứng lúc [now]; true: còn đang trượt, cần vẽ tiếp. */
    fun step(now: Long): Boolean {
        if (!ready) return false
        val t = if (lengthMs <= 0) 1.0 else ((now - startMs).toDouble() / lengthMs).coerceIn(0.0, 1.0)
        val tr = track
        if (onTrack && tr != null) {
            val left = if (lengthMs <= 0) 0.0 else 1 - ((now - startMs).toDouble() / min(lengthMs, JOIN_MS)).coerceIn(0.0, 1.0)
            cutM = m0 + (m1 - m0) * t
            val (sx, sy) = tr.at(cutM)
            x = sx + offX * left
            y = sy + offY * left
            heading = (tr.heading(cutM) + offH * left + 360) % 360
        } else {
            x = x0 + (x1 - x0) * t
            y = y0 + (y1 - y0) * t
            heading = (h0 + turn(h0, h1) * t + 360) % 360
        }
        return t < 1
    }

    companion object {
        /** Quay từ hướng [a] sang [b] theo chiều ngắn hơn, độ. */
        fun turn(a: Double, b: Double) = ((b - a) % 360 + 540) % 360 - 180

        private const val FIRST_MS = 1_000L
        private const val MIN_MS = 200L
        private const val MAX_MS = 2_000L
        /** Trượt lâu hơn nhịp GPS một chút để không bao giờ đi rồi khựng. */
        private const val STRETCH = 1.1
        private const val JOIN_MS = 600L
        private const val JUMP_M = 200.0
        private const val BACK_M = 15.0
        private const val CLOSE_M = 10.0
        private const val MAX_AHEAD_M = 40.0
    }
}
