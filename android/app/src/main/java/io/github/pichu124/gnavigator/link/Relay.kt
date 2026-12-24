package io.github.pichu124.gnavigator.link

/**
 * Chọn thông điệp nào thực sự gửi sang đồng hồ, theo từng loại (khoá `k`).
 *
 * - Bỏ thông điệp giống hệt cái cùng loại vừa gửi, trừ khi đã quá [keepAliveMs].
 * - Mỗi lúc chỉ một thông điệp đang gửi; trong lúc chờ, mỗi loại chỉ giữ cái mới nhất.
 * - Thứ tự ưu tiên: rung, lệnh, dẫn đường, tốc độ, camera quanh đây, hình tuyến. Rung chờ quá lâu thì bỏ.
 *
 * Không phụ thuộc Android để kiểm thử được bằng JUnit.
 */
class Relay(
    private val send: (Map<String, Any>) -> Unit,
    private val now: () -> Long,
    private val keepAliveMs: Long = 10_000,
) {
    private class Item(val msg: Map<String, Any>, val at: Long)

    private val current = HashMap<String, Map<String, Any>>() // trạng thái muốn đồng hồ có
    private val delivered = HashMap<String, Item>()
    private val pending = HashMap<String, Item>()
    private var inFlight: String? = null
    private var passedOver = 0
    private var lastSendAt = Long.MIN_VALUE / 2
    private var lastStateAt = Long.MIN_VALUE / 2 // lần gửi g hoặc s gần nhất
    private val retries = HashMap<String, Int>()

    var offered = 0; private set
    var sent = 0; private set
    var skipped = 0; private set
    var failed = 0; private set

    @Synchronized
    fun offer(msg: Map<String, Any>) {
        val type = msg["k"] as String
        // "Hết dẫn đường" và "dừng chuyến" là hai lệnh khác nhau, không được đè lên nhau.
        // Tuyến gửi thành nhiều khối, khối nào cũng phải tới.
        val kind = when (type) {
            "c" -> "c:${msg["x"]}"
            "r" -> "r:${msg["i"]}"
            else -> type
        }
        offered++
        if (type == "c") {
            // Hết dẫn đường hoặc dừng chuyến: đừng nhắc lại trạng thái cũ.
            if (msg["x"] == "end") {
                forget("g")
                forgetRoute()
            } else {
                forget("s")
                forget("p")
            }
        } else if (kind != "a") {
            if (type == "r" && msg["i"] == 0) forgetRoute() // tuyến mới có thể ít khối hơn tuyến cũ
            current[kind] = msg
            retries.remove(kind)
        }
        val last = delivered[kind]
        if (kind != "a" && type != "c" && last != null && last.msg == msg && now() - last.at < keepAliveMs) {
            skipped++
            pending.remove(kind)
            return
        }
        if (pending.put(kind, Item(msg, now())) != null) skipped++
        // Có máy không gọi lại sau khi gửi; quá hạn thì coi như mất, để không kẹt mãi.
        if (inFlight != null && now() - lastSendAt > STUCK_MS) onComplete(false) else dispatchNext()
    }

    /** Gọi khi lần gửi trước xong (thành công hay lỗi). */
    @Synchronized
    fun onComplete(ok: Boolean) {
        val kind = inFlight ?: return
        inFlight = null
        if (!ok) {
            failed++
            delivered.remove(kind) // lần sau gửi lại dù nội dung giống
        }
        dispatchNext()
    }

    /** Thông điệp này có đang là trạng thái được nhắc lại không. */
    @Synchronized
    fun isCurrent(msg: Map<String, Any>) = current[msg["k"]] == msg

    /**
     * Gọi định kỳ: nhắc lại trạng thái khi im lặng lâu, để đồng hồ biết điện thoại còn sống.
     * Hình tuyến và camera chỉ được phát một lần, nên lần gửi hỏng phải gửi lại ở đây (vài lần rồi thôi).
     */
    @Synchronized
    fun keepAlive() {
        for ((kind, msg) in current) {
            if (kind != "p" && !kind.startsWith("r:")) continue
            val n = retries[kind] ?: 0
            if (kind in delivered || kind in pending || n >= MAX_RETRIES) continue
            retries[kind] = n + 1
            pending[kind] = Item(msg, now())
        }
        dispatchNext()
        val msg = current["g"] ?: current["s"] ?: return
        if (now() - lastStateAt >= keepAliveMs) offer(msg)
    }

    /** Đồng hồ vừa kết nối lại: gửi lại toàn bộ trạng thái. */
    @Synchronized
    fun reset() {
        delivered.clear()
        pending.clear()
        inFlight = null
        retries.clear()
        for ((kind, msg) in current) pending[kind] = Item(msg, now())
        dispatchNext()
    }

    private fun forget(kind: String) {
        current.remove(kind)
        pending.remove(kind)
        delivered.remove(kind)
    }

    private fun forgetRoute() = (current.keys + pending.keys + delivered.keys).filter { it.startsWith("r:") }.forEach(::forget)

    private fun dispatchNext() {
        if (inFlight != null) return
        pending["a"]?.let { if (now() - it.at > ALERT_TTL_MS) pending.remove("a") }
        val kind = next() ?: return
        val msg = pending.remove(kind)!!.msg
        inFlight = kind
        lastSendAt = now()
        if (kind == "g" || kind == "s") lastStateAt = lastSendAt
        delivered[kind] = Item(msg, lastSendAt)
        sent++
        send(msg)
    }

    /**
     * Khi đang chạy, "g" và "s" đổi liên tục và có thể chiếm hết đường truyền; cứ hai lần như vậy thì
     * nhường một lượt cho camera quanh đây hoặc một khối hình tuyến ("r:0", "r:1"…).
     */
    private fun next(): String? {
        val low = if ("p" in pending) "p" else pending.keys.filter { it.startsWith("r:") }.minOrNull()
        val high = ORDER.firstOrNull { it in pending }
        val yields = high == null || (low != null && passedOver >= 2 && (high == "g" || high == "s"))
        if (low != null && yields) {
            passedOver = 0
            return low
        }
        if (low != null) passedOver++
        return high
    }

    private companion object {
        val ORDER = listOf("a", "c:end", "c:stop", "g", "s")
        const val ALERT_TTL_MS = 4_000L
        const val STUCK_MS = 10_000L
        const val MAX_RETRIES = 5
    }
}
