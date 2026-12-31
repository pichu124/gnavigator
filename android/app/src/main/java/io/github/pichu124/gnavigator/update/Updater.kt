package io.github.pichu124.gnavigator.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import io.github.pichu124.gnavigator.DriveService
import io.github.pichu124.gnavigator.HomeActivity
import io.github.pichu124.gnavigator.ListenerJob
import io.github.pichu124.gnavigator.NavListener
import io.github.pichu124.gnavigator.Navigator
import io.github.pichu124.gnavigator.R
import io.github.pichu124.gnavigator.link.WatchLink
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Tự cập nhật từ bản phát hành `dev` trên GitHub. Mọi hàm gọi từ luồng chính; việc mạng ở luồng nền.
 *
 * An toàn: tải qua HTTPS, đối chiếu SHA-256, và Android chỉ cho cài đè khi cùng khoá ký.
 * Cài xong app bị khởi động lại, nên không bao giờ cài khi đang dẫn đường hay đang cảnh báo.
 */
object Updater {
    enum class Step { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, READY, INSTALLING, FAILED }

    @Volatile var step = Step.IDLE; private set
    @Volatile var latest: UpdateInfo? = null; private set
    @Volatile var percent = 0; private set
    @Volatile var error: String? = null; private set

    /** Chỉ đổi khi thử với máy chủ giả. */
    internal var base = "https://github.com/pichu124/gnavigator/releases/download/dev"
    private const val CHECK_EVERY_MS = 6 * 60 * 60 * 1000L
    private const val JOB_ID = 1
    private const val CHANNEL = "update"
    private const val NOTIFICATION_ID = 2
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Màn hình đang mở của app; bản mới không tự cài lúc đang dùng. */
    var screen: Context? = null
        set(c) {
            field = c
            // App nằm sẵn nhiều ngày thì chỉ hiện lại chứ không mở lại từ đầu.
            if (c != null) PackSync.onAppOpened(c)
        }

    fun currentCode(c: Context) = c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode.toInt()
    fun currentName(c: Context) = c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: ""

    private fun prefs(c: Context) = c.getSharedPreferences("update", Context.MODE_PRIVATE)
    fun auto(c: Context) = prefs(c).getBoolean("auto", true)
    fun setAuto(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("auto", on).apply()
        schedule(c)
    }

    fun mayInstall(c: Context) = c.packageManager.canRequestPackageInstalls()
    private val working get() = step == Step.CHECKING || step == Step.DOWNLOADING || step == Step.INSTALLING
    private val driving get() = DriveService.running || Navigator.active || WatchLink.hud.guiding

    // --- kiểm tra và tải ---

    /** Khi mở app: xem có bản mới không, tối đa 6 giờ một lần. */
    fun onAppOpened(c: Context) {
        schedule(c)
        ListenerJob.schedule(c)
        NavListener.reconnect(c)
        if (latest == null) remembered(c)
        val now = System.currentTimeMillis()
        val since = now - prefs(c).getLong("checked", 0)
        if (auto(c) && (since < 0 || since > CHECK_EVERY_MS)) check(c)
    }

    /** App vừa khởi động lại: nhớ ra bản mới đã thấy hoặc đã tải lần trước. */
    private fun remembered(c: Context) {
        val info = prefs(c).getString("info", null)?.let(UpdateInfo::parse) ?: return
        if (info.versionCode <= currentCode(c)) return
        latest = info
        step = if (file(c, info).exists()) Step.READY else Step.AVAILABLE
    }

    /** Tải luôn nếu có Wi-Fi và đang bật tự cập nhật. */
    fun check(c: Context, onDone: () -> Unit = {}) {
        if (working) return onDone()
        val app = c.applicationContext
        step = Step.CHECKING
        error = null
        worker.execute {
            val text = runCatching { open("$base/${Download.INFO}").use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
            val info = text?.let(UpdateInfo::parse)
            main.post {
                if (info == null) return@post fail("Chưa kiểm tra được bản mới. Xem lại kết nối mạng rồi thử lại.", onDone)
                prefs(app).edit().putLong("checked", System.currentTimeMillis()).putString("info", text).apply()
                latest = info
                if (info.versionCode <= currentCode(app)) {
                    step = Step.UP_TO_DATE
                    folder(app).deleteRecursively()
                    return@post onDone()
                }
                step = if (file(app, info).exists()) Step.READY else Step.AVAILABLE
                if (step == Step.AVAILABLE && auto(app) && unmetered(app)) download(app, onDone) else onDone()
            }
        }
    }

    private fun download(app: Context, onDone: () -> Unit) {
        step = Step.DOWNLOADING
        percent = 0
        worker.execute {
            val result = runCatching {
                folder(app).deleteRecursively()
                folder(app).mkdirs()
                val part = File(folder(app), "part")
                Download({ open("$base/$it") }).run(part, currentCode(app)) { percent = it }
                    ?.also { (info, _) -> check(part.renameTo(file(app, info))) }
            }
            main.post {
                if (result.isFailure) return@post fail("Tải bản mới chưa xong. Bấm để thử lại.", onDone)
                val got = result.getOrNull()
                if (got != null) {
                    latest = got.first
                    prefs(app).edit().putString("info", got.second).apply()
                }
                step = if (got == null) Step.UP_TO_DATE else Step.READY
                onDone()
            }
        }
    }

    private fun fail(message: String, onDone: () -> Unit) {
        error = message
        step = Step.FAILED
        onDone()
    }

    private fun folder(c: Context) = File(c.cacheDir, "update")
    private fun file(c: Context, i: UpdateInfo) = File(folder(c), "gnavigator-${i.sha256.take(16)}.apk")

    private fun open(url: String): InputStream {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "gnavigator")
        c.useCaches = false
        check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
        return c.inputStream
    }

