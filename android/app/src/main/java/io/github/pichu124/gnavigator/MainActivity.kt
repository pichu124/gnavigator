package io.github.pichu124.gnavigator

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.pichu124.gnavigator.link.WatchLink
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Màn hình trạng thái: quyền đọc thông báo, kết nối đồng hồ, số thông điệp đã gửi.
 * Dẫn đường chạy nền trong NavListener; màn này chỉ để xem và thử.
 */
class MainActivity : Activity() {
    private lateinit var status: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val refresher = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 3, pad, pad)
        }
        col.addView(TextView(this).apply {
            text = "gnavigator ${versionName()}"
            textSize = 22f
        })
        col.addView(button("1. Cho phép đọc thông báo") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        col.addView(button("2. Tìm đồng hồ") {
            WatchLink.start(this)
            WatchLink.pickDevice()
            refresh()
            Toast.makeText(this, "Connect IQ: ${WatchLink.sdkState}\nĐồng hồ: ${WatchLink.deviceName ?: WatchLink.deviceState}",
                Toast.LENGTH_LONG).show()
        })
        col.addView(button("3. Gửi thử sang đồng hồ") {
            WatchLink.start(this)
            WatchLink.offer(WatchLink.sample() + ("t" to System.currentTimeMillis().toInt()))
        })
        status = TextView(this).apply {
            textSize = 15f
            setPadding(0, pad, 0, 0)
            setTextIsSelectable(true)
        }
        col.addView(status)
        setContentView(ScrollView(this).apply { addView(col) })
        WatchLink.start(this)
    }

    override fun onResume() {
        super.onResume()
        handler.post(refresher)
    }

    override fun onPause() {
        handler.removeCallbacks(refresher)
        super.onPause()
    }

    private fun button(label: String, onClick: (View) -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener(onClick)
    }

    private fun listenerAllowed(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(this, NavListener::class.java).flattenToString()
        return flat.split(':').any { it == me }
    }

    private fun refresh() {
        val r = WatchLink.relay
        val last = WatchLink.lastSentAt
        val time = if (last == 0L) "-" else SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(last))
        status.text = buildString {
            appendLine("Đọc thông báo: " + if (listenerAllowed()) "✓ đã cho phép" else "✗ chưa cho phép (nút 1)")
            appendLine("Dịch vụ đọc thông báo: " + if (NavListener.connected) "đang chạy" else "chưa chạy")
            appendLine()
            appendLine("Garmin Connect: " + if (garminConnectInstalled()) "có" else "không thấy")
            appendLine("Connect IQ: ${WatchLink.sdkState}")
            appendLine("Đồng hồ: ${WatchLink.deviceName ?: "-"} (${WatchLink.deviceState})")
            appendLine("App gnavigator trên đồng hồ: ${WatchLink.watchApp}")
            appendLine()
            appendLine("Bước dẫn đường đọc được: ${NavListener.parsed}")
            appendLine("Đang tìm lại đường: ${NavListener.rerouting}")
            appendLine("Thông điệp: gửi ${r.sent}, bỏ qua ${r.skipped}, lỗi ${r.failed}")
            appendLine("Gửi lần cuối: $time")
            WatchLink.lastMessage?.let { m -> appendLine("  ${m["m"] ?: ""} ${m["d"] ?: ""} m · ${m["n"] ?: m["x"] ?: ""}") }
            WatchLink.lastError?.let { appendLine("Lỗi gần nhất: $it") }
            NavListener.lastUnknownIcon?.let { appendLine("Mũi tên chưa biết: $it") }
        }
    }

    private fun garminConnectInstalled(): Boolean = try {
        packageManager.getPackageInfo("com.garmin.android.apps.connectmobile", 0)
        true
    } catch (e: Exception) {
        false
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }
}
