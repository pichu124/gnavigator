package io.github.pichu124.gnavigator

import android.app.Notification
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import io.github.pichu124.gnavigator.gmaps.ArrowShape
import io.github.pichu124.gnavigator.gmaps.GuidanceMessage
import io.github.pichu124.gnavigator.gmaps.Maneuver
import io.github.pichu124.gnavigator.gmaps.NavNotification
import io.github.pichu124.gnavigator.gmaps.NavUpdate
import io.github.pichu124.gnavigator.gmaps.NotificationFields
import io.github.pichu124.gnavigator.gmaps.TurnAlerts
import io.github.pichu124.gnavigator.link.WatchLink
import io.github.pichu124.gnavigator.route.CornerFinder
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/**
 * Đọc thông báo dẫn đường của Google Maps và chuyển sang đồng hồ dưới dạng thông điệp `g`.
 * Không ghi lại nội dung thông báo; chỉ giữ vài bộ đếm và hình các mũi tên lạ ([ArrowLog]).
 */
class NavListener : NotificationListenerService() {
    private val turnAlerts = TurnAlerts()
    private val shapes = HashMap<String, Pair<Maneuver, Boolean>>()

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
            if (!Navigator.active) DriveService.line?.clear()
            return
        }
        val update = NavNotification.parse(fields) ?: return
        val maneuver = recognize(n.getLargeIcon(), update)
        parsed++
        // Đang dẫn đường bằng tuyến tự tính: bỏ qua chỉ dẫn của Google Maps để hai bên không lẫn nhau.
        if (Navigator.active) return
        WatchLink.start(this)
        val g = GuidanceMessage.build(update, maneuver)
        turnAlerts.onGuidance(g)?.let(WatchLink::offer)
        WatchLink.offer(g)
        DriveService.onGuidance(this)
        DriveService.line?.onGuidance(GuidanceMessage.code(maneuver), update.stepDistanceM,
            CornerFinder.keys(update.road, update.toward), SystemClock.elapsedRealtime())
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName != NavNotification.MAPS_PACKAGE) return
        if (sbn.notification.category != Notification.CATEGORY_NAVIGATION) return
        if (!Navigator.active) WatchLink.offer(mapOf("v" to Protocol.VERSION, "k" to "c", "x" to "end"))
        turnAlerts.reset()
        DriveService.line?.forget()
        DriveService.onGuidanceEnded(this)
    }

    /** Hình đã có trong bảng thì tra bảng; hình lạ thì nhận theo hình dạng và giữ lại hình để bổ sung sau. */
    private fun recognize(icon: Icon?, update: NavUpdate): Maneuver {
        val png = iconPng(icon)
        if (png == null) {
            noIcon++
            return if (Maneuver.isArrival(update)) Maneuver.DESTINATION else Maneuver.UNKNOWN
        }
        // Cùng cách băm với app ghi thông báo (notiflog), để dùng chung bảng ảnh mũi tên.
        val hash = MessageDigest.getInstance("SHA-256").digest(png).take(8).joinToString("") { "%02x".format(it) }
        Maneuver.fromIconHash(hash).let { if (it != Maneuver.UNKNOWN) return it }
        val (byShape, arrow) = shapes.getOrPut(hash) {
            val b = BitmapFactory.decodeByteArray(png, 0, png.size)
            if (b == null) Maneuver.UNKNOWN to false
            else ArrowShape(b.width, b.height) { x, y -> Color.alpha(b.getPixel(x, y)) }.let { it.maneuver() to it.hasArrowHead() }
        }
        val m = if (!arrow && Maneuver.isArrival(update)) Maneuver.DESTINATION else byShape
        runCatching { ArrowLog.keep(this, hash, png, m) }
        return m
    }

    private fun iconPng(icon: Icon?): ByteArray? {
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
            ByteArrayOutputStream().use {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
                it.toByteArray()
            }
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        @Volatile var connected = false; private set
        @Volatile var parsed = 0; private set
        @Volatile var rerouting = 0; private set
        /** Số thông báo dẫn đường không kèm hình nào. */
        @Volatile var noIcon = 0; private set
    }
}
