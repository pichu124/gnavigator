package io.github.pichu124.gnavigator.safety

/** Trông chừng một chuyến đi thật, hỏi theo nhịp đều: còn vị trí dùng được không, và xe có bỏ yên quá lâu không. */
class DriveWatch(startMs: Long) {
    private var usableMs = startMs
    private var movedMs = startMs
    private var stood: Fix? = null
    /** Không có vị trí dùng được, tính cả lúc mới bật mà chưa có vị trí nào. */
    var lost = false; private set

    /**
     * true: vừa có lại vị trí. Vị trí theo Wi-Fi đủ chính xác cũng tính, vì phần cảnh báo vẫn dùng được; vị trí cũ mà
     * máy trả dồn sau một quãng ngủ thì không.
     */
    fun onFix(fix: Fix, nowMs: Long): Boolean {
        if (fix.accuracyM > FixMixer.GOOD_M || nowMs - fix.timeMs >= LOST_MS) return false
        usableMs = maxOf(usableMs, fix.timeMs)
        val at = stood
        // GPS trong nhà xe trôi vài chục mét: đi hẳn ra xa mới là đi.
        if (at == null || Geo.offset(at.lat, at.lon, fix.lat, fix.lon).let { (x, y) -> Geo.hypot(x, y) } > MOVED_M) {
            stood = fix
            movedMs = maxOf(movedMs, fix.timeMs)
        }
        return lost.also { lost = false }
    }

    /** Gọi theo nhịp; true: đang mất vị trí. [locationOn]: công tắc Vị trí của máy; tắt thì biết ngay, khỏi đợi. */
    fun tick(nowMs: Long, locationOn: Boolean): Boolean {
        if (!locationOn || nowMs - usableMs >= LOST_MS) lost = true
        return lost
    }

    /** Bỏ quên: lâu không nhúc nhích mà cũng không ai dẫn đường. [guided]: đang có tuyến, hoặc Google Maps đang dẫn. */
    fun forgotten(nowMs: Long, guided: Boolean): Boolean {
        if (guided) movedMs = nowMs
        return nowMs - movedMs >= FORGOTTEN_MS
    }

    companion object {
        const val LOST_MS = 10_000L
        const val FORGOTTEN_MS = 30 * 60_000L
        private const val MOVED_M = 100.0
    }
}

/** Dịch vụ được Android dựng lại sau khi app bị đóng giữa chuyến thì làm gì. Giờ là giờ đồng hồ, vì máy có thể đã khởi động lại. */
object Comeback {
    enum class Do { RESUME, TELL, NOTHING }

    /** [aliveMs]: lần cuối còn ghi là đang chạy, null nếu chuyến đã dừng đàng hoàng. [restarts]: đã dựng lại mấy lần gần đây. */
    fun decide(aliveMs: Long?, nowMs: Long, restarts: Int): Do = when {
        aliveMs == null || nowMs - aliveMs !in 0..TELL_MS -> Do.NOTHING
        nowMs - aliveMs > RESUME_MS || restarts >= MAX_RESTARTS -> Do.TELL
        else -> Do.RESUME
    }

    /** Số lần dựng lại tính tới lần này; chạy yên được một lúc thì đếm lại từ đầu. */
    fun count(before: Int, lastRestartMs: Long, nowMs: Long) = if (nowMs - lastRestartMs in 0..CALM_MS) before + 1 else 1

    const val MAX_RESTARTS = 3
    private const val CALM_MS = 10 * 60_000L
    private const val RESUME_MS = 30 * 60_000L
    private const val TELL_MS = 2 * 60 * 60_000L
}

/**
 * Thông báo dẫn đường của Google Maps mất rồi có lại: chuyến mới, hay chuyến cũ đổi tuyến? Chỉ nhìn được quãng còn lại,
 * nên chỉ nói là chuyến mới khi rõ: chuyến trước đã gần tới nơi, hoặc quãng còn lại tăng quá mức một lần đổi tuyến.
 */
object NewTrip {
    fun isNew(leftBeforeM: Int?, leftNowM: Int?): Boolean {
        if (leftBeforeM == null || leftNowM == null) return false
        return if (leftBeforeM <= ARRIVING_M) leftNowM >= FRESH_M else leftNowM >= leftBeforeM * 2L + DETOUR_M
    }

    private const val ARRIVING_M = 200
    private const val FRESH_M = 1_000
    private const val DETOUR_M = 5_000
}
