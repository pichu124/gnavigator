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

    private const val MAX_M = 40_000_000 // dài hơn vòng quanh trái đất là đọc nhầm
    private const val MAX_S = 366 * 86_400L
    private val SEP = Regex("\\s+[·•]\\s+")
    // "1,600 km" và "1.600 km" là một nghìn sáu trăm: sau dấu đúng ba chữ số. Maps không bao giờ ghi ba số lẻ.
    private val DISTANCE = Regex("""^(?:([1-9]\d{0,2}(?:[.,]\d{3})+)([.,]\d{1,2})?|(\d+(?:[.,]\d+)?))\s*(km|m)$""", RegexOption.IGNORE_CASE)
    private val DAYS = Regex("""(\d+)\s*(?:days|day|d|ngày)(?!\p{L})""", RegexOption.IGNORE_CASE)
    private val HOURS = Regex("""(\d+)\s*(?:hrs|hr|h|giờ)(?!\p{L})""", RegexOption.IGNORE_CASE)
    private val MINUTES = Regex("""(\d+)\s*(?:mins|min|phút)(?!\p{L})""", RegexOption.IGNORE_CASE)
    private val CLOCK = Regex("""(\d{1,2}):(\d{2})\s*(AM|PM|SA|CH)?""", RegexOption.IGNORE_CASE)
    private val TOWARD = Regex("""(?:^|\s+)(?:toward|towards|hướng về|về phía)\s+""", RegexOption.IGNORE_CASE)
    private val REROUTING = Regex("""^(?:rerouting|đang định tuyến lại|đang tìm lại đường)""", RegexOption.IGNORE_CASE)

    private val STARTING = Regex("""^(?:starting navigation|(?:đang )?bắt đầu (?:dẫn đường|chỉ đường|điều hướng))""", RegexOption.IGNORE_CASE)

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
                remainingS == null && listOf(MINUTES, HOURS, DAYS).any { it.containsMatchIn(p) } -> remainingS = durationS(p)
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

    /**
     * Maps vừa bắt đầu một chuyến ("Starting navigation…"). Bản ghi thật: bắt đầu 3 lần thì có đúng 3 thông báo này,
     * đổi tuyến thì không có. Câu tiếng Việt là đoán, chưa có bản ghi.
     */
    fun isStarting(n: NotificationFields): Boolean =
        n.pkg == MAPS_PACKAGE && n.title?.let { STARTING.containsMatchIn(clean(it)) } == true

    /** Maps đang tìm lại đường (dòng chữ "Rerouting...", tiêu đề và dòng phụ rỗng). */
    fun isRerouting(n: NotificationFields): Boolean =
        n.pkg == MAPS_PACKAGE && n.ongoing && n.text?.let { REROUTING.containsMatchIn(clean(it)) } == true

    /** Đổi dấu cách đặc biệt thành dấu cách thường, gộp dấu cách thừa. */
    fun clean(s: String): String =
        s.replace('\u00a0', ' ').replace('\u202f', ' ').replace(Regex("\\s+"), " ").trim()

    /** "700 m" → 700, "1.2 km" / "1,2 km" → 1200; null nếu không đọc được. */
    fun distanceM(s: String): Int? {
        val m = DISTANCE.matchEntire(clean(s)) ?: return null
        val (whole, part, plain, unit) = m.destructured
        val number = if (whole.isEmpty()) plain else whole.filter(Char::isDigit) + part
        val v = (number.replace(',', '.').toDoubleOrNull() ?: return null) * if (unit.equals("km", true)) 1000 else 1
        return if (v > MAX_M) null else Math.round(v).toInt()
    }

    /** "1 hr 5 min" → 3900, "2 min" → 120, "1 day 2 hr" → 93600; null nếu không đọc được. */
    fun durationS(s: String): Int? {
        val parts = listOf(DAYS to 86_400L, HOURS to 3_600L, MINUTES to 60L).mapNotNull { (unit, seconds) ->
            unit.find(s)?.let { (it.groupValues[1].toIntOrNull() ?: return null) * seconds }
        }
        return if (parts.isEmpty()) null else parts.sum().takeIf { it <= MAX_S }?.toInt()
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
