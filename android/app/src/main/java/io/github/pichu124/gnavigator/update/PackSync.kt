package io.github.pichu124.gnavigator.update

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.pichu124.gnavigator.DriveService
import io.github.pichu124.gnavigator.Navigator
import io.github.pichu124.gnavigator.Roads
import io.github.pichu124.gnavigator.link.WatchLink
import java.util.concurrent.Executors

/**
 * Tự lấy gói biển báo, camera từ repo riêng tư của người dùng. Gói không đặt ở chỗ công khai nên cần một mã chỉ đọc,
 * người dùng tự tạo và dán một lần; mã chỉ nằm trong máy (app không cho sao lưu) và chỉ gửi tới api.github.com.
 * Mọi hàm gọi từ luồng chính.
 */
object PackSync {
    @Volatile var busy = false; private set
    private const val CHECK_EVERY_MS = 12 * 60 * 60 * 1000L
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val source = PackSource()

    private fun prefs(c: Context) = c.getSharedPreferences("pack", Context.MODE_PRIVATE)
    fun isOn(c: Context) = prefs(c).contains("token")
    fun error(c: Context): String? = prefs(c).getString("error", null)
    /** Lần gần nhất hỏi được, mili giây; 0: chưa lần nào. */
    fun checkedAt(c: Context) = prefs(c).getLong("checked", 0)

    /** Tắt giữa lúc đang tải thì bỏ luôn kết quả của lần tải đó. */
    private var round = 0
    fun turnOff(c: Context) {
        round++
        prefs(c).edit().clear().apply()
    }

    /** Thử mã vừa dán; chỉ giữ lại khi dùng được. [onDone] nhận lời báo lỗi, null khi xong. */
    fun turnOn(c: Context, token: String, onDone: (String?) -> Unit) = run(c, token.trim(), null) { error, _ -> onDone(error) }

    fun onAppOpened(c: Context) {
        val since = System.currentTimeMillis() - prefs(c).getLong("tried", 0)
        if (since < 0 || since > CHECK_EVERY_MS) check(c)
    }

    fun check(c: Context, onDone: (String?) -> Unit = {}) {
        val app = c.applicationContext
        val token = prefs(app).getString("token", null) ?: return onDone(null)
        val before = error(app)
        run(app, token, prefs(app).getString("tag", null)) { error, tokenBad ->
            if (error != null) prefs(app).edit().putString("error", error).apply()
            // Mã hết hạn mà im lặng thì gói cũ dần không ai biết.
            if (tokenBad && before != error) Updater.notify(app, "Gói biển báo ngừng tự cập nhật", error!!)
            onDone(error)
        }
    }

    private fun run(c: Context, token: String, seen: String?, onDone: (error: String?, tokenBad: Boolean) -> Unit) {
        val app = c.applicationContext
        // Không đổi gói giữa chuyến đi: biển đang báo sẽ nhảy.
        if (busy || DriveService.running || Navigator.active || WatchLink.hud.guiding)
            return onDone(if (busy) "Đang kiểm tra, đợi một chút." else "Đang dẫn đường hoặc cảnh báo. Kết thúc rồi thử lại.", false)
        busy = true
        val mine = round
        prefs(app).edit().putLong("tried", System.currentTimeMillis()).apply()
        worker.execute {
            val r = source.fetch(token, seen)
            main.post {
                if (mine != round) { busy = false; return@post onDone("Đã tắt tự cập nhật gói.", false) }
                fun done(tag: String?) {
                    busy = false
                    prefs(app).edit().putString("token", token).putString("tag", tag).putLong("checked", System.currentTimeMillis()).remove("error").apply()
                    onDone(null, false)
                }
                when (r) {
                    is PackSource.Result.Failed -> { busy = false; onDone(r.message, r.tokenBad) }
                    PackSource.Result.Same -> done(seen)
                    is PackSource.Result.New -> Roads.importPack(app, { r.bytes.inputStream() }, guard = true) { error ->
                        if (error == null) done(r.tag) else { busy = false; onDone("Gói mới chưa dùng được: $error", false) }
                    }
                }
            }
        }
    }
}