    private fun unmetered(c: Context): Boolean {
        val cm = c.getSystemService(ConnectivityManager::class.java)
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    }

    // --- cài ---

    /** Bấm "Cập nhật": tải nếu chưa tải, rồi cài. */
    fun install(c: Context) {
        val app = c.applicationContext
        if (working) return
        if (driving) {
            error = "Đang dẫn đường. Kết thúc chuyến đi rồi cập nhật."
            return
        }
        error = null
        val info = latest ?: return check(app)
        if (file(app, info).exists()) commit(app, info)
        else download(app) { latest?.let { if (step == Step.READY && !driving) commit(app, it) } }
    }

    private fun commit(app: Context, info: UpdateInfo) {
        step = Step.INSTALLING
        worker.execute {
            val ok = runCatching {
                val pi = app.packageManager.packageInstaller
                pi.mySessions.forEach { s -> runCatching { pi.abandonSession(s.sessionId) } }
                val apk = file(app, info)
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(app.packageName)
                    setSize(apk.length())
                    if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                val id = pi.createSession(params)
                pi.openSession(id).use { s ->
                    s.openWrite("gnavigator.apk", 0, apk.length()).use { out ->
                        apk.inputStream().use { it.copyTo(out) }
                        s.fsync(out)
                    }
                    // Android điền kết quả vào Intent này nên phải để MUTABLE; đích là lớp cụ thể trong app.
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                    s.commit(PendingIntent.getBroadcast(app, id, Intent(app, UpdateReceiver::class.java).setAction(UpdateReceiver.RESULT), flags).intentSender)
                }
            }
            if (ok.isFailure) main.post { fail("Chưa cài được bản mới. Bấm để thử lại.") {} }
        }
    }

    internal fun onInstallResult(c: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                step = Step.READY
                @Suppress("DEPRECATION") // bản có kiểu chỉ có từ Android 13
                val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                val on = screen
                if (on != null) on.startActivity(confirm) else notifyReady(c)
            }
            PackageInstaller.STATUS_SUCCESS -> step = Step.UP_TO_DATE
            PackageInstaller.STATUS_FAILURE_ABORTED -> step = Step.READY
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                fail("Bản mới không cài đè được lên bản này. Gỡ app rồi cài lại từ trang tải.") {}
            PackageInstaller.STATUS_FAILURE_STORAGE -> fail("Điện thoại sắp hết bộ nhớ. Dọn bớt rồi thử lại.") {}
            else -> fail("Chưa cài được bản mới. Bấm để thử lại.") {}
        }
    }

    // --- chạy ngầm ---

    /** Lịch chung cho app và gói biển báo: còn một thứ đang tự cập nhật thì còn chạy. */
    fun schedule(c: Context) {
        val js = c.getSystemService(JobScheduler::class.java)
        if (!auto(c) && !PackSync.isOn(c)) return js.cancel(JOB_ID)
        // Lịch của bản trước chờ máy nghỉ hẳn, có máy nhiều ngày không tới lượt: đặt lại.
        if (js.getPendingJob(JOB_ID)?.isRequireDeviceIdle == false) return
        js.schedule(JobInfo.Builder(JOB_ID, ComponentName(c, UpdateJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
            .setPeriodic(24 * 60 * 60 * 1000L)
            .setPersisted(true)
            .build())
    }

    /** Mỗi ngày, khi có Wi-Fi: tải, rồi cài nếu đã được phép, máy đang tắt màn hình và không ai đang dùng app. */
    internal fun inBackground(c: Context, onDone: () -> Unit) {
        val app = c.applicationContext
        // Gói trước: cài app xong thì app bị khởi động lại, việc sau đó sẽ dở dang.
        PackSync.check(app) { if (auto(app)) appInBackground(app, onDone) else onDone() }
    }

    private fun appInBackground(app: Context, onDone: () -> Unit) {
        check(app) {
            if (step == Step.READY && screen == null && !driving) {
                val asleep = !app.getSystemService(PowerManager::class.java).isInteractive
                if (asleep && mayInstall(app) && Build.VERSION.SDK_INT >= 31) install(app) else notifyReady(app)
            }
            onDone()
        }
    }

    private fun notifyReady(c: Context) =
        notify(c, "Có bản gnavigator ${latest?.versionName ?: "mới"}", "Đã tải xong. Mở app để cài.")

    internal fun onReplaced(c: Context) {
        folder(c).deleteRecursively()
        schedule(c)
        ListenerJob.schedule(c)
        NavListener.reconnect(c)
        notify(c, "Đã cập nhật gnavigator lên ${currentName(c)}", "Cài đặt và nơi đã lưu vẫn giữ nguyên.")
    }

    internal fun notify(c: Context, title: String, body: String) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Cập nhật app", NotificationManager.IMPORTANCE_LOW))
        nm.notify(NOTIFICATION_ID, Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_system_update)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(c, 2, Intent(c, HomeActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build())
    }
}
