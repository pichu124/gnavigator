package io.github.pichu124.gnavigator

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.widget.Toast
import io.github.pichu124.gnavigator.link.NearbyMap
import io.github.pichu124.gnavigator.link.WatchLink
import io.github.pichu124.gnavigator.route.GoogleLine
import io.github.pichu124.gnavigator.route.NavSession
import io.github.pichu124.gnavigator.route.Route
import io.github.pichu124.gnavigator.safety.Comeback
import io.github.pichu124.gnavigator.safety.DemoDrive
import io.github.pichu124.gnavigator.safety.DriveWatch
import io.github.pichu124.gnavigator.safety.Fix
import io.github.pichu124.gnavigator.safety.NewTrip
import io.github.pichu124.gnavigator.safety.RoadData
import io.github.pichu124.gnavigator.safety.SafetyEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Dịch vụ tiền cảnh trong lúc lái: lấy vị trí mỗi giây, chạy SafetyEngine, gửi biển tốc độ, cảnh báo
 * camera và mảnh bản đồ quanh xe sang đồng hồ. Không cần đặt điểm đến. Vị trí chỉ gửi sang đồng hồ,
 * không ghi ra tệp.
 */
class DriveService : Service() {
    private val handler by lazy { Handler(mainLooper) }
    private val feed by lazy { PositionFeed(this, ::onFix) }
    private var tripFrom: String? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var active = false
    private var demo: Iterator<Fix>? = null
    private var nearby: NearbyMap? = null
    private var voice: Voice? = null
    private var watch: DriveWatch? = null
    /** Chữ đang hiện ở thông báo thường trực, để chỉ đăng lại khi đổi. */
    private var shownText: Pair<String, String>? = null
    /** Android vừa dựng lại dịch vụ sau khi app bị đóng giữa chuyến. */
    private var cameBack = false
    private val mapThread by lazy { Executors.newSingleThreadExecutor() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // Lệnh dừng tới bằng startService khi dịch vụ đang chạy, nên không cần startForeground.
            declined = guided
            clearAlive(this)
            stopSelf()
            return START_NOT_STICKY
        }
        val back = intent == null
        try {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (e: Exception) {
            failed(this, e, intent?.getBooleanExtra(EXTRA_AUTO, false) ?: false)
            if (back) { if (Comeback.decide(aliveAt(this), System.currentTimeMillis(), 0) != Comeback.Do.NOTHING) tellCut(this) }
            else if (intent?.getBooleanExtra(EXTRA_AGAIN, false) == true) tellCut(this, openApp = true)
            stopSelf()
            return START_NOT_STICKY
        }
        if (back && !hasBackgroundLocation(this) && Comeback.decide(aliveAt(this), System.currentTimeMillis(), 0) != Comeback.Do.NOTHING) {
            // Quyền "khi dùng app" thì dịch vụ dựng lại từ phía sau chạy mà không nhận được vị trí.
            tellCut(this, openApp = true)
            stopSelf()
            return START_NOT_STICKY
        }
        if (back && !mayComeBack()) {
            stopSelf()
            return START_NOT_STICKY
        }
        getSystemService(NotificationManager::class.java).run {
            cancel(REMINDER_ID)
            cancel(NOTICE_ID)
        }
        val isDemo = intent?.getBooleanExtra(EXTRA_DEMO, false) ?: false
        if (active) {
            // Đang chạy mà có chuyến mới: chỉ đổi nguồn vị trí, không tắt đi bật lại.
            if (engine != null) useSource(isDemo)
            return stickiness()
        }
        active = true
        running = true
        auto = when {
            back -> prefs(this).getBoolean(ALIVE_AUTO, false)
            intent?.getBooleanExtra(EXTRA_AGAIN, false) == true -> guided && WatchLink.hud.guiding // như bấm bật trong app
            else -> intent?.getBooleanExtra(EXTRA_AUTO, false) ?: false
        }
        cameBack = back
        if (back) {
            tellLostRoute()
            // Google Maps có thể đã dẫn xong lúc app bị đóng: không thấy thông báo dẫn đường nào nữa thì vẫn phải tự dừng.
            if (auto && !guided) onGuidanceEnded(this)
        }
        if (!Companion.isDemo) markAlive()
        fixes = 0
        state = "đang nạp dữ liệu đường"
        WatchLink.start(this)
        voice = Voice(this)
        WatchLink.onLeft = { if (!Companion.isDemo && Voice.isOn(this)) voice?.say("Đồng hồ đã thoát, không còn rung") }
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gnav:drive").apply { acquire(WAKE_LOCK_MAX_MS) }
        Roads.load(this, onFail = ::roadsFailed) { data ->
            if (!active) return@load
            prepare(data)
            nearby = NearbyMap(data, WatchLink.relay::mapWaiting, WatchLink.relay::linkMs, far = { WatchLink.drawsFar },
                focus = WatchLink.relay::watchedLayer, partial = { WatchLink.relay.mapFocus != null }, firstWaiting = WatchLink.relay::mapFirstWaiting)
            useSource(isDemo)
        }
        return stickiness()
    }

