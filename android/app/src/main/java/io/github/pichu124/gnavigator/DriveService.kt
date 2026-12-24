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
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import io.github.pichu124.gnavigator.link.WatchLink
import io.github.pichu124.gnavigator.route.GoogleLine
import io.github.pichu124.gnavigator.route.NavSession
import io.github.pichu124.gnavigator.route.Route
import io.github.pichu124.gnavigator.safety.DemoDrive
import io.github.pichu124.gnavigator.safety.Fix
import io.github.pichu124.gnavigator.safety.SafetyEngine

/**
 * Dịch vụ tiền cảnh trong lúc lái: lấy vị trí mỗi giây, chạy SafetyEngine, gửi biển tốc độ, cảnh báo
 * và camera sang đồng hồ. Không cần đặt điểm đến. Vị trí chỉ dùng trong máy, không ghi ra tệp.
 */
class DriveService : Service() {
    private val handler by lazy { Handler(mainLooper) }
    private val listener = LocationListener { onLocation(it) }
    private var wakeLock: PowerManager.WakeLock? = null
    private var active = false
    private var demo: Iterator<Fix>? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // Lệnh dừng tới bằng startService khi dịch vụ đang chạy, nên không cần startForeground.
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (e: Exception) {
            state = "không bật được: ${e.javaClass.simpleName}"
            stopSelf()
            return START_NOT_STICKY
        }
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
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gnav:drive").apply { acquire(WAKE_LOCK_MAX_MS) }
        Roads.load(this) { data ->
            if (!active) return@load
            val vehicle = Roads.vehicle(this)
            engine = SafetyEngine(data, vehicle, WatchLink::offer)
            Navigator.graph(this) { g -> if (active && g != null) line = GoogleLine(g, vehicle, WatchLink::offer) { countCorner(this, it) } }
            useSource(isDemo)
        }
        return START_NOT_STICKY
    }

    /** Vị trí lấy từ đâu: chạy giả theo tuyến, chạy giả qua một camera, hay GPS thật. */
    private fun useSource(isDemo: Boolean) {
        handler.removeCallbacks(demoTick)
        getSystemService(LocationManager::class.java).removeUpdates(listener)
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
                handler.post { startDemo(route) }
            }.start()
        } else {
            requestLocation()
        }
    }

    private fun requestLocation() {
        val lm = getSystemService(LocationManager::class.java)
        try {
            if (Build.VERSION.SDK_INT >= 31 && LocationManager.FUSED_PROVIDER in lm.allProviders) {
                val request = LocationRequest.Builder(INTERVAL_MS).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build()
                lm.requestLocationUpdates(LocationManager.FUSED_PROVIDER, request, mainExecutor, listener)
            } else {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, INTERVAL_MS, 0f, listener, mainLooper)
            }
            state = "đang chạy"
        } catch (e: SecurityException) {
            state = "thiếu quyền vị trí"
            stopSelf()
        }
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

    private fun onLocation(loc: Location) = onFix(Fix(
        loc.latitude, loc.longitude, loc.elapsedRealtimeNanos / 1_000_000,
        if (loc.hasSpeed()) loc.speed.toDouble() else null,
        if (loc.hasBearing()) loc.bearing.toDouble() else null,
        if (loc.hasAccuracy()) loc.accuracy.toDouble() else 100.0,
    ))

    private fun onFix(fix: Fix) {
        fixes++
        watcher?.invoke(fix)
        Navigator.onFix(this, fix)
        lastAccuracyM = fix.accuracyM.toInt()
        engine?.onFix(fix)
        if (Navigator.active) line?.forget() else line?.onFix(fix)
    }

    override fun onDestroy() {
        if (active) {
            active = false
            running = false
            demoRoute = null
            Navigator.stop(this) // dịch vụ bị dừng thì không còn vị trí để dẫn đường
            getSystemService(LocationManager::class.java).removeUpdates(listener)
            handler.removeCallbacksAndMessages(null)
            demo = null
            engine = null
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
        @Volatile var lastAccuracyM = -1; private set
        /** Màn hình đang mở nhận từng vị trí để vẽ bản đồ. */
        var watcher: ((Fix) -> Unit)? = null
        private var demoRoute: Route? = null
        val isDemo get() = demoRoute != null
        private var auto = false
        private var autoTried = false

        fun hasLocation(c: Context) =
            c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun hasBackgroundLocation(c: Context) =
            c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun start(c: Context, demo: Boolean = false, auto: Boolean = false, demoRoute: Route? = null) {
            this.demoRoute = demoRoute
            val i = Intent(c, DriveService::class.java).putExtra(EXTRA_DEMO, demo).putExtra(EXTRA_AUTO, auto)
            try {
                c.startForegroundService(i)
            } catch (e: Exception) {
                state = "không bật được: ${e.javaClass.simpleName}"
            }
        }

        fun stop(c: Context) {
            if (running) c.stopService(Intent(c, DriveService::class.java))
        }

        private fun corners(c: Context) = c.getSharedPreferences("corners", Context.MODE_PRIVATE)

        private fun countCorner(c: Context, e: GoogleLine.Event) =
            corners(c).let { it.edit().putInt(e.name, it.getInt(e.name, 0) + 1).apply() }

        /** Từ trước tới nay: gặp bao nhiêu chỗ rẽ, vẽ được bao nhiêu, xe có đi đúng đường đã vẽ không. */
        fun cornerCounts(c: Context) = GoogleLine.Event.entries.joinToString(", ") { "${corners(c).getInt(it.name, 0)} ${it.label}" }

        /** Google Maps đang dẫn đường: tự bật, mỗi chuyến thử một lần. Cần quyền vị trí "Luôn cho phép". */
        fun onGuidance(c: Context) {
            if (running || autoTried) return
            autoTried = true
            if (hasLocation(c) && hasBackgroundLocation(c)) start(c, auto = true)
        }

        /** Hết dẫn đường: chỉ dừng nếu trước đó tự bật. */
        fun onGuidanceEnded(c: Context) {
            autoTried = false
            if (auto && !Navigator.active) stop(c)
        }
    }
}
