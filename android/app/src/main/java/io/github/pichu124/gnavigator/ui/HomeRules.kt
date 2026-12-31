package io.github.pichu124.gnavigator.ui

/** Các luật nhỏ của màn hình chính, tách ra để kiểm thử được. */
object HomeRules {
    /**
     * Có tính lại tuyến đang xem không. [movedM]: xe đã rời chỗ tính tuyến bao xa; [oldStart]: lúc tính chỉ có vị trí cũ;
     * [sinceMs]: từ lần tính trước. So với chỗ xe lúc tính, không so với đầu tuyến: đỗ trong sân xa đường thì hai chỗ
     * luôn cách nhau, sẽ tính lại mãi.
     */
    fun planAgain(movedM: Double, oldStart: Boolean, sinceMs: Long, accuracyM: Double) =
        strayed(movedM) && accuracyM <= PLAN_ACCURACY_M && (oldStart || sinceMs >= PLAN_EVERY_MS)

    fun strayed(movedM: Double) = movedM > STRAY_M

    /** Nhấn giữ bản đồ có chọn nơi đến không: xe đang chạy mà đang cảnh báo hoặc theo Google Maps thì coi là lỡ tay. */
    fun mayPick(busy: Boolean, speedMps: Double) = !busy || speedMps < MOVING_MPS

    /** Android không hiện hộp hỏi quyền nữa (đã từ chối hai lần): trả lời "không" ngay lập tức. Lúc đó phải mở trang quyền. */
    fun notAsked(granted: Boolean, mayAskAgain: Boolean, tookMs: Long) = !granted && !mayAskAgain && tookMs < NOT_ASKED_MS

    /** Vì sao không có tuyến; [why]: tên trong Navigator.PlanFailure, null khi chưa rõ. */
    fun noRoute(why: String?) = when (why) {
        "OUTSIDE" -> "Không tìm được tuyến: chỗ này ngoài vùng bản đồ. App chỉ có đường ở miền Bắc."
        "ISLAND" -> "Không có đường bộ nối tới nơi này, có thể phải đi phà. Hãy chọn bến phà làm nơi đến."
        "LOAD_FAILED" -> NO_MAP
        "NONE_FOUND" -> "Không tìm được tuyến tới nơi này. Thử đổi loại xe, hoặc nhấn giữ chọn một chỗ gần đó trên đường."
        else -> "Không tìm được tuyến. App chỉ có đường ở miền Bắc."
    }

    const val NO_MAP = "Không mở được dữ liệu bản đồ. Máy có thể đang hết bộ nhớ, hãy tắt bớt app rồi thử lại."

    /** Xe còn cách nơi đến chừng này thì coi là đã tới, khi chuyến tự hết lúc app ở phía sau. */
    const val ARRIVED_M = 150.0
    private const val STRAY_M = 100.0
    private const val PLAN_ACCURACY_M = 50.0
    private const val PLAN_EVERY_MS = 15_000L
    private const val MOVING_MPS = 1.5
    private const val NOT_ASKED_MS = 400L
}
