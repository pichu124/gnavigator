package io.github.pichu124.gnavigator.gmaps

import io.github.pichu124.gnavigator.Protocol
import kotlin.math.max

/**
 * Rung trước mỗi lượt rẽ hai lần: báo trước (≤ 300 m) và tại chỗ (≤ 50 m); chạy nhanh thì cả hai đều sớm hơn.
 * Nhận thông điệp `g`, trả thông điệp `a` cần gửi, hoặc null.
 */
class TurnAlerts {
    private var step = ""
    private var lastD = Int.MAX_VALUE
    private var stage = 0 // 0 chưa báo, 1 đã báo trước, 2 đã báo tại chỗ

    fun onGuidance(g: Map<String, Any>, speedMps: Double = 0.0): Map<String, Any>? {
        val code = g["m"] as String
        val d = (g["d"] as Int).let { if (it < 0) 0 else it }
        val key = "$code|${g["n"]}"
        // Hai lượt rẽ liên tiếp có thể cùng kiểu và cùng tên đường: khoảng cách tăng vọt là bước mới.
        if (key != step || d > lastD + NEW_STEP_JUMP_M) {
            step = key
            stage = 0
        }
        lastD = d
        if (code !in ALERTED) return null
        val next = when {
            d <= max(AT_M, speedMps * AT_S) -> 2
            d <= max(BEFORE_M, speedMps * BEFORE_S) && code != "D" -> 1
            else -> 0
        }
        if (next <= stage) return null
        stage = next
        return mapOf("v" to Protocol.VERSION, "k" to "a", "p" to code)
    }

    fun reset() {
        step = ""
        stage = 0
        lastD = Int.MAX_VALUE
    }

    companion object {
        /** Những kiểu bước phải báo cho người lái; "?" là mũi tên chưa nhận ra. */
        val ALERTED = setOf("L", "R", "U", "O", "D", "?")
        private const val BEFORE_M = 300.0
        private const val BEFORE_S = 20.0
        private const val AT_M = 50.0
        private const val AT_S = 4.5
        private const val NEW_STEP_JUMP_M = 80
    }
}
