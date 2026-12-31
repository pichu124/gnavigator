package io.github.pichu124.gnavigator.update

import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Hỏi repo riêng tư xem gói biển báo có bản mới không. [ask] nhận (mã đọc, dấu của bản đã có). */
internal class PackSource(private val ask: (token: String, seen: String?) -> Answer = ::overHttps) {
    class Answer(val status: Int, val tag: String?, val body: () -> InputStream)

    sealed class Result {
        object Same : Result()
        class New(val bytes: ByteArray, val tag: String?) : Result()
        /** [tokenBad]: phải dán mã khác thì mới chạy lại được, thử lại không ích gì. */
        class Failed(val message: String, val tokenBad: Boolean) : Result()
    }

    fun fetch(token: String, seen: String?): Result = try {
        val a = ask(token, seen)
        when (a.status) {
            200 -> Result.New(a.body().use(::read), a.tag)
            304 -> Result.Same
            401 -> Result.Failed("Mã không đúng hoặc đã hết hạn. Tạo mã mới rồi dán lại.", true)
            // GitHub trả 404 cả khi mã đúng mà chưa được phép đọc repo.
            403, 404 -> if (a.status == 404) Result.Failed("Mã chưa được cho đọc repo $REPO. Khi tạo mã, chọn repo đó và quyền Contents: Read-only.", true)
            else Result.Failed("GitHub đang từ chối. App sẽ thử lại sau.", false)
            else -> Result.Failed("GitHub đang lỗi (${a.status}). App sẽ thử lại sau.", false)
        }
    } catch (e: Exception) {
        Result.Failed("Chưa kiểm tra được gói mới. Xem lại kết nối mạng.", false)
    }

    private fun read(s: InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val part = ByteArray(65_536)
        while (true) {
            val n = s.read(part)
            if (n < 0) return out.toByteArray()
            out.write(part, 0, n)
            check(out.size() <= MAX_BYTES) { "tệp quá lớn" }
        }
    }

    companion object {
        const val REPO = "traffic-sign-detector"
        private const val FILE = "https://api.github.com/repos/pichu124/$REPO/contents/ban-do-giao-thong/goi-app/bien-bao.gnav"
        /** Trang tạo mã của GitHub, điền sẵn tên, thời hạn và quyền; người dùng chỉ còn chọn repo. */
        const val NEW_TOKEN = "https://github.com/settings/personal-access-tokens/new?name=gnavigator&target_name=pichu124&expires_in=365&contents=read"
        private const val MAX_BYTES = 10_000_000

        /** Gói mới hụt quá nhiều biển thì có thể là dựng hỏng: không tự thay. */
        fun shrunk(old: Int, new: Int) = new < old * 0.8

        private fun overHttps(token: String, seen: String?): Answer {
            val c = URL(FILE).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.useCaches = false
            c.instanceFollowRedirects = false // không để mã đi sang máy chủ khác
            c.setRequestProperty("User-Agent", "gnavigator")
            c.setRequestProperty("Accept", "application/vnd.github.raw")
            c.setRequestProperty("Authorization", "Bearer $token")
            seen?.let { c.setRequestProperty("If-None-Match", it) }
            return Answer(c.responseCode, c.getHeaderField("ETag")) { c.inputStream }
        }
    }
}
