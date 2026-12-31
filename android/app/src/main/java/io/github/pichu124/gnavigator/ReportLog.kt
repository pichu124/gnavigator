package io.github.pichu124.gnavigator

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.Locale
import java.util.concurrent.Executors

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

    private val worker by lazy { Executors.newSingleThreadExecutor() }
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var store: ReportFile? = null

    @Synchronized
    private fun store(c: Context) = store ?: ReportFile(File(c.filesDir, "bao-cho-sai.tsv"), MAX).also { store = it }

    /** [heading] độ, 0 = bắc; null khi đứng yên. [limit]: số app đang hiện, 0 là không có. */
    fun line(timeMs: Long, kind: Kind, lat: Double, lon: Double, heading: Double?, kmh: Int, limit: Int, road: String) = listOf(
        Instant.ofEpochSecond(timeMs / 1000).toString(), kind.name, "%.6f".format(Locale.ROOT, lat), "%.6f".format(Locale.ROOT, lon),
        heading?.let { "%.0f".format(Locale.ROOT, it) } ?: "", "$kmh", "$limit", road.replace(Regex("\\s+"), " "),
    ).joinToString("\t")

    /** Ghi ở luồng nền; [onDone] được gọi trên luồng chính, nhận lời báo lỗi hoặc null khi xong. Không nói gì thì tự báo khi hỏng. */
    fun add(c: Context, line: String, onDone: (String?) -> Unit = { e -> if (e != null) Toast.makeText(c.applicationContext, e, Toast.LENGTH_LONG).show() }) {
        val f = store(c)
        worker.execute {
            val failed = runCatching { f.add(line) }.isFailure
            main.post { onDone(if (failed) "Chưa ghi được chỗ này. Điện thoại có thể sắp hết bộ nhớ." else null) }
        }
    }

    fun lines(c: Context): List<String> = store(c).lines()

    fun clear(c: Context) = store(c).clear()

    fun export(c: Context) = (listOf(HEADER) + lines(c)).joinToString("\n")
}

/**
 * Tệp nhiều dòng, giữ [max] dòng cuối. Ghi ra tệp tạm rồi mới thay, nên hết bộ nhớ hay tắt máy giữa chừng thì các dòng cũ
 * vẫn còn nguyên. Hỏng thì ném IOException.
 */
internal class ReportFile(private val file: File, private val max: Int, private val write: (File, String) -> Unit = ::writeToDisk) {
    @Volatile private var kept: List<String>? = null // khỏi đọc tệp mỗi lần vẽ lại màn hình

    @Synchronized
    fun add(line: String) {
        val all = (read() + line).takeLast(max)
        val part = File(file.path + ".part")
        try {
            write(part, all.joinToString("\n", postfix = "\n"))
            if (!part.renameTo(file)) throw IOException("không thay được tệp")
        } finally {
            part.delete() // thay xong thì không còn gì để xoá
        }
        kept = all
    }

    fun lines(): List<String> = kept ?: runCatching { read() }.getOrDefault(emptyList())

    @Synchronized
    fun clear() {
        file.delete()
        kept = null
    }

    @Synchronized
    private fun read(): List<String> =
        kept ?: (if (file.exists()) file.readLines().filter { it.isNotBlank() } else emptyList()).also { kept = it }

    private companion object {
        fun writeToDisk(f: File, text: String) = f.outputStream().use {
            it.write(text.toByteArray())
            it.fd.sync()
        }
    }
}
