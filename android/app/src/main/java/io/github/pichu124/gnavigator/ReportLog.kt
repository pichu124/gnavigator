package io.github.pichu124.gnavigator

import android.content.Context
import java.io.File
import java.time.Instant
import java.util.Locale

/**
 * Những chỗ người dùng bấm báo app sai trong lúc đi: chỉ nằm trong máy, tự người dùng gửi khi muốn.
 * Mỗi dòng một chỗ, cách nhau bằng tab, để công cụ quét biển đọc lại được.
 */
object ReportLog {
    enum class Kind(val label: String) {
        NEW_CAMERA("Có camera mà app không báo"),
        NEW_SIGN("Có biển mà app không báo"),
        GONE_CAMERA("Camera không còn ở đây"),
        GONE_SIGN("Biển không còn ở đây"),
        WRONG_LIMIT("Sai giới hạn tốc độ"),
        OTHER("Chỗ khác cần xem lại"),
    }

    const val HEADER = "gnavigator-bao\t1\tluc\tloai\tlat\tlon\thuong\tkmh\tgioi_han\tduong"
    private const val MAX = 500

    private fun file(c: Context) = File(c.filesDir, "bao-cho-sai.tsv")

    /** [heading] độ, 0 = bắc; null khi đứng yên. [limit]: số app đang hiện, 0 là không có. */
    fun line(timeMs: Long, kind: Kind, lat: Double, lon: Double, heading: Double?, kmh: Int, limit: Int, road: String) = listOf(
        Instant.ofEpochSecond(timeMs / 1000).toString(), kind.name, "%.6f".format(Locale.ROOT, lat), "%.6f".format(Locale.ROOT, lon),
        heading?.let { "%.0f".format(Locale.ROOT, it) } ?: "", "$kmh", "$limit", road.replace(Regex("\\s+"), " "),
    ).joinToString("\t")

    fun add(c: Context, line: String) {
        val all = lines(c) + line
        file(c).writeText(all.takeLast(MAX).joinToString("\n", postfix = "\n"))
    }

    fun lines(c: Context): List<String> = file(c).takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() }.orEmpty()

    fun clear(c: Context) { file(c).delete() }

    fun export(c: Context) = (listOf(HEADER) + lines(c)).joinToString("\n")
}
