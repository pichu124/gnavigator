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
import android.os.IBinder

/**
 * Dịch vụ tiền cảnh trong lúc ghi chuyến: giữ app không bị ColorOS tắt và ghi vị trí.
 * Dùng PASSIVE_PROVIDER: chỉ nhận vị trí mà Google Maps đã lấy, không bật GPS thêm.
 */
class TripService : Service() {
    private val listener = LocationListener { loc -> Recorder.get(this).log(locationRecord(loc)) }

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
        } catch (e: SecurityException) {
            Recorder.get(this).log(mapOf("type" to "error", "where" to "TripService", "error" to e.toString()))
            stopSelf()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        getSystemService(LocationManager::class.java).removeUpdates(listener)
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
    }
}