    /** Chuyến thật bị máy đóng thì nhờ Android dựng lại; chạy thử thì thôi. */
    private fun stickiness() = if (Companion.isDemo) START_NOT_STICKY else START_STICKY

    /** Được dựng lại: có nên chạy tiếp chuyến bị cắt không. Không chạy tiếp mà chuyến còn mới thì nói cho biết. */
    private fun mayComeBack(): Boolean {
        val p = prefs(this)
        val now = System.currentTimeMillis()
        val alive = aliveAt(this) ?: return false
        val restarts = Comeback.count(p.getInt(RESTARTS, 0), p.getLong(RESTARTED_AT, 0), now)
        p.edit().putInt(RESTARTS, restarts).putLong(RESTARTED_AT, now).apply()
        return when (Comeback.decide(alive, now, restarts)) {
            Comeback.Do.RESUME -> true
            Comeback.Do.TELL -> false.also { tellCut(this) }
            Comeback.Do.NOTHING -> false.also { clearAlive(this) }
        }
    }

    /** Tuyến riêng của app chỉ nằm trong bộ nhớ nên mất cùng app. */
    private fun tellLostRoute() {
        val to = prefs(this).getString(ALIVE_TO, null) ?: return
        notice(this, "Đã mất chuyến dẫn đường tới $to", "Máy đã đóng app giữa chuyến. Cảnh báo chạy tiếp; chạm để chỉ đường lại.", openApp(this))
    }

    private fun roadsFailed() {
        if (!active) return
        state = "không nạp được dữ liệu đường"
        broken = true
        Toast.makeText(applicationContext, "Không nạp được dữ liệu đường, cảnh báo chưa bật.", Toast.LENGTH_LONG).show()
        notice(this, "Cảnh báo tốc độ chưa bật", "Không nạp được dữ liệu đường. Chạm để mở app rồi bật lại.", openApp(this))
        stopSelf()
    }

    private fun markAlive() {
        prefs(this).edit().putLong(ALIVE_AT, System.currentTimeMillis()).putBoolean(ALIVE_AUTO, auto)
            .putString(ALIVE_TO, if (Navigator.active) Navigator.destinationName else null).remove(ALIVE_TOLD).apply()
    }

    /** Phần cảnh báo cho loại xe đang chọn. */
    private fun prepare(data: RoadData) {
        val vehicle = Roads.vehicle(this)
        engine = SafetyEngine(data, vehicle, WatchLink::offer).apply {
            linkMs = WatchLink.relay::linkMs
            speak = { if (Voice.isOn(this@DriveService)) voice?.say(it.text) }
        }
        line?.clear(counted = false)
        line = null
        Navigator.graph(this) { g ->
            if (active && g != null && engine?.vehicle == vehicle) line = GoogleLine(g, vehicle, WatchLink::offer) { countCorner(this, it) }
        }
    }

