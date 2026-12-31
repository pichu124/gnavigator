package io.github.pichu124.gnavigator.update

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * Tải APK rồi đối chiếu với update.properties. Tệp trên GitHub bị thay mỗi khi có bản mới, nên thông tin đã nhớ từ
 * trước không bao giờ khớp nữa: luôn đọc lại nó ngay trước khi tải, và làm lại một lần nếu bản phát hành vừa bị thay giữa chừng.
 */
internal class Download(private val open: (name: String) -> InputStream, private val pause: () -> Unit = { Thread.sleep(PAUSE_MS) }) {
    /** Trả về thông tin của đúng tệp đã nằm ở [part], kèm nội dung gốc để nhớ; null: máy đang dùng bản mới nhất rồi. */
    fun run(part: File, currentCode: Int, onPercent: (Int) -> Unit): Pair<UpdateInfo, String>? {
        repeat(TRIES) { i ->
            try {
                val text = open(INFO).use { it.readBytes().toString(Charsets.UTF_8) }
                val info = checkNotNull(UpdateInfo.parse(text)) { "thông tin bản mới bị hỏng" }
                if (info.versionCode <= currentCode) return null
                fetch(info, part, onPercent)
                return info to text
            } catch (e: Exception) {
                if (i == TRIES - 1) throw e
                pause()
            }
        }
        error("không tới được đây")
    }

    private fun fetch(info: UpdateInfo, part: File, onPercent: (Int) -> Unit) {
        val sha = MessageDigest.getInstance("SHA-256")
        var done = 0L
        open(APK).use { input ->
            part.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    done += n
                    check(done <= info.sizeBytes) { "tệp dài hơn dự kiến" }
                    out.write(buf, 0, n)
                    sha.update(buf, 0, n)
                    onPercent((100 * done / info.sizeBytes).toInt())
                }
            }
        }
        check(sha.digest().joinToString("") { "%02x".format(it) } == info.sha256) { "tệp không khớp" }
    }

    companion object {
        const val INFO = "update.properties"
        const val APK = "gnavigator.apk"
        private const val TRIES = 2
        private const val PAUSE_MS = 10_000L
    }
}
