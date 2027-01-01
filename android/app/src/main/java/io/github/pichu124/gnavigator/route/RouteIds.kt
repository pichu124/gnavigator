package io.github.pichu124.gnavigator.route

import java.util.concurrent.atomic.AtomicInteger

/**
 * Số hiệu cho hình tuyến và cho từng chỗ rẽ gửi sang đồng hồ. Đồng hồ ghép các khối cùng số hiệu, nên số không được lặp lại giữa các chuyến
 * hay sau khi app chạy lại: bắt đầu từ số giây lúc app chạy, mà tính trung bình không ai dùng quá một số mỗi giây.
 * Số có dấu 32 bit của đồng hồ đủ tới năm 2088.
 */
internal object RouteIds {
    private const val START_S = 1_577_836_800L // 1/1/2020
    private val last = AtomicInteger((System.currentTimeMillis() / 1000 - START_S).coerceIn(1, 2_000_000_000).toInt())
    fun next() = last.incrementAndGet()
    /** Lấy liền [n] số, trả về số đầu. */
    fun take(n: Int) = last.getAndAdd(n) + 1
}
