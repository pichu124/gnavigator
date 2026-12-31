package io.github.pichu124.gnavigator.route

import java.net.URLDecoder

/** Đọc địa điểm được chia sẻ từ app khác (Google Maps, Zalo…): chữ kèm link, hoặc geo:. */
object SharedPlace {
    class Parsed(val name: String, val lat: Double?, val lon: Double?, val url: String?)

    private const val NUM = """(-?\d{1,3}\.\d+)"""
    // Theo thứ tự tin cậy: !3d!4d là chính địa điểm; @ và ll chỉ là tâm bản đồ đang xem.
    private val QUERY = Regex("""[?&](?:q|query|destination|daddr)=(?:loc:)?$NUM,\s*\+?$NUM""")
    private val PATTERNS = listOf(
        Regex("!3d$NUM!4d$NUM"),
        QUERY,
        Regex("""/(?:search|place)/$NUM,\s*\+?$NUM"""),
        Regex("^geo:$NUM,$NUM"),
        Regex("@$NUM,$NUM"),
        Regex("""[?&]ll=$NUM,\s*\+?$NUM"""),
        Regex("""^\s*$NUM,\s*$NUM\s*$"""),
    )
    // Link chỉ đường. Mỗi chặng trong phần data là !1d kinh độ !2d vĩ độ, chặng cuối là nơi đến.
    private val DIRECTIONS = Regex("""/maps/dir(?:/|\?|$)|[?&]daddr=""")
    private val LEG = Regex("!1d$NUM!2d$NUM")
    private val POINT = Regex("""^\s*$NUM,\s*\+?$NUM\s*$""")

    private val URL = Regex("""https?://\S+""")
    private val URL_IN_TEXT = Regex("""[("'“‘<\[]*https?://\S+""")
    private val HOUSE = Regex("""^(?:(?:số|nhà|ngõ|ngách|hẻm|kiệt)\s+)*\d+\p{L}?(?:[/-]\d+\p{L}?)*\s+\p{L}.*""", RegexOption.IGNORE_CASE)

    fun parse(text: String): Parsed {
        val url = URL.find(text)?.value?.let(::withoutPunctuation)
        val name = text.replace(URL_IN_TEXT, "").trim().lines().firstOrNull { it.isNotBlank() }?.trim()
            ?.takeUnless { it.startsWith("geo:") } ?: ""
        val at = coordinates(url ?: text) ?: coordinates(text.replace(URL_IN_TEXT, ""))
        return Parsed(name.ifEmpty { url?.let(::nameInUrl) ?: geoLabel(text) ?: "" }, at?.first, at?.second, url)
    }

    /** Dấu câu của lời nhắn dính vào cuối link; ngoặc đóng mà trong link có ngoặc mở thì là của link. */
    private fun withoutPunctuation(url: String): String {
        var u = url
        while (u.isNotEmpty() && (u.last() in ".,;:!?…\"'”’>]" || u.last() == ')' && u.count { it == ')' } > u.count { it == '(' })) u = u.dropLast(1)
        return u
    }

    fun coordinates(url: String): Pair<Double, Double>? {
        val decoded = decode(url)
        if (DIRECTIONS.containsMatchIn(decoded)) return destination(url, decoded)
        return PATTERNS.firstNotNullOfOrNull { p -> p.find(decoded)?.let { valid(it.groupValues[1], it.groupValues[2]) } }
    }

    /** Nơi đến của link chỉ đường; null khi link chỉ có tên. Không bao giờ lấy tâm bản đồ hay nơi đi thay vào. */
    private fun destination(url: String, decoded: String): Pair<Double, Double>? {
        QUERY.find(decoded)?.let { m -> valid(m.groupValues[1], m.groupValues[2])?.let { return it } }
        // Nơi đến gõ bằng số thì phần data không nhắc lại, chỉ còn toạ độ của các chặng trước.
        lastStop(url)?.let { POINT.find(decode(it)) }?.let { return valid(it.groupValues[1], it.groupValues[2]) }
        return LEG.findAll(decoded).lastOrNull()?.let { valid(it.groupValues[2], it.groupValues[1]) }
    }

    /** Chặng cuối trong /maps/dir/A/B/@…: chữ giữa hai dấu gạch chéo. */
    private fun lastStop(url: String) = url.substringAfter("/maps/dir/", "").substringBefore('?').split('/')
        .takeWhile { !it.startsWith("@") && !it.startsWith("data=") && !it.startsWith("am=") }.lastOrNull { it.isNotBlank() }

    private fun valid(la: String, lo: String): Pair<Double, Double>? {
        val lat = la.toDouble()
        val lon = lo.toDouble()
        return (lat to lon).takeIf { lat != 0.0 && lat in -90.0..90.0 && lon in -180.0..180.0 }
    }

    /** Tên hoặc địa chỉ nằm trong link: /place/TÊN/, ?q=TÊN, hoặc nơi đến của link chỉ đường. */
    fun nameInUrl(url: String): String? {
        val raw = Regex("""/place/([^/@?]+)""").find(url)?.groupValues?.get(1) ?: Regex("""[?&](?:q|daddr|destination)=([^&]+)""").find(url)?.groupValues?.get(1)
            ?: lastStop(url) ?: return null
        return decode(raw.replace('+', ' ')).takeIf { it.isNotBlank() && it.any(Char::isLetter) }
    }

    /**
     * Chữ này có chỉ đúng một chỗ không: phải có số nhà kèm tên đường, và còn phần nữa (phường, thành phố) phía sau hoặc
     * phía trước. "Circle K, Cầu Giấy, Hà Nội" thì vẫn chỉ là tên, ở đó có thể có vài cái.
     */
    fun isAddress(text: String): Boolean = text.split(',').map { it.trim() }.let { parts -> parts.size >= 2 && parts.any(HOUSE::matches) }

    /** geo:0,0?q=21.0,105.8(Tên) */
    private fun geoLabel(text: String) = if (text.startsWith("geo:")) Regex("""\(([^)]+)\)""").find(decode(text))?.groupValues?.get(1)
        ?: nameInUrl(text) else null

    private fun decode(s: String) = try {
        URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    } catch (e: IllegalArgumentException) {
        s
    }
}
