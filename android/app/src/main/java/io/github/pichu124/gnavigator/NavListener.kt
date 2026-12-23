package io.github.pichu124.gnavigator

import android.app.Notification
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import io.github.pichu124.gnavigator.gmaps.GuidanceMessage
import io.github.pichu124.gnavigator.gmaps.Maneuver
import io.github.pichu124.gnavigator.gmaps.NavNotification
import io.github.pichu124.gnavigator.gmaps.NotificationFields
import io.github.pichu124.gnavigator.gmaps.TurnAlerts
import io.github.pichu124.gnavigator.link.WatchLink
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/**
 * Đọc thông báo dẫn đường của Google Maps và chuyển sang đồng hồ dưới dạng thông điệp `g`.
 * Không ghi lại nội dung thông báo; chỉ giữ vài bộ đếm để hiện trên màn hình chính.
 */
class NavListener : NotificationListenerService() {
    private val turnAlerts = TurnAlerts()

    override fun onListenerConnected() {
        connected = true
        WatchLink.start(this)
    }

    override fun onListenerDisconnected() {
        connected = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != NavNotification.MAPS_PACKAGE) return
        val n = sbn.notification
        val ex = n.extras
        val fields = NotificationFields(
            pkg = sbn.packageName,
            category = n.category,
            ongoing = sbn.isOngoing,
            title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            subText = ex.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
        )
        if (NavNotification.isRerouting(fields)) {
            rerouting++
            return
        }
        val update = NavNotification.parse(fields) ?: return
        val hash = iconHash(n.getLargeIcon())
        val maneuver = if (hash == null) Maneuver.UNKNOWN else Maneuver.fromIconHash(hash)
        if (maneuver == Maneuver.UNKNOWN && hash != null) lastUnknownIcon = hash
        parsed++
        // Đang dẫn đường bằng tuyến tự tính: bỏ qua chỉ dẫn của Google Maps để hai bên không lẫn nhau.
        if (Navigator.active) return
        WatchLink.start(this)
        val g = GuidanceMessage.build(update, maneuver)
        turnAlerts.onGuidance(g)?.let(WatchLink::offer)
        WatchLink.offer(g)
        DriveService.onGuidance(this)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName != NavNotification.MAPS_PACKAGE) return
        if (sbn.notification.category != Notification.CATEGORY_NAVIGATION) return
        if (!Navigator.active) WatchLink.offer(mapOf("v" to Protocol.VERSION, "k" to "c", "x" to "end"))
        turnAlerts.reset()
        DriveService.onGuidanceEnded(this)
    }

    /** Cùng cách băm với app ghi thông báo (notiflog), để dùng chung bảng ảnh mũi tên. */
    private fun iconHash(icon: Icon?): String? {
        if (icon == null) return null
        return try {
            val d = icon.loadDrawable(this) ?: return null
            val bmp = if (d is BitmapDrawable && d.bitmap != null) d.bitmap else {
                val w = if (d.intrinsicWidth > 0) d.intrinsicWidth else 96
                val h = if (d.intrinsicHeight > 0) d.intrinsicHeight else 96
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                    d.setBounds(0, 0, w, h)
                    d.draw(Canvas(it))
                }
            }
            val bytes = ByteArrayOutputStream().use {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
                it.toByteArray()
            }
            MessageDigest.getInstance("SHA-256").digest(bytes).take(8).joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        @Volatile var connected = false; private set
        @Volatile var parsed = 0; private set
        @Volatile var rerouting = 0; private set
        @Volatile var lastUnknownIcon: String? = null; private set
    }
}
