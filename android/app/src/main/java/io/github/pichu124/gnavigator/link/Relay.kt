package io.github.pichu124.gnavigator.link

/**
 * Chọn thông điệp nào thực sự gửi sang đồng hồ.
 *
 * - Bỏ thông điệp giống hệt cái vừa gửi, trừ khi đã quá [keepAliveMs] (để đồng hồ biết điện thoại còn sống).
 * - Mỗi lúc chỉ một thông điệp đang gửi; trong lúc chờ, chỉ giữ thông điệp mới nhất (cái cũ đã lỗi thời).
 *
 * Không phụ thuộc Android để kiểm thử được bằng JUnit.
 */
class Relay(
    private val send: (Map<String, Any>) -> Unit,
    private val now: () -> Long,
    private val keepAliveMs: Long = 10_000,
) {
    private var lastSent: Map<String, Any>? = null
    private var lastSentAt = Long.MIN_VALUE / 2
    private var inFlight = false
    private var pending: Map<String, Any>? = null

    var offered = 0; private set
    var sent = 0; private set
    var skipped = 0; private set
    var failed = 0; private set

    @Synchronized
    fun offer(msg: Map<String, Any>) {
        offered++
        if (msg == lastSent && now() - lastSentAt < keepAliveMs) {
            skipped++
            return
        }
        if (inFlight) {
            if (pending != null) skipped++
            pending = msg
            return
        }
        dispatch(msg)
    }

    /** Gọi khi lần gửi trước xong (thành công hay lỗi). */
    @Synchronized
    fun onComplete(ok: Boolean) {
        inFlight = false
        if (!ok) {
            failed++
            lastSent = null // lần sau gửi lại dù nội dung giống
        }
        val next = pending ?: return
        pending = null
        dispatch(next)
    }

    /** Thông điệp gửi gần nhất và đã bao lâu (ms); dùng để nhắc lại khi Google Maps im lặng. */
    @Synchronized
    fun lastSentMessage(): Map<String, Any>? = lastSent

    @Synchronized
    fun sinceLastSendMs(): Long = now() - lastSentAt

    /** Quên thông điệp đã gửi, ví dụ khi đồng hồ vừa kết nối lại. */
    @Synchronized
    fun reset() {
        lastSent = null
        inFlight = false
        pending = null
    }

    private fun dispatch(msg: Map<String, Any>) {
        inFlight = true
        lastSent = msg
        lastSentAt = now()
        sent++
        send(msg)
    }
}
