package io.github.pichu124.gnavigator.route

import java.net.URLDecoder

/** Đọc địa điểm được chia sẻ từ app khác (Google Maps, Zalo…): chữ kèm link, hoặc geo:. */
object SharedPlace {
    class Parsed(val name: String, val lat: Double?, val lon: Double?, val url: String?)

    private const val NUM = """(-?\d{1,3}\.\d+)"""
    // Theo thứ tự tin cậy: !3d!4d là chính địa điểm; @ chỉ là tâm bản đồ đang xem.
    private val PATTERNS = listOf(
        Regex("!3d$NUM!4d$NUM"),
        Regex("""[?&](?:q|query|destination|daddr|ll)=(?:loc:)?$NUM,\s*\+?$NUM"""),
        Regex("""/(?:search|place|dir/[^/]*)/$NUM,\s*\+?$NUM"""),
        Regex("^geo:$NUM,$NUM"),
        Regex("@$NUM,$NUM"),
        Regex("""^\s*$NUM,\s*$NUM\s*$"""),
    )
    private val URL = Regex("""https?://\S+""")

    fun parse(text: String): Parsed {
        val url = URL.find(text)?.value
        val name = text.replace(URL, "").trim().lines().firstOrNull { it.isNotBlank() }?.trim()
            ?.takeUnless { it.startsWith("geo:") } ?: ""
        val at = coordinates(url ?: text) ?: coordinates(text)
        return Parsed(name.ifEmpty { url?.let(::nameInUrl) ?: geoLabel(text) ?: "" }, at?.first, at?.second, url)
    }

    fun coordinates(url: String): Pair<Double, Double>? {
        val decoded = decode(url)
        for (p in PATTERNS) {
            val m = p.find(decoded) ?: continue
            val lat = m.groupValues[1].toDouble()
            val lon = m.groupValues[2].toDouble()
            if (lat != 0.0 && lat in -90.0..90.0 && lon in -180.0..180.0) return lat to lon
        }
        return null
    }

    /** Tên hoặc địa chỉ nằm trong link: /place/TÊN/ hoặc ?q=TÊN. */
    fun nameInUrl(url: String): String? {
        val raw = Regex("""/place/([^/@?]+)""").find(url) ?: Regex("""[?&]q=([^&]+)""").find(url) ?: return null
        return decode(raw.groupValues[1].replace('+', ' ')).takeIf { it.isNotBlank() && it.any(Char::isLetter) }
    }

    /** geo:0,0?q=21.0,105.8(Tên) */
    private fun geoLabel(text: String) = if (text.startsWith("geo:")) Regex("""\(([^)]+)\)""").find(decode(text))?.groupValues?.get(1)
        ?: nameInUrl(text) else null

    private fun decode(s: String) = try {
        URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    } catch (e: IllegalArgumentException) {
        s
    }
}