    /** Vị trí lấy từ đâu: chạy giả theo tuyến, chạy giả qua một camera, hay GPS thật. */
    private fun useSource(isDemo: Boolean) {
        handler.removeCallbacks(demoTick)
        endTrip()
        feed.stop()
        val along = demoRoute
        if (along != null) {
            state = "chạy thử theo tuyến"
            demo = NavSession.simulate(along, SystemClock.elapsedRealtime(), DEMO_KMH).iterator()
            handler.post(demoTick)
        } else if (isDemo) {
            state = "đang tìm đường để chạy thử"
            val data = Roads.data ?: return
            val vehicle = Roads.vehicle(this)
            Thread {
                val route = DemoDrive.route(data, vehicle)
                handler.post { if (Companion.isDemo && demoRoute == null) startDemo(route) } // trong lúc tìm có thể đã đổi sang đi thật
            }.start()
        } else {
            requestLocation()
        }
    }

    private fun requestLocation() {
        if (feed.start()) {
            state = "đang chạy"
            if (cameBack) WatchLink.tripResumed(auto) else if (auto) WatchLink.tripStarted()
            tripFrom = "${if (auto) "tự bật" else "bật bằng tay"} từ ${clock()}"
            WatchLink.relay.resetTimes()
            handler.post(keeper)
            watch = DriveWatch(SystemClock.elapsedRealtime())
            handler.post(pulse)
        } else {
            state = "thiếu quyền vị trí"
            if (cameBack) tellCut(this, openApp = true)
            stopSelf()
        }
    }

    /** Giữ lại vài con số của chuyến (không có toạ độ) để sau chuyến còn xem được app có nhận đủ vị trí không. */
    private fun keepTrip() {
        val from = tripFrom ?: return
        prefs(this).edit().putString(TRIP, "$from: ${feed.mixer.summary(SystemClock.elapsedRealtime())}")
            .putString(SENDS, WatchLink.relay.times()).apply()
    }

    private val keeper = object : Runnable {
        override fun run() {
            keepTrip()
            markAlive()
            handler.postDelayed(this, KEEP_EVERY_MS)
        }
    }

    /** Vị trí ngừng tới thì không còn ai gọi [onFix], nên phải có nhịp riêng để biết là đã mất. */
    private val pulse = object : Runnable {
        override fun run() {
            val w = watch ?: return
            val now = SystemClock.elapsedRealtime()
            val on = feed.switchedOn
            gpsLost = w.tick(now, on)
            if (gpsLost) engine?.lostFix(now) // đã xoá rồi thì không phát thêm gì
            locationOff = gpsLost && !on
            refreshNotification()
            if (w.forgotten(now, guided || Navigator.active || WatchLink.hud.guiding)) {
                state = "tự dừng vì xe đứng yên"
                notice(this@DriveService, "Đã tự tắt cảnh báo tốc độ và camera",
                    "Không thấy xe di chuyển trong ${DriveWatch.FORGOTTEN_MS / 60_000} phút. Chạm để bật lại.", startAgain(this@DriveService))
                stopSelf()
                return
            }
            handler.postDelayed(this, PULSE_MS)
        }
    }

    private fun endTrip() {
        clearAlive(this)
        handler.removeCallbacks(keeper)
        handler.removeCallbacks(pulse)
        watch = null
        gpsLost = false
        locationOff = false
        tripFrom = tripFrom?.let { "$it tới ${clock("HH:mm")}" }
        keepTrip()
        tripFrom = null
    }

    private fun startDemo(route: DemoDrive.Route?) {
        if (!active) return
        if (route == null) {
            state = "không tìm được đường để chạy thử"
            stopSelf()
            return
        }
        state = "chạy thử trên ${route.road}"
        demo = DemoDrive.fixes(route, SystemClock.elapsedRealtime()).iterator()
        handler.post(demoTick)
    }

    private val demoTick = object : Runnable {
        override fun run() {
            val it = demo ?: return
            if (!it.hasNext()) {
                state = "chạy thử xong"
                stopSelf()
                return
            }
            onFix(it.next())
            handler.postDelayed(this, INTERVAL_MS)
        }
    }

