package io.github.pichu124.gnavigator.ui

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow

/** Các con số khi bản đồ bám theo xe. */
object FollowRule {
    /** Nên thấy trước xe bao nhiêu mét. [turnM]: còn bao xa tới chỗ rẽ; null khi không có. */
    fun aheadM(speedKmh: Double, turnM: Int?): Double {
        val cruise = (speedKmh / 3.6 * AHEAD_S).coerceIn(MIN_CRUISE_M, MAX_CRUISE_M)
        return if (turnM == null) cruise else minOf(cruise, maxOf(TURN_M, turnM * 1.3))
    }

    /** Đi dần từ [from] tới [to] theo tỉ lệ, sau [ms] nữa. */
    fun approach(from: Double, to: Double, ms: Double): Double {
        val next = from * (to / from).pow(1 - exp(-ms / EASE_MS))
        return if (abs(next / to - 1) < 0.005) to else next
    }

    /** Phần của quãng còn thiếu vẫn chưa đi hết sau [ms]. */
    fun left(ms: Double) = exp(-ms / (EASE_MS / 3))

    /** Bề rộng đường xanh (dp), kể cả viền, khi mỗi dp là [mPerDp] mét. */
    fun routeDp(mPerDp: Double): Float = (13 * (1.1 / mPerDp).pow(0.45)).coerceIn(9.0, 22.0).toFloat()

    const val STALE_MS = 6_000L
    const val RETURN_MS = 10_000L
    private const val AHEAD_S = 32
    private const val MIN_CRUISE_M = 400.0
    private const val MAX_CRUISE_M = 1_200.0
    private const val TURN_M = 240.0
    private const val EASE_MS = 600.0
}
