package io.github.pichu124.gnavigator.gmaps

import io.github.pichu124.gnavigator.Protocol
import io.github.pichu124.gnavigator.route.RouteIds
import kotlin.math.max

/**
 * Rung trước mỗi lượt rẽ hai lần: báo trước (≤ 300 m) và tại chỗ (≤ 50 m); chạy nhanh thì cả hai đều sớm hơn.
 * Nhận thông điệp `g`, trả thông điệp `a` cần gửi (`t`: 0 báo trước, 1 tại chỗ), hoặc null.
 *
 * `g` của tuyến tự tính có số của chỗ rẽ (`st`) thì tin theo số đó. Google Maps không cho số, nên đoán khi nào là chỗ rẽ mới
 * rồi tự đánh [number].
 */
class TurnAlerts(private val newNumber: () -> Int = RouteIds::next) {
    /** Số của chỗ rẽ đang hướng tới. */
    var number = -1; private set
    private var step = ""
    private var beforeStep = ""
    private var beforeStage = 0
    private var beforeNumber = -1
    private var lastD = Int.MAX_VALUE
    private var stage = 0 // 0 chưa báo, 1 đã báo trước, 2 đã báo tại chỗ

    /** [stopped]: biết chắc xe đang đứng yên. */
    fun onGuidance(g: Map<String, Any>, speedMps: Double = 0.0, stopped: Boolean = false): Map<String, Any>? {
        val code = g["m"] as String
        val d = (g["d"] as Int).let { if (it < 0) 0 else it }
        val given = g["st"] as? Int
        val key = given?.toString() ?: "$code|${g["n"]}"
        // Hai lượt rẽ liên tiếp có thể cùng kiểu và cùng tên đường: khoảng cách tăng vọt là bước mới. Vừa hết chỗ trước thì
        // tăng vài chục mét cũng là vậy; dưới mức đó có thể chỉ là GPS nhiễu lúc dừng sát chỗ rẽ.
        if (key != step || (given == null && (d > lastD + NEW_STEP_JUMP_M || (lastD < DONE_M && d > NEXT_M)))) {
            // Dừng ngay trước chỗ rẽ, GPS nhiễu làm chỉ dẫn nhảy sang bước sau rồi quay lại: vẫn là chỗ rẽ cũ, đừng rung lại.
            val back = key == beforeStep && (given != null || stage < 2 || (stopped && d <= AT_M))
            val was = if (back) beforeStage else 0
            val no = given ?: if (back) beforeNumber else newNumber()
            beforeStep = step
            beforeStage = stage
            beforeNumber = number
            step = key
            stage = was
            number = no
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
        return mapOf("v" to Protocol.VERSION, "k" to "a", "p" to code, "t" to next - 1, "st" to number)
    }

    fun reset() {
        step = ""
        stage = 0
        beforeStep = ""
        beforeStage = 0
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
        private const val DONE_M = 10
        private const val NEXT_M = 40
    }
}