    private fun onFix(fix: Fix) {
        fixes++
        if (watch?.onFix(fix, SystemClock.elapsedRealtime()) == true) {
            gpsLost = false
            locationOff = false
            refreshNotification()
        }
        // Đổi loại xe lúc cảnh báo đang chạy (như khi chọn nơi đến): giới hạn, đường cấm và biển báo phải theo xe mới.
        if (engine != null && engine?.vehicle != Roads.vehicle(this)) {
            Roads.data?.let(::prepare)
            refreshNotification()
        }
        Navigator.onFix(this, fix)
        lastAccuracyM = fix.accuracyM.toInt()
        if (Navigator.active) line?.forget() else line?.onFix(fix)
        watcher?.invoke(fix) // sau khi đã biết xe ở đâu trên tuyến
        engine?.planned = Navigator.planned ?: line?.planned
        engine?.speaksMaybe = Voice.readsMaybe(this)
        engine?.onFix(fix)
        sendMap(fix)
    }

    /** Cắt bản đồ mất vài chục ms nên làm ở luồng riêng. */
    private fun sendMap(fix: Fix) {
        val map = nearby ?: return
        val e = engine ?: return
        if (!WatchLink.drawsMap) return
        if (WatchLink.takeFirstMap()) map.startOver()
        for (cut in map.due(fix.lat, fix.lon, e.heading, e.speedKmh, e.planned)) mapThread.execute {
            val messages = map.messages(cut)
            handler.post { if (active) messages.forEach(WatchLink::offer) }
        }
    }

    override fun onDestroy() {
        if (active) {
            active = false
            running = false
            demoRoute = null
            isDemo = false
            Navigator.stop(this) // dịch vụ bị dừng thì không còn vị trí để dẫn đường
            endTrip()
            WatchLink.tripEnded()
            WatchLink.onLeft = null
            feed.stop()
            handler.removeCallbacksAndMessages(null)
            demo = null
            engine = null
            nearby = null
            voice?.close()
            voice = null
            mapThread.shutdown()
            line?.clear(counted = false)
            line = null
            wakeLock?.let { if (it.isHeld) it.release() }
            WatchLink.offer(mapOf("v" to Protocol.VERSION, "k" to "c", "x" to "stop"))
            if (state == "đang chạy") state = "đã dừng"
        }
        super.onDestroy()
    }

    private fun refreshNotification() {
        if (words() != shownText) getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
    }

    private fun words(): Pair<String, String> = when {
        locationOff -> "Vị trí đang tắt, chưa cảnh báo được" to "Bật Vị trí của máy thì cảnh báo tự chạy tiếp."
        gpsLost -> "Mất GPS, chưa cảnh báo được" to "Có lại GPS thì cảnh báo tự chạy tiếp."
        else -> (if (Navigator.active) "Đang dẫn đường tới ${Navigator.destinationName}" else "Đang cảnh báo tốc độ và camera") to
            "Loại xe: ${Roads.vehicle(this).label}"
    }

