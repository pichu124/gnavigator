package io.github.pichu124.gnavigator.notiflog

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.os.Handler
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock

/**
 * Dịch vụ tiền cảnh trong lúc ghi chuyến: giữ app không bị ColorOS tắt và ghi vị trí.
 * Dùng PASSIVE_PROVIDER: chỉ nhận vị trí mà Google Maps đã lấy, không bật GPS thêm.
 *
 * Chuyến thử đầu (ColorOS 16) cho thấy app vẫn bị đóng băng dù có dịch vụ tiền cảnh: mọi thông báo và vị trí
 * đến dồn lúc mở lại app. Vì vậy dịch vụ giữ CPU thức (wake lock một phần) và ghi bản ghi `tick` mỗi 5 giây,
 * kèm trạng thái màn hình, để đo được khi nào app bị đóng băng.
 */
class TripService : Service() {
    private val listener = LocationListener { loc -> Recorder.get(this).log(locationRecord(loc)) }
    private val handler by lazy { Handler(mainLooper) }
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastTick = 0L
    private var started = false

    private val tick = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            val power = getSystemService(PowerManager::class.java)
            Recorder.get(this@TripService).log(linkedMapOf(
                "type" to "tick",
                "gap_ms" to if (lastTick == 0L) null else now - lastTick,
                "screen_on" to power.isInteractive,
                "power_save" to power.isPowerSaveMode,
                "idle" to power.isDeviceIdleMode,
            ))
            lastTick = now
            handler.postDelayed(this, TICK_MS)
        }
    }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Recorder.get(context).log(linkedMapOf("type" to "screen", "action" to intent.action))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Đang ghi chuyến", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("Đang ghi thông báo Google Maps")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        try {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            getSystemService(LocationManager::class.java)
                .requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 0L, 0f, listener, mainLooper)
            if (!started) {
                started = true
                wakeLock = getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gnav:trip")
                    .apply { acquire(WAKE_LOCK_MAX_MS) }
                registerReceiver(screen, IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_USER_PRESENT)
                })
                handler.post(tick)
            }
        } catch (e: SecurityException) {
            Recorder.get(this).log(mapOf("type" to "error", "where" to "TripService", "error" to e.toString()))
            stopSelf()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        getSystemService(LocationManager::class.java).removeUpdates(listener)
        if (started) {
            handler.removeCallbacks(tick)
            unregisterReceiver(screen)
            wakeLock?.let { if (it.isHeld) it.release() }
        }
        super.onDestroy()
    }

    private fun locationRecord(loc: Location): Map<String, Any?> = linkedMapOf(
        "type" to "location",
        "provider" to loc.provider,
        "lat" to loc.latitude,
        "lon" to loc.longitude,
        "acc_m" to if (loc.hasAccuracy()) loc.accuracy else null,
        "speed_mps" to if (loc.hasSpeed()) loc.speed else null,
        "bearing" to if (loc.hasBearing()) loc.bearing else null,
        "alt_m" to if (loc.hasAltitude()) loc.altitude else null,
        "fix_time" to loc.time,
        "fix_elapsed_ms" to loc.elapsedRealtimeNanos / 1_000_000,
    )

    companion object {
        private const val CHANNEL = "trip"
        private const val NOTIFICATION_ID = 1
        private const val TICK_MS = 5_000L
        private const val WAKE_LOCK_MAX_MS = 4 * 60 * 60 * 1000L
    }
}
