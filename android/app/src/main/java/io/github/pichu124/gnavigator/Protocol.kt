package io.github.pichu124.gnavigator

/** Phiên bản giao thức điện thoại–đồng hồ (xem docs/plan.md, mục Giao thức). */
object Protocol {
    const val VERSION = 1

    /** Khoá ngắn của từng loại thông điệp, theo bảng trong spec. */
    val MESSAGE_TYPES: Map<String, String> = linkedMapOf(
        "g" to "dẫn đường",
        "s" to "tốc độ",
        "a" to "cảnh báo",
        "r" to "tuyến",
        "p" to "điểm",
        "l" to "vị trí",
        "m" to "đánh dấu",
        "c" to "lệnh",
        "h" to "giữ kết nối",
    )
}