    private fun notification(): Notification {
        val (title, text) = words().also { shownText = it }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Đang lái", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, HomeActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, DriveService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_navigation)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Dừng", stop).build())
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "drive"
        private const val NOTIFICATION_ID = 1
        private const val REMINDER = "remind"
        private const val REMINDER_ID = 3 // 2 là thông báo của Updater
        private const val NOTICE_ID = 4
        // Chuyến thật đang chạy, để khi app bị đóng giữa chừng còn biết. Dừng đàng hoàng thì xoá.
        private const val ALIVE_AT = "alive_at"
        private const val ALIVE_AUTO = "alive_auto"
        private const val ALIVE_TO = "alive_to"
        private const val ALIVE_TOLD = "alive_told"
        private const val RESTARTS = "restarts"
        private const val RESTARTED_AT = "restarted_at"
        private const val CUT_WAIT_MS = 10_000L
        private const val PULSE_MS = 3_000L
        private const val EXTRA_AGAIN = "again"
        private const val TRIP = "trip"
        private const val SENDS = "sends"
        private const val AUTO = "auto"
        private const val KEEP_EVERY_MS = 15_000L
        private const val LEAVE_MS = 120_000L
        private const val ACTION_STOP = "stop"
        private const val EXTRA_AUTO = "auto"
        private const val EXTRA_DEMO = "demo"
        private const val INTERVAL_MS = 1_000L
        private const val DEMO_KMH = 40.0
        private const val WAKE_LOCK_MAX_MS = 4 * 60 * 60 * 1000L

        @Volatile var running = false; private set
        @Volatile var state = "chưa chạy"; private set
        @Volatile var engine: SafetyEngine? = null; private set
        /** Vẽ góc rẽ trên bản đồ khi Google Maps dẫn đường; chỉ dùng ở luồng chính. */
        var line: GoogleLine? = null; private set
        @Volatile var fixes = 0; private set
        /** Đang chạy mà không có vị trí dùng được (hầm, tắt Vị trí). */
        @Volatile var gpsLost = false; private set
        /** [gpsLost] vì công tắc Vị trí của máy đang tắt. */
        @Volatile var locationOff = false; private set
        @Volatile var lastAccuracyM = -1; private set
        /** Màn hình đang mở nhận từng vị trí để vẽ bản đồ. */
        var watcher: ((Fix) -> Unit)? = null
        private var demoRoute: Route? = null
        /** Đang chạy giả (dọc tuyến hoặc qua một camera), không phải GPS thật. */
        var isDemo = false; private set
        private var auto = false
        /**
         * Đang trong một chuyến có Google Maps dẫn, tính cả [LEAVE_MS] sau khi thông báo dẫn đường mất. Chỉ NavListener
         * đổi: "Gửi thử sang đồng hồ" cũng hiện chỉ dẫn mà không phải chuyến thật.
         */
        private var guided = false
        /** Đã thử tự bật từ phía sau trong chuyến này. */
        private var tried = false
        /** Đã bấm Dừng trong chuyến này: không tự bật lại nữa. */
        private var declined = false
        /** Không nạp được dữ liệu đường: đừng tự bật rồi hỏng lặp lại theo từng chỉ dẫn của Google Maps. */
        private var broken = false
        /** Quãng còn lại Google Maps báo lần gần nhất; [gone]: từ đó tới giờ thông báo dẫn đường đã mất. */
        private var leftM: Int? = null
        private var gone = false
        private val main = Handler(Looper.getMainLooper())
        private var leave = Runnable {}

        fun hasLocation(c: Context) =
            c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun hasBackgroundLocation(c: Context) =
            c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

        /** Android có để app này bật dịch vụ từ phía sau không (được miễn tiết kiệm pin). */
        fun mayStartBehind(c: Context) = c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)

        private fun prefs(c: Context) = c.getSharedPreferences("drive", Context.MODE_PRIVATE)
        private fun clock(pattern: String = "dd/MM HH:mm") = SimpleDateFormat(pattern, Locale.US).format(Date())

        /** Chuyến gần nhất nhận được bao nhiêu vị trí. */
        fun lastTrip(c: Context): String = prefs(c).getString(TRIP, null) ?: "chưa có"
        /** Chuyến gần nhất gửi sang đồng hồ mất bao lâu, theo loại thông điệp. */
        fun lastSends(c: Context): String = prefs(c).getString(SENDS, null)?.ifEmpty { null } ?: "chưa có"
        /** Lần gần nhất tự bật từ phía sau mà không được, và vì sao. */
        fun lastRefusal(c: Context): String = prefs(c).getString(AUTO, null) ?: "chưa bị lần nào"

        private fun failed(c: Context, e: Exception, auto: Boolean) {
            state = "không bật được: ${e.javaClass.simpleName}"
            if (auto) refused(c, e.javaClass.simpleName)
        }

        /** Không tự bật được: ghi lại, và nhắc bằng một thông báo. Chạm vào thì app mở ra và bật được ngay. */
        private fun refused(c: Context, why: String) {
            prefs(c).edit().putString(AUTO, "${clock()}, $why").apply()
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(REMINDER, "Nhắc bật cảnh báo", NotificationManager.IMPORTANCE_DEFAULT))
            nm.notify(REMINDER_ID, Notification.Builder(c, REMINDER)
                .setSmallIcon(R.drawable.ic_navigation)
                .setContentTitle("Cảnh báo tốc độ chưa bật")
                .setContentText("Google Maps đang dẫn đường. Chạm để bật cảnh báo tốc độ và camera.")
                .setContentIntent(openApp(c))
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .build())
        }

        private fun openApp(c: Context) =
            PendingIntent.getActivity(c, 2, Intent(c, HomeActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

        /** Chạm vào thông báo là bật lại luôn; thiếu quyền vị trí thì phải mở app để xin. */
        private fun startAgain(c: Context) = if (!hasLocation(c)) openApp(c) else
            PendingIntent.getForegroundService(c, 3, Intent(c, DriveService::class.java).putExtra(EXTRA_AGAIN, true), PendingIntent.FLAG_IMMUTABLE)

        private fun notice(c: Context, title: String, text: String, tap: PendingIntent) {
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(REMINDER, "Nhắc bật cảnh báo", NotificationManager.IMPORTANCE_DEFAULT))
            nm.notify(NOTICE_ID, Notification.Builder(c, REMINDER)
                .setSmallIcon(R.drawable.ic_navigation)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(tap)
                .setAutoCancel(true)
                .build())
        }

        private fun aliveAt(c: Context) = prefs(c).getLong(ALIVE_AT, 0).takeIf { it > 0 }

        private fun clearAlive(c: Context) =
            prefs(c).edit().remove(ALIVE_AT).remove(ALIVE_AUTO).remove(ALIVE_TO).remove(ALIVE_TOLD).apply()

        private fun tellCut(c: Context, openApp: Boolean = false) {
            c.getSystemService(NotificationManager::class.java).cancel(REMINDER_ID) // một việc thì một thông báo
            val to = prefs(c).getString(ALIVE_TO, null)
            notice(c, "Cảnh báo đã tắt giữa chuyến", "Máy đã đóng app. Chạm để bật lại." +
                (if (to != null) " Chuyến dẫn đường tới $to cũng đã mất." else ""), if (openApp) openApp(c) else startAgain(c))
            clearAlive(c)
        }

        /**
         * App vừa được gọi dậy từ phía sau: nếu trước đó bị đóng giữa chuyến mà Android không dựng lại dịch vụ thì nói cho
         * biết. Đợi một lúc, vì dịch vụ có thể đang được dựng lại; và giữ dấu, để dựng lại muộn vẫn chạy tiếp được.
         */
        fun checkCut(c: Context) {
            val app = c.applicationContext
            main.postDelayed({
                val at = aliveAt(app)
                if (running || at == null || prefs(app).getBoolean(ALIVE_TOLD, false)) return@postDelayed
                if (Comeback.decide(at, System.currentTimeMillis(), 0) == Comeback.Do.NOTHING) return@postDelayed clearAlive(app)
                val to = prefs(app).getString(ALIVE_TO, null)
                val auto = prefs(app).getBoolean(ALIVE_AUTO, false)
                tellCut(app)
                prefs(app).edit().putLong(ALIVE_AT, at).putString(ALIVE_TO, to).putBoolean(ALIVE_AUTO, auto).putBoolean(ALIVE_TOLD, true).apply()
            }, CUT_WAIT_MS)
        }

        fun start(c: Context, demo: Boolean = false, auto: Boolean = false, demoRoute: Route? = null) {
            this.demoRoute = demoRoute
            isDemo = demo || demoRoute != null
            val i = Intent(c, DriveService::class.java).putExtra(EXTRA_DEMO, demo).putExtra(EXTRA_AUTO, auto)
            try {
                c.startForegroundService(i)
            } catch (e: Exception) {
                failed(c, e, auto)
            }
        }

        fun stop(c: Context) {
            if (running) c.stopService(Intent(c, DriveService::class.java))
        }

        /** Bấm Dừng: nếu Google Maps vẫn đang dẫn thì không tự bật lại trong chuyến đó. */
        fun stopByHand(c: Context) {
            declined = guided
            clearAlive(c)
            stop(c)
        }

        /** Bấm bật: nếu Google Maps đang dẫn thì cũng tự dừng khi hết chuyến. */
        fun startByHand(c: Context) = start(c, auto = guided && WatchLink.hud.guiding)

        /** Tuyến riêng của app đã xong: dừng, trừ khi Google Maps còn đang dẫn thì chạy tiếp theo chuyến đó. */
        fun release(c: Context) {
            if (guided && !isDemo) auto = true else stop(c)
        }

        private fun corners(c: Context) = c.getSharedPreferences("corners", Context.MODE_PRIVATE)

        private fun countCorner(c: Context, e: GoogleLine.Event) =
            corners(c).let { it.edit().putInt(e.name, it.getInt(e.name, 0) + 1).apply() }

        /** Từ trước tới nay: gặp bao nhiêu chỗ rẽ, vẽ được bao nhiêu, xe có đi đúng đường đã vẽ không. */
        fun cornerCounts(c: Context) = GoogleLine.Event.entries.joinToString(", ") { "${corners(c).getInt(it.name, 0)} ${it.label}" }

        /**
         * Google Maps đang dẫn đường: tự bật. Khi app đang hiện trên màn hình thì lúc nào cũng bật được. Khi app ở
         * phía sau, Android đòi quyền vị trí "Luôn cho phép" và miễn tiết kiệm pin, nên chỉ thử một lần mỗi chuyến.
         */
        fun onGuidance(c: Context, remainM: Int? = null) {
            // Vừa xong một chuyến đã bấm Dừng mà đi tiếp chuyến khác ngay: đừng coi là vẫn chuyến cũ.
            if (gone && NewTrip.isNew(leftM, remainM)) forgetStop()
            gone = false
            if (remainM != null) leftM = remainM
            // Cảnh báo đã bật bằng tay từ trước: đây mới là lúc chuyến bắt đầu. Chưa bật thì lúc tự bật sẽ gọi.
            if (!guided && running && !isDemo) WatchLink.tripStarted()
            guided = true
            main.removeCallbacks(leave)
            startIfAllowed(c)
        }

        /** Google Maps báo bắt đầu một chuyến. Chuyến cũ còn đang dẫn thì thôi: có thể chỉ là thông báo đăng lại. */
        fun onTripStarting() {
            if (gone) forgetStop()
        }

        private fun forgetStop() {
            tried = false
            declined = false
        }

        private fun startIfAllowed(c: Context) {
            // App đang dẫn bằng tuyến riêng thì dịch vụ đã chạy sẵn.
            if (running || declined || Navigator.active || (broken && Roads.data == null)) return
            if (watcher != null && hasLocation(c)) return start(c, auto = true)
            if (tried) return
            tried = true
            when {
                !hasLocation(c) -> refused(c, "chưa có quyền vị trí")
                !hasBackgroundLocation(c) -> refused(c, "quyền vị trí chỉ khi dùng app")
                else -> start(c, auto = true)
            }
        }

        /** App vừa hiện lên màn hình: nếu Google Maps đang dẫn thì bật ngay, không đợi chỉ dẫn kế tiếp. */
        fun onScreen(c: Context) {
            if (guided && WatchLink.hud.guiding) startIfAllowed(c)
        }

        /**
         * Thông báo dẫn đường đã mất. Đợi [LEAVE_MS] rồi mới coi là hết chuyến, vì đổi tuyến giữa chừng thì Google Maps
         * cũng gỡ thông báo rồi đăng lại (có lần sau 65 giây), mà từ phía sau có khi không bật lại được. Hết chuyến thì
         * chỉ dừng nếu trước đó tự bật.
         */
        fun onGuidanceEnded(c: Context) {
            val app = c.applicationContext
            gone = true
            main.removeCallbacks(leave)
            leave = Runnable {
                guided = false
                leftM = null
                tried = false
                declined = false
                broken = false
                app.getSystemService(NotificationManager::class.java).cancel(REMINDER_ID)
                // Đang đi tuyến riêng của app thì để tuyến đó dừng dịch vụ khi xong.
                if (running && auto) if (Navigator.active) Navigator.ownService() else stop(app)
                if (!Navigator.active) WatchLink.tripEnded()
            }
            main.postDelayed(leave, LEAVE_MS)
        }
    }
}
