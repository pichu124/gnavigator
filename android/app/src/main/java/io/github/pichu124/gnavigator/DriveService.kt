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
import io.github.pichu124.gnavigator.link.NearbyMap
import io.github.pichu124.gnavigator.link.WatchLink
import io.github.pichu124.gnavigator.route.GoogleLine
import io.github.pichu124.gnavigator.route.NavSession
import io.github.pichu124.gnavigator.route.Route
import io.github.pichu124.gnavigator.safety.DemoDrive
import io.github.pichu124.gnavigator.safety.Fix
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
    private val mapThread by lazy { Executors.newSingleThreadExecutor() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // Lệnh dừng tới bằng startService khi dịch vụ đang chạy, nên không cần startForeground.
            declined = guided
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (e: Exception) {
            failed(this, e, intent?.getBooleanExtra(EXTRA_AUTO, false) ?: false)
            stopSelf()
            return START_NOT_STICKY
        }
        getSystemService(NotificationManager::class.java).cancel(REMINDER_ID)
        val isDemo = intent?.getBooleanExtra(EXTRA_DEMO, false) ?: false
        if (active) {
            // Đang chạy mà có chuyến mới: chỉ đổi nguồn vị trí, không tắt đi bật lại.
            if (engine != null) useSource(isDemo)
            return START_NOT_STICKY
        }
        active = true
        running = true
        auto = intent?.getBooleanExtra(EXTRA_AUTO, false) ?: false
        fixes = 0
        state = "đang nạp dữ liệu đường"
        WatchLink.start(this)
        voice = Voice(this)
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gnav:drive").apply { acquire(WAKE_LOCK_MAX_MS) }
        Roads.load(this) { data ->
            if (!active) return@load
            prepare(data)
            nearby = NearbyMap(data, WatchLink.relay::mapWaiting, WatchLink.relay::linkMs, far = { WatchLink.drawsFar })
            useSource(isDemo)
        }
        return START_NOT_STICKY
    }

    /** Phần cảnh báo cho loại xe đang chọn. */
    private fun prepare(data: RoadData) {
        val vehicle = Roads.vehicle(this)
        engine = SafetyEngine(data, vehicle, WatchLink::offer).apply {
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
                handler.post { if (isDemo && demoRoute == null) startDemo(route) } // trong lúc tìm có thể đã đổi sang đi thật
            }.start()
        } else {
            requestLocation()
        }
    }

    private fun requestLocation() {
        if (feed.start()) {
            state = "đang chạy"
            tripFrom = "${if (auto) "tự bật" else "bật bằng tay"} từ ${clock()}"
            WatchLink.relay.resetTimes()
            handler.post(keeper)
        } else {
            state = "thiếu quyền vị trí"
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
            handler.postDelayed(this, KEEP_EVERY_MS)
        }
    }

    private fun endTrip() {
        handler.removeCallbacks(keeper)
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
        // Đổi loại xe lúc cảnh báo đang chạy (như khi chọn nơi đến): giới hạn, đường cấm và biển báo phải theo xe mới.
        if (engine != null && engine?.vehicle != Roads.vehicle(this)) {
            Roads.data?.let(::prepare)
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification())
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
        for (cut in map.due(fix.lat, fix.lon, e.heading, e.speedKmh)) mapThread.execute {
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

    private fun notification(): Notification {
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
            .setContentTitle(if (Navigator.active) "Đang dẫn đường tới ${Navigator.destinationName}" else "Đang cảnh báo tốc độ và camera")
            .setContentText("Loại xe: ${Roads.vehicle(this).label}")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Dừng", stop).build())
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "drive"
        private const val NOTIFICATION_ID = 1
        private const val REMINDER = "remind"
        private const val REMINDER_ID = 2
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
                .setContentIntent(PendingIntent.getActivity(c, 2, Intent(c, HomeActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .build())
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
        fun onGuidance(c: Context) {
            guided = true
            main.removeCallbacks(leave)
            startIfAllowed(c)
        }

        private fun startIfAllowed(c: Context) {
            // App đang dẫn bằng tuyến riêng thì dịch vụ đã chạy sẵn.
            if (running || declined || Navigator.active) return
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
            main.removeCallbacks(leave)
            leave = Runnable {
                guided = false
                tried = false
                declined = false
                app.getSystemService(NotificationManager::class.java).cancel(REMINDER_ID)
                // Đang đi tuyến riêng của app thì để tuyến đó dừng dịch vụ khi xong.
                if (running && auto) if (Navigator.active) Navigator.ownService() else stop(app)
            }
            main.postDelayed(leave, LEAVE_MS)
        }
    }
}
