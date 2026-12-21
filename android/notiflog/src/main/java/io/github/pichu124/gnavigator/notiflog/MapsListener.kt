package io.github.pichu124.gnavigator.notiflog

import android.app.Notification
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Nhận thông báo của Google Maps và ghi nguyên dạng: mọi khoá trong extras, cờ, kênh,
 * ảnh biểu tượng (mũi tên rẽ). Không tách nghĩa ở đây; bộ đọc viết sau theo bản ghi thật.
 */
class MapsListener : NotificationListenerService() {

    override fun onListenerConnected() {
        Recorder.get(this).log(mapOf("type" to "listener_connected"))
    }

    override fun onListenerDisconnected() {
        Recorder.get(this).log(mapOf("type" to "listener_disconnected"))
    }

    // Các (gói, kênh) của app khác đã ghi trong chuyến này; chỉ ghi tên, không ghi nội dung.
    private val seenOthers = HashSet<String>()

    /** Google Maps, hoặc bất kỳ app nào gắn loại "navigation" cho thông báo (ROM có thể đổi tên app). */
    private fun isTarget(sbn: StatusBarNotification): Boolean =
        sbn.packageName == Recorder.MAPS_PACKAGE || sbn.notification.category == Notification.CATEGORY_NAVIGATION

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val rec = Recorder.get(this)
        if (rec.activeFile == null) {
            seenOthers.clear()
            return
        }
        val n = sbn.notification
        if (!isTarget(sbn)) {
            if (seenOthers.add(sbn.packageName + "|" + n.channelId)) {
                rec.log(linkedMapOf(
                    "type" to "other_app",
                    "pkg" to sbn.packageName,
                    "category" to n.category,
                    "channel" to n.channelId,
                    "ongoing" to sbn.isOngoing,
                ))
            }
            return
        }
        val extras = bundleToMap(n.extras)
        val record = linkedMapOf<String, Any?>(
            "type" to "posted",
            "pkg" to sbn.packageName,
            "key" to sbn.key,
            "id" to sbn.id,
            "tag" to sbn.tag,
            "post_time" to sbn.postTime,
            "ongoing" to sbn.isOngoing,
            "channel" to n.channelId,
            "category" to n.category,
            "flags" to n.flags,
            "when" to n.`when`,
            "visibility" to n.visibility,
            "color" to n.color,
            "template" to n.extras.getString(Notification.EXTRA_TEMPLATE),
            "large_icon" to iconHash(n.getLargeIcon()),
            "small_icon" to iconHash(n.smallIcon),
            "actions" to n.actions?.map { it.title?.toString() },
            "has_content_view" to (n.contentView != null),
            "has_big_content_view" to (n.bigContentView != null),
            "extras" to extras,
        )
        val title = extras[Notification.EXTRA_TITLE]
        val text = extras[Notification.EXTRA_TEXT]
        rec.log(record, summary = sbn.packageName + ": " + listOfNotNull(title, text).joinToString(" · "))
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap, reason: Int) {
        if (!isTarget(sbn)) return
        Recorder.get(this).log(mapOf("type" to "removed", "pkg" to sbn.packageName, "key" to sbn.key, "reason" to reason))
    }

    @Suppress("DEPRECATION")
    private fun bundleToMap(b: Bundle?): Map<String, Any?> {
        if (b == null) return emptyMap()
        val out = sortedMapOf<String, Any?>()
        for (key in b.keySet()) {
            val v = try {
                b.get(key)
            } catch (e: Exception) {
                "<lỗi đọc: ${e.javaClass.simpleName}>"
            }
            out[key] = when (v) {
                is Icon -> "<icon ${iconHash(v)}>"
                is Bitmap -> "<bitmap ${saveBitmap(v)}>"
                else -> Values.simplify(v, nested = { (it as? Bundle)?.let(::bundleToMap) })
            }
        }
        return out
    }

    private fun iconHash(icon: Icon?): String? {
        if (icon == null) return null
        return try {
            val d = icon.loadDrawable(this) ?: return null
            if (d is BitmapDrawable && d.bitmap != null) return saveBitmap(d.bitmap)
            val w = if (d.intrinsicWidth > 0) d.intrinsicWidth else 96
            val h = if (d.intrinsicHeight > 0) d.intrinsicHeight else 96
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, w, h)
            d.draw(Canvas(bmp))
            saveBitmap(bmp)
        } catch (e: Exception) {
            "<lỗi ảnh: ${e.javaClass.simpleName}>"
        }
    }

    private fun saveBitmap(bmp: Bitmap): String = Recorder.get(this).saveIcon(bmp)
}
