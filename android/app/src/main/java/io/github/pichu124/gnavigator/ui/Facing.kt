package io.github.pichu124.gnavigator.ui

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot

/**
 * Mũi tên chỉ theo hướng đang đi hay hướng máy đang quay. Đang đi thì tin GPS; đứng yên hoặc đi bộ chậm thì hướng GPS
 * không có hoặc quay lung tung, phải dùng la bàn. Vừa chạy xe xong (dừng đèn đỏ) thì giữ hướng xe, vì la bàn cạnh xe hay lệch.
 */
class HeadingRule {
    private var moving = false
    private var fixAt = 0L
    private var rodeAt = -HOLD_MS
    private var x = 0.0
    private var y = 0.0
    private var hasOld = false

    /** Hướng đi theo vị trí mới (mét, giờ [now] ms); null khi chưa đủ nhanh để biết. */
    fun course(px: Double, py: Double, bearing: Double?, speedMps: Double, now: Long): Double? {
        moving = speedMps >= WALK_MPS
        fixAt = now
        // Đã lên xe thì nhích từng chút trong dòng xe vẫn là đang đi xe; đi bộ thì chậm hơn mức này.
        if (speedMps >= RIDE_MPS || speedMps >= CRAWL_MPS && now - rodeAt < HOLD_MS) rodeAt = now
        // Có máy báo tốc độ mà không báo hướng: lấy hướng từ hai vị trí đủ xa nhau.
        val far = hasOld && hypot(px - x, py - y) >= STEP_M
        val own = if (far) (Math.toDegrees(atan2(px - x, y - py)) + 360) % 360 else null
        if (far || !hasOld) {
            x = px
            y = py
            hasOld = true
        }
        return if (moving) bearing ?: own else null
    }

    /** Hướng [compass] nếu lúc này nên theo la bàn, không thì null. */
    fun facing(compass: Double?, now: Long): Double? = when {
        moving && now - fixAt < FRESH_MS -> null
        now - rodeAt < HOLD_MS -> null
        else -> compass
    }

    private companion object {
        const val WALK_MPS = 1.5
        const val RIDE_MPS = 4.0
        const val CRAWL_MPS = 2.2
        const val STEP_M = 8.0
        const val FRESH_MS = 5_000L
        const val HOLD_MS = 60_000L
    }
}

/** Hướng mũi tên đang hiện: quay êm sang hướng máy khi có, rồi êm trở lại hướng xe. */
class Turner {
    var shown = 0.0; private set
    private var apart = false // đang lệch khỏi hướng xe

    /** true: còn đang quay, cần vẽ tiếp. */
    fun step(car: Double, facing: Double?, ms: Double, jump: Boolean = false): Boolean {
        if (facing != null) apart = true
        if (!apart) {
            shown = car
            return false
        }
        val d = Glide.turn(shown, facing ?: car)
        if (jump || abs(d) < 0.5) {
            shown = facing ?: car
            if (facing == null) apart = false
            return false
        }
        shown = (shown + d * (1 - exp(-ms / EASE_MS)) + 360) % 360
        return true
    }

    private companion object { const val EASE_MS = 180.0 }
}
