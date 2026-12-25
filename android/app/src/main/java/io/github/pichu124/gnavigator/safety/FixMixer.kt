package io.github.pichu124.gnavigator.safety

/**
 * Chọn giữa GPS và vị trí tổng hợp của máy ("fused"), mỗi nguồn khoảng một giây một lần.
 *
 * GPS tốt luôn được dùng. Nguồn tổng hợp chỉ lấp chỗ GPS im hoặc sai số lớn (trong hầm, dưới đường trên cao), vì mỗi
 * máy làm một kiểu: có máy chỉ trả vị trí thô theo Wi-Fi, vài chục giây một lần. Khi cả hai đều kém thì theo nguồn
 * chính xác hơn, để bản đồ không nhảy qua lại giữa hai chỗ. Đồng thời đếm để biết chuyến đi có nhận đủ vị trí
 * không, tính theo lúc nhận được: máy cho app ngủ rồi trả dồn một lượt thì vẫn thấy là đã im lâu. Không giữ lại
 * toạ độ nào.
 */
class FixMixer(startMs: Long) {
    var gps = 0; private set
    var other = 0; private set
    private var goodGpsMs = NEVER
    /** Vị trí tốt gần nhất đã dùng, từ nguồn nào cũng được. */
    private var goodMs = NEVER
    private var lastMs = NEVER
    private var lastFromGps = true
    private var lastAccuracyM = 0.0
    private var heardMs = startMs
    private var longestMs = 0L
    private var latestMs = 0L

    /** true: dùng vị trí này. [nowMs]: lúc nhận được, cùng đồng hồ với [Fix.timeMs]. */
    fun accept(fix: Fix, fromGps: Boolean, nowMs: Long): Boolean {
        if (!better(fix, fromGps)) return false
        val t = fix.timeMs
        if (fix.accuracyM <= GOOD_M) goodMs = t
        lastMs = maxOf(lastMs, t)
        lastFromGps = fromGps
        lastAccuracyM = fix.accuracyM
        longestMs = silence(nowMs)
        latestMs = maxOf(latestMs, nowMs - t)
        heardMs = maxOf(heardMs, nowMs)
        if (fromGps) gps++ else other++
        return true
    }

    private fun better(fix: Fix, fromGps: Boolean): Boolean {
        val t = fix.timeMs
        if (fix.accuracyM <= GOOD_M) {
            if (fromGps) goodGpsMs = maxOf(goodGpsMs, t) else if (t - goodGpsMs < GPS_FRESH_MS) return false
            // Chỉ so với vị trí tốt trước đó: vị trí tốt được thay vị trí kém của cùng một giây.
            return t > goodMs
        }
        if (t <= lastMs || !fromGps && lastMs != NEVER && fix.accuracyM > ROUGH_M) return false
        return fromGps == lastFromGps || t - lastMs >= HOLD_MS || fix.accuracyM < lastAccuracyM
    }

    /** Quãng dài nhất không nhận được vị trí nào, tính cả từ lúc bật và tới [nowMs]. */
    fun silence(nowMs: Long) = maxOf(longestMs, nowMs - heardMs)

    fun summary(nowMs: Long) =
        "GPS $gps lần, nguồn khác $other lần, lâu nhất ${silence(nowMs) / 1000} giây không có vị trí, đến trễ nhất ${latestMs / 1000} giây"

    companion object {
        /** GPS tốt mới có trong chừng này thì chưa cần nguồn khác. */
        const val GPS_FRESH_MS = 2_000L
        /** Nguồn kia im chừng này thì vị trí kém hơn cũng dùng. */
        const val HOLD_MS = 5_000L
        /** Sai số tới mức này thì phần cảnh báo và phần vẽ góc rẽ còn dùng được. */
        const val GOOD_M = 35.0
        /** Vị trí theo Wi-Fi thô hơn mức này chỉ dùng khi chưa biết đang ở đâu. */
        const val ROUGH_M = 50.0
        private const val NEVER = Long.MIN_VALUE / 2
    }
}
