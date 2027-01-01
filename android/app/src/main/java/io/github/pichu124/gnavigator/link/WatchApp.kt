package io.github.pichu124.gnavigator.link

/**
 * App trên đồng hồ đang mở hay không, và khi nào thì tự gọi nó mở. Nối Bluetooth chưa nói lên điều gì: chỉ tin khi
 * đồng hồ gửi tin sang, hoặc khi gọi mở mà được trả lời là đang chạy rồi.
 * Không phụ thuộc Android để kiểm thử được bằng JUnit.
 */
class WatchApp(private val now: () -> Long) {
    var open = false; private set
    private var heardAt = NEVER
    private var tripAt: Long? = null
    private var asked = false
    private var leftAt: Long? = null

    /** Đồng hồ vừa gửi gì đó, hoặc trả lời là đang chạy. */
    @Synchronized
    fun heard() {
        open = true
        heardAt = now()
        leftAt = null
        asked = true // tự mở rồi thì thôi gọi
    }

    /** App đồng hồ báo đang thoát. Tin này có thể rớt, và app chỉ bị che thì đồng hồ không báo. */
    @Synchronized
    fun bye() {
        open = false
        heardAt = NEVER
        leftAt = now()
    }

    /** Đã thoát được một lúc mà chưa quay lại; đúng một lần cho mỗi lần thoát. Thoát rồi mở lại ngay thì không tính. */
    @Synchronized
    fun leftForGood(): Boolean {
        if (now() - (leftAt ?: return false) < LEFT_MS) return false
        leftAt = null
        return true
    }

    @Synchronized
    fun tripStarted() {
        if (tripAt != null) return
        tripAt = now()
        asked = now() - heardAt < RECENT_MS
        if (!asked) open = false // app đồng hồ cũ thoát mà không báo
    }

    /** App điện thoại vừa được dựng lại. [guided]: đang giữa chuyến có chỉ đường, đã gọi từ đầu chuyến rồi. */
    @Synchronized
    fun tripResumed(wasOpen: Boolean, guided: Boolean) {
        if (wasOpen) open = true
        if (!guided) return
        tripAt = now()
        asked = true
    }

    @Synchronized
    fun tripEnded() { tripAt = null }

    /** Đồng hồ đang nối: có nên gọi mở app lúc này không. Trả lời có thì coi như đã gọi. */
    @Synchronized
    fun shouldAsk(): Boolean {
        val from = tripAt ?: return false
        if (asked || now() - from > RECENT_MS) return false
        asked = true
        return true
    }

    companion object {
        private const val NEVER = Long.MIN_VALUE / 2
        private const val RECENT_MS = 120_000L
        const val LEFT_MS = 3_000L
    }
}
