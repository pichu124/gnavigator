package io.github.pichu124.gnavigator.gmaps

import io.github.pichu124.gnavigator.Protocol
import io.github.pichu124.gnavigator.route.RouteIds
import kotlin.math.max
import kotlin.math.min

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
    private var nearest = Int.MAX_VALUE // tới gần chỗ rẽ này nhất là còn mấy mét
    private var approach: Double? = null // hướng xe lúc đang tới chỗ rẽ
    private var turnedTo: Double? = null // như trên, suy ra từ chỗ rẽ ngay trước
    private var stage = 0 // 0 chưa báo, 1 đã báo trước, 2 đã báo tại chỗ

    /** [stopped]: biết chắc xe đang đứng yên. [heading]: hướng xe đang chạy, null nếu chưa rõ. */
    fun onGuidance(g: Map<String, Any>, speedMps: Double = 0.0, stopped: Boolean = false, heading: Double? = null): Map<String, Any>? {
        val code = g["m"] as String
        val d = (g["d"] as Int).let { if (it < 0) 0 else it }
        val given = g["st"] as? Int
        val key = given?.toString() ?: "$code|${g["n"]}"
        // Hai lượt rẽ liên tiếp có thể cùng kiểu và cùng tên đường: khoảng cách tăng vọt là bước mới. Vừa hết chỗ trước thì
        // tăng vài chục mét cũng là vậy; dưới mức đó có thể chỉ là GPS nhiễu lúc dừng sát chỗ rẽ.
        val again = given == null && key == step && turned(code, d, heading)
        if (key != step || (given == null && (d > lastD + NEW_STEP_JUMP_M || (lastD < DONE_M && d > NEXT_M) || again))) {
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
            nearest = Int.MAX_VALUE
            // Mới quay được một phần: phần còn lại vẫn là của chỗ trước, nên tính từ hướng sau khi rẽ xong.
            turnedTo = approach?.takeIf { again && d <= NEXT_M }?.let { (it + if (code == "R") 90 else 270) % 360 }
            approach = turnedTo ?: heading
        }
        lastD = d
        nearest = min(nearest, d)
        if ((nearest > CLOSE_M && turnedTo == null) || approach == null) approach = heading ?: approach
        if (code !in ALERTED) return null
        // Đứng đèn đỏ, GPS nhiễu: chỉ dẫn có thể nhảy sang chỗ rẽ sau dù chưa qua chỗ này. Xe chạy rồi mới rung.
        if (stopped && code != "D") return null
        val next = when {
            d <= max(AT_M, speedMps * AT_S) -> 2
            d <= max(BEFORE_M, speedMps * BEFORE_S) && code != "D" -> 1
            else -> 0
        }
        if (next <= stage) return null
        stage = next
        return mapOf("v" to Protocol.VERSION, "k" to "a", "p" to code, "t" to next - 1, "st" to number)
    }

    /** Số mét tăng lại sau khi xe đã quay đúng kiểu rẽ này: đã qua chỗ trước, đây là chỗ rẽ thứ hai cùng kiểu, cùng tên ở ngay sau. */
    private fun turned(code: String, d: Int, heading: Double?): Boolean {
        val from = approach ?: return false
        if (heading == null || nearest > CLOSE_M || d < nearest + AGAIN_M) return false
        val turn = ((heading - from) % 360 + 540) % 360 - 180 // dương là bên phải
        return when (code) {
            "R" -> turn in TURNED..150.0
            "L" -> turn in -150.0..-TURNED
            else -> false
        }
    }

    fun reset() {
        nearest = Int.MAX_VALUE
        approach = null
        turnedTo = null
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
        private const val CLOSE_M = 25
        private const val AGAIN_M = 10
        private const val TURNED = 25.0
    }
}
