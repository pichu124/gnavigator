package io.github.pichu124.gnavigator.gmaps

import io.github.pichu124.gnavigator.Protocol

/**
 * Rung trước mỗi lượt rẽ hai lần: báo trước (≤ 300 m) và tại chỗ (≤ 50 m).
 * Nhận thông điệp `g`, trả thông điệp `a` cần gửi, hoặc null.
 */
class TurnAlerts {
    private var step = ""
    private var lastD = Int.MAX_VALUE
    private var stage = 0 // 0 chưa báo, 1 đã báo trước, 2 đã báo tại chỗ

    fun onGuidance(g: Map<String, Any>): Map<String, Any>? {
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
            d <= AT_M -> 2
            d <= BEFORE_M && code != "D" -> 1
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

    private companion object {
        val ALERTED = setOf("L", "R", "U", "O", "D", "?") // "?": mũi tên chưa nhận ra, vẫn phải báo
        const val BEFORE_M = 300
        const val AT_M = 50
        const val NEW_STEP_JUMP_M = 80
    }
}
