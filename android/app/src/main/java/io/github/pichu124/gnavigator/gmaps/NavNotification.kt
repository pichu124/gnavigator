package io.github.pichu124.gnavigator.gmaps

/**
 * Đọc thông báo dẫn đường của Google Maps.
 *
 * Viết theo bản ghi thật (bài thử 5, lần ghi 1: Maps 26.50, ngôn ngữ máy en-US, Live Updates tắt):
 * - `title`: khoảng cách đến bước kế tiếp, ví dụ "700 m" (dấu cách không ngắt U+00A0); rỗng khi sắp tới.
 * - `text`: đường hoặc điểm đến của bước kế tiếp, ví dụ "<đường> toward <ngõ>" hoặc "<điểm đến> / <đường>, <phường>".
 * - `subText`: "3 min · 700 m · 4:52 PM ETA" (thời gian còn lại · quãng còn lại · giờ đến).
 * - Ảnh mũi tên nằm ở largeIcon; phân loại ảnh làm riêng.
 *
 * Dạng tiếng Việt ("phút", "giờ", "SA"/"CH", dấu phẩy thập phân) là **đoán**, chưa có bản ghi thật.
 * Không dùng thư viện Android để kiểm thử được trên JVM.
 */
data class NotificationFields(
    val pkg: String,
    val category: String?,
    val ongoing: Boolean,
    val title: String?,
    val text: String?,
    val subText: String?,
)

data class NavUpdate(
    /** Khoảng cách đến bước kế tiếp (m); null khi tiêu đề rỗng (đang tới chỗ rẽ). */
    val stepDistanceM: Int?,
    /** Nguyên văn dòng đường/điểm đến của bước kế tiếp. */
    val stepText: String,
    /** Phần trước " toward " (hoặc cả dòng). */
    val road: String,
    /** Phần sau " toward ", nếu có. */
    val toward: String?,
    val remainingS: Int?,
    val remainingM: Int?,
    /** Giờ đến, tính bằng phút trong ngày (0..1439). */
    val etaMinuteOfDay: Int?,
)

object NavNotification {
    const val MAPS_PACKAGE = "com.google.android.apps.maps"

    private val SEP = Regex("\\s+[·•]\\s+")
    private val DISTANCE = Regex("""^(\d+(?:[.,]\d+)?)\s*(km|m)$""", RegexOption.IGNORE_CASE)
    private val HOURS = Regex("""(\d+)\s*(?:hrs|hr|h|giờ)(?!\p{L})""", RegexOption.IGNORE_CASE)
    private val MINUTES = Regex("""(\d+)\s*(?:mins|min|phút)(?!\p{L})""", RegexOption.IGNORE_CASE)
    private val CLOCK = Regex("""(\d{1,2}):(\d{2})\s*(AM|PM|SA|CH)?""", RegexOption.IGNORE_CASE)
    private val TOWARD = Regex("""(?:^|\s+)(?:toward|towards|hướng về|về phía)\s+""", RegexOption.IGNORE_CASE)
    private val REROUTING = Regex("""^(?:rerouting|đang định tuyến lại|đang tìm lại đường)""", RegexOption.IGNORE_CASE)

    /**
     * Trả về bản cập nhật dẫn đường, hoặc null nếu không phải thông báo dẫn đường đang chạy
     * (ví dụ "Starting navigation…", báo kẹt xe, hỏi đánh giá, thông báo tài khoản).
     */
    fun parse(n: NotificationFields): NavUpdate? {
        if (n.pkg != MAPS_PACKAGE || n.category != "navigation" || !n.ongoing) return null
        val sub = n.subText?.let(::clean) ?: return null
        val text = n.text?.let(::clean) ?: return null
        if (text.isEmpty()) return null
        val parts = sub.split(SEP)
        if (parts.size < 2) return null

        var remainingS: Int? = null
        var remainingM: Int? = null
        var eta: Int? = null
        for (p in parts) {
            when {
                remainingM == null && DISTANCE.matches(p) -> remainingM = distanceM(p)
                eta == null && CLOCK.containsMatchIn(p) -> eta = clock(p)
                remainingS == null && (MINUTES.containsMatchIn(p) || HOURS.containsMatchIn(p)) -> remainingS = durationS(p)
            }
        }
        if (remainingM == null && eta == null) return null

        val split = TOWARD.split(text, limit = 2)
        return NavUpdate(
            stepDistanceM = n.title?.let(::clean)?.takeIf { it.isNotEmpty() }?.let(::distanceM),
            stepText = text,
            road = split[0].trim(),
            toward = split.getOrNull(1)?.trim(),
            remainingS = remainingS,
            remainingM = remainingM,
            etaMinuteOfDay = eta,
        )
    }

    /** Maps đang tìm lại đường (dòng chữ "Rerouting...", tiêu đề và dòng phụ rỗng). */
    fun isRerouting(n: NotificationFields): Boolean =
        n.pkg == MAPS_PACKAGE && n.ongoing && n.text?.let { REROUTING.containsMatchIn(clean(it)) } == true

    /** Đổi dấu cách đặc biệt thành dấu cách thường, gộp dấu cách thừa. */
    fun clean(s: String): String =
        s.replace('\u00a0', ' ').replace('\u202f', ' ').replace(Regex("\\s+"), " ").trim()

    /** "700 m" → 700, "1.2 km" / "1,2 km" → 1200; null nếu không đọc được. */
    fun distanceM(s: String): Int? {
        val m = DISTANCE.matchEntire(clean(s)) ?: return null
        val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        return Math.round(if (m.groupValues[2].equals("km", true)) v * 1000 else v).toInt()
    }

    /** "1 hr 5 min" → 3900, "2 min" → 120. */
    fun durationS(s: String): Int? {
        val h = HOURS.find(s)?.groupValues?.get(1)?.toInt()
        val m = MINUTES.find(s)?.groupValues?.get(1)?.toInt()
        if (h == null && m == null) return null
        return ((h ?: 0) * 60 + (m ?: 0)) * 60
    }

    /** "4:52 PM ETA" → 1012; "16:52" → 1012; "12:05 AM" → 5. */
    fun clock(s: String): Int? {
        val m = CLOCK.find(s) ?: return null
        var h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        if (h > 23 || min > 59) return null
        when (m.groupValues[3].uppercase()) {
            "PM", "CH" -> if (h < 12) h += 12
            "AM", "SA" -> if (h == 12) h = 0
        }
        return h * 60 + min
    }
}
