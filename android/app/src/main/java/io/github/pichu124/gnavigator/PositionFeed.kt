package io.github.pichu124.gnavigator

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import io.github.pichu124.gnavigator.safety.Fix
import io.github.pichu124.gnavigator.safety.FixMixer

/**
 * Vị trí mỗi giây, dùng chung cho dịch vụ lái và bản đồ trên màn hình chính. Xin thẳng GPS: xin vị trí kiểu cũ ở
 * nguồn "fused" thì Android hiểu là mức cân bằng pin, máy có thể không bật GPS và bản đồ gần như đứng yên.
 */
class PositionFeed(context: Context, private val onFix: (Fix) -> Unit) {
    private val app = context.applicationContext
    private val lm = app.getSystemService(LocationManager::class.java)
    private val gps = Ear(fromGps = true)
    private val other = Ear(fromGps = false)
    var mixer = FixMixer(SystemClock.elapsedRealtime()); private set

    /** Công tắc Vị trí của máy; tắt thì vẫn xin được nhưng không có vị trí nào tới. */
    val switchedOn get() = lm.isLocationEnabled

    /** false: thiếu quyền vị trí. */
    @SuppressLint("MissingPermission") // thiếu quyền thì báo false
    fun start(): Boolean {
        stop()
        mixer = FixMixer(SystemClock.elapsedRealtime())
        return try {
            if (LocationManager.GPS_PROVIDER in lm.allProviders)
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, INTERVAL_MS, 0f, gps, Looper.getMainLooper())
            if (Build.VERSION.SDK_INT >= 31 && LocationManager.FUSED_PROVIDER in lm.allProviders) {
                val request = LocationRequest.Builder(INTERVAL_MS).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build()
                lm.requestLocationUpdates(LocationManager.FUSED_PROVIDER, request, app.mainExecutor, other)
            }
            true
        } catch (e: SecurityException) {
            stop()
            false
        }
    }

    fun stop() {
        lm.removeUpdates(gps)
        lm.removeUpdates(other)
    }

    private inner class Ear(private val fromGps: Boolean) : LocationListener {
        override fun onLocationChanged(loc: Location) {
            val fix = loc.toFix()
            if (mixer.accept(fix, fromGps, SystemClock.elapsedRealtime())) onFix(fix)
        }

        // Android 10 gọi cả ba hàm này và app sẽ dừng đột ngột nếu thiếu; từ Android 11 có sẵn bản trống.
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
        @Deprecated("Chỉ Android 10 còn gọi") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    private companion object {
        const val INTERVAL_MS = 1_000L
    }
}

fun Location.toFix() = Fix(
    latitude, longitude, elapsedRealtimeNanos / 1_000_000,
    if (hasSpeed()) speed.toDouble() else null,
    if (hasBearing()) bearing.toDouble() else null,
    if (hasAccuracy()) accuracy.toDouble() else 100.0,
)
