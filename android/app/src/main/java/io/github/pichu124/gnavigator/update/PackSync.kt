package io.github.pichu124.gnavigator.update

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.pichu124.gnavigator.DriveService
import io.github.pichu124.gnavigator.Navigator
import io.github.pichu124.gnavigator.Roads
import io.github.pichu124.gnavigator.link.WatchLink
import io.github.pichu124.gnavigator.safety.SignPack
import java.util.concurrent.Executors

/**
 * Tự lấy gói biển báo, camera từ repo riêng tư của người dùng. Gói không đặt ở chỗ công khai nên cần một mã chỉ đọc,
 * người dùng tự tạo và dán một lần; mã chỉ nằm trong máy (app không cho sao lưu) và chỉ gửi tới api.github.com.
 * Mọi hàm gọi từ luồng chính.
 */
object PackSync {
    @Volatile var busy = false; private set
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val source = PackSource()

    private fun prefs(c: Context) = c.getSharedPreferences("pack", Context.MODE_PRIVATE)
    fun isOn(c: Context) = prefs(c).contains("token")
    fun error(c: Context): String? = prefs(c).getString("error", null)
    /** Lần gần nhất hỏi được, mili giây; 0: chưa lần nào. */
    fun checkedAt(c: Context) = prefs(c).getLong("checked", 0)
    private val driving get() = DriveService.running || Navigator.active || WatchLink.hud.guiding

    /** Tắt giữa lúc đang tải thì bỏ luôn kết quả của lần tải đó. */
    private var round = 0
    fun turnOff(c: Context) {
        round++
        prefs(c).edit().clear().apply()
        Updater.schedule(c)
    }

    /** Thử mã vừa dán; chỉ giữ lại khi dùng được. [onDone] nhận lời báo lỗi, null khi xong. */
    fun turnOn(c: Context, token: String, onDone: (String?) -> Unit) = run(c, token.trim()) { r ->
        if (r == null) Updater.schedule(c)
        onDone(r?.let { it.message + if (it.passing) " Mã chưa được lưu, đợi một lúc rồi bật lại." else "" })
    }

    /** Khi app hiện lên màn hình. */
    fun onAppOpened(c: Context) {
        val p = prefs(c)
        if (PackSource.due(System.currentTimeMillis(), p.getLong("answered", 0), p.getLong("tried", 0))) check(c)
    }

    /** Tệp gói trong máy hỏng: tải lại ngay, trừ khi vừa mới thử (gói trên kho cũng có thể là thứ bản app này không đọc được). */
    internal fun onPackBroken(c: Context) {
        if (PackSource.due(System.currentTimeMillis(), 0, prefs(c).getLong("tried", 0))) check(c)
    }

    fun check(c: Context, onDone: (String?) -> Unit = {}) {
        val app = c.applicationContext
        val token = prefs(app).getString("token", null) ?: return onDone(null)
        val before = error(app)
        run(app, token) { r ->
            val said = r?.let { it.message + if (it.passing) " App sẽ thử lại sau." else "" }
            if (r != null && r.keep) prefs(app).edit().putString("error", said).apply()
            // Mã hết hạn mà im lặng thì gói cũ dần không ai biết.
            if (r != null && r.tokenBad && before != said) Updater.notify(app, "Gói biển báo ngừng tự cập nhật", r.message)
            onDone(said)
        }
    }

    /** [passing]: chỉ tạm thời, tự thử lại được. [keep]: đáng nhớ để hiện trong Cài đặt; "đang bận" hay "đang lái" thì không. */
    private class Trouble(val message: String, val tokenBad: Boolean = false, val passing: Boolean = false, val keep: Boolean = true)

    private val DRIVING = Trouble("Đang dẫn đường hoặc cảnh báo. Kết thúc rồi thử lại.", keep = false)
    private val TURNED_OFF = Trouble("Đã tắt tự cập nhật gói.", keep = false)

    /** [onDone] nhận null khi gói đang dùng đã là bản mới nhất. */
    private fun run(c: Context, token: String, onDone: (Trouble?) -> Unit) {
        val app = c.applicationContext
        if (busy) return onDone(Trouble("Đang kiểm tra, đợi một chút.", keep = false))
        // Không đổi gói giữa chuyến đi: biển đang báo sẽ nhảy.
        if (driving) return onDone(DRIVING)
        busy = true
        val mine = round
        val tag = prefs(app).getString("tag", null)
        val sha = prefs(app).getString("sha", null)
        prefs(app).edit().putLong("tried", System.currentTimeMillis()).apply()
        fun end(t: Trouble?) {
            busy = false
            onDone(if (mine != round) TURNED_OFF else t)
        }
        worker.execute {
            val seen = PackSource.seen(tag, sha, Roads.packBytes(app)) { runCatching { SignPack.parse(it) }.isSuccess }
            val r = source.fetch(token, seen)
            val newSha = if (r is PackSource.Result.New) PackSource.sha(r.bytes) else sha
            main.post {
                if (mine != round) return@post end(null)
                fun done(newTag: String?) {
                    // Bấm Tắt hoặc Gỡ gói trong lúc đang nạp: không ghi lại mã.
                    if (mine == round) {
                        val now = System.currentTimeMillis()
                        prefs(app).edit().putString("token", token).putString("tag", newTag).putString("sha", newSha)
                            .putLong("checked", now).putLong("answered", now).remove("error").apply()
                    }
                    end(null)
                }
                when (r) {
                    is PackSource.Result.Failed -> end(Trouble(r.message, r.tokenBad, passing = !r.tokenBad))
                    PackSource.Result.Same -> done(seen)
                    // Vừa bấm đi trong lúc đang tải: để lần sau, và không nhớ dấu của gói chưa dùng.
                    is PackSource.Result.New -> if (driving) end(DRIVING) else Roads.importPack(app, { r.bytes.inputStream() }, guard = true) { error ->
                        if (error == null) done(r.tag) else {
                            // GitHub có trả lời, chỉ là gói không dùng được: đợi đủ nhịp rồi hãy tải lại cả gói.
                            if (mine == round && error != Roads.PACK_CHANGED) prefs(app).edit().putLong("answered", System.currentTimeMillis()).apply()
                            end(Trouble("Gói mới chưa dùng được: $error", keep = error != Roads.PACK_CHANGED))
                        }
                    }
                }
            }
        }
    }
}
