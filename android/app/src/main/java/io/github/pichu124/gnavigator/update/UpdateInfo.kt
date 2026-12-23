package io.github.pichu124.gnavigator.update

import java.io.StringReader
import java.util.Properties

/** Bản dựng mới nhất trên GitHub, đọc từ tệp update.properties do CI tạo (.github/scripts/update-info.sh). */
class UpdateInfo(val versionCode: Int, val versionName: String, val sha256: String, val sizeBytes: Long, val notes: List<String>) {
    val sizeText get() = "${(sizeBytes + 500_000) / 1_000_000} MB"

    companion object {
        private const val MAX_SIZE = 200_000_000L

        /** null nếu tệp thiếu hoặc sai: coi như không có bản mới. */
        fun parse(text: String): UpdateInfo? = runCatching {
            val p = Properties().apply { load(StringReader(text)) }
            val sha = p.getProperty("sha256").trim().lowercase()
            require(sha.matches(Regex("[0-9a-f]{64}")))
            val size = p.getProperty("size").trim().toLong()
            require(size in 1..MAX_SIZE)
            UpdateInfo(p.getProperty("versionCode").trim().toInt(), p.getProperty("versionName").trim(), sha, size,
                generateSequence(1) { it + 1 }.map { p.getProperty("note.$it") }.takeWhile { it != null }.map { it!!.trim() }.toList())
        }.getOrNull()
    }
}
