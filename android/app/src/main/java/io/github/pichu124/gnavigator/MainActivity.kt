package io.github.pichu124.gnavigator

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Build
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
import io.github.pichu124.gnavigator.safety.Vehicle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Màn hình trạng thái: quyền đọc thông báo, kết nối đồng hồ, số thông điệp đã gửi.
 * Dẫn đường chạy nền trong NavListener; màn này chỉ để xem và thử.
 */
class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var vehicleButton: Button
    private lateinit var driveButton: Button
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
            WatchLink.offer(mapOf("v" to Protocol.VERSION, "k" to "a", "p" to "R"))
            WatchLink.offer(WatchLink.sample() + ("t" to System.currentTimeMillis().toInt()))
        })
        col.addView(button("4. Cho phép vị trí") { askLocation() })
        vehicleButton = button("") {
            Roads.setVehicle(this, if (Roads.vehicle(this) == Vehicle.CAR) Vehicle.MOTORCYCLE else Vehicle.CAR)
            if (DriveService.running) {
                DriveService.stop(this)
                Toast.makeText(this, "Đã đổi loại xe. Bấm lại nút bắt đầu.", Toast.LENGTH_LONG).show()
            }
            refresh()
        }
        col.addView(vehicleButton)
        driveButton = button("") {
            if (DriveService.running) DriveService.stop(this)
            else if (!DriveService.hasLocation(this)) askLocation()
            else DriveService.start(this)
        }
        col.addView(driveButton)
        col.addView(button("Chạy thử tại chỗ (không cần ra đường)") {
            if (!DriveService.hasLocation(this)) askLocation()
            else if (DriveService.running) Toast.makeText(this, "Đang chạy rồi, hãy dừng trước.", Toast.LENGTH_SHORT).show()
            else DriveService.start(this, demo = true)
        })
        status = TextView(this).apply {
            textSize = 15f
            setPadding(0, pad, 0, 0)
            setTextIsSelectable(true)
        }
        col.addView(status)
        setContentView(ScrollView(this).apply { addView(col) })
        WatchLink.start(this)
        Roads.load(this)
    }

    /**
     * Lần đầu: hỏi quyền vị trí và thông báo. Lần sau: mở chỗ chọn "Luôn cho phép", cần để tự bật
     * cảnh báo khi Google Maps bắt đầu dẫn đường (Android bắt hỏi riêng hai bước).
     */
    private fun askLocation() {
        if (!DriveService.hasLocation(this)) {
            val wanted = arrayListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
            requestPermissions(wanted.toTypedArray(), 1)
        } else if (!DriveService.hasBackgroundLocation(this)) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2)
        } else {
            Toast.makeText(this, "Đã đủ quyền vị trí.", Toast.LENGTH_SHORT).show()
        }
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
        vehicleButton.text = "Loại xe: ${Roads.vehicle(this).label} (bấm để đổi)"
        driveButton.text = if (DriveService.running) "Dừng cảnh báo tốc độ" else "Bắt đầu cảnh báo tốc độ"
        status.text = buildString {
            appendLine("Đọc thông báo: " + if (listenerAllowed()) "✓ đã cho phép" else "✗ chưa cho phép (nút 1)")
            appendLine("Dịch vụ đọc thông báo: " + if (NavListener.connected) "đang chạy" else "chưa chạy")
            appendLine()
            appendLine("Vị trí: " + when {
                !DriveService.hasLocation(this@MainActivity) -> "✗ chưa cho phép (nút 4)"
                !DriveService.hasBackgroundLocation(this@MainActivity) -> "✓ khi dùng app (bấm nút 4 lần nữa để tự bật)"
                else -> "✓ luôn cho phép"
            })
            appendLine("Dữ liệu đường: ${Roads.state}")
            appendLine("Cảnh báo tốc độ: ${DriveService.state}")
            DriveService.engine?.let { e ->
                appendLine("  ${e.road.ifEmpty { "chưa rõ đường" }}: ${e.speedKmh} km/h, giới hạn " + when (e.limit.confidence) {
                    0 -> "không rõ"
                    1 -> "${e.limit.kmh} (theo luật)"
                    else -> "${e.limit.kmh} (theo OSM)"
                } + if (e.over) ", ĐANG VƯỢT" else "")
                appendLine("  Camera phía trước: " + if (e.cameraM < 0) "không" else "${e.cameraM} m")
                appendLine("  GPS: ${DriveService.fixes} lần, sai số ${DriveService.lastAccuracyM} m")
            }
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
            WatchLink.lastMessage?.let { m -> appendLine("  " + when (m["k"]) {
                "g" -> "${m["m"]} ${m["d"]} m · ${m["n"]}"
                "s" -> "tốc độ ${m["kmh"]}, giới hạn ${m["lim"]}"
                "a" -> "rung ${m["p"]}"
                "p" -> "camera quanh đây"
                else -> "lệnh ${m["x"]}"
            }) }
            WatchLink.lastError?.let { appendLine("Lỗi gần nhất: $it") }
            NavListener.lastUnknownIcon?.let { appendLine("Mũi tên chưa biết: $it") }
            Roads.data?.let { appendLine(); appendLine("Dữ liệu: ${it.note}") }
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
