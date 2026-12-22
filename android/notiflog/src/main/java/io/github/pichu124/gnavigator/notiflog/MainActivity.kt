package io.github.pichu124.gnavigator.notiflog

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ComponentName
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.MediaStore
import android.provider.Settings
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var tripButton: Button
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
            setPadding(pad, pad * 2, pad, pad)
        }
        col.addView(TextView(this).apply {
            text = getString(R.string.app_name) + " " + packageManager.getPackageInfo(packageName, 0).versionName
            textSize = 22f
            setPadding(0, 0, 0, pad)
        })
        fun button(text: String, onClick: () -> Unit) = Button(this).also {
            it.text = text
            it.isAllCaps = false
            it.setOnClickListener { onClick() }
            col.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        button("1. Cấp quyền đọc thông báo") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        button("2. Cấp quyền vị trí và thông báo") {
            requestPermissions(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.POST_NOTIFICATIONS,
                ),
                1,
            )
        }
        button("3. Cho phép chạy nền (bỏ tối ưu pin)") { askIgnoreBatteryOptimizations() }
        tripButton = button("Bắt đầu chuyến") { toggleTrip() }
        button("Xuất tệp ghi (.zip) và gửi") { export() }
        status = TextView(this).apply { textSize = 15f; setPadding(0, pad, 0, 0) }
        col.addView(status)
        setContentView(Insets.fit(ScrollView(this).apply { addView(col) }))
    }

    override fun onResume() {
        super.onResume()
        handler.post(refresher)
    }

    override fun onPause() {
        handler.removeCallbacks(refresher)
        super.onPause()
    }

    private fun listenerGranted(): Boolean =
        getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(ComponentName(this, MapsListener::class.java))

    private fun locationGranted(): Boolean =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun batteryUnrestricted(): Boolean =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    private fun refresh() {
        val rec = Recorder.get(this)
        val active = rec.activeFile
        tripButton.text = if (active == null) "Bắt đầu chuyến" else "Kết thúc chuyến"
        fun mark(ok: Boolean) = if (ok) "✓" else "✗"
        status.text = buildString {
            appendLine("${mark(listenerGranted())} Quyền đọc thông báo")
            appendLine("${mark(locationGranted())} Quyền vị trí (để ghi vị trí kèm thông báo)")
            appendLine("${mark(batteryUnrestricted())} Chạy nền không bị tối ưu pin")
            appendLine()
            if (active == null) {
                appendLine("Chưa ghi. Bấm \"Bắt đầu chuyến\" rồi mở Google Maps và bắt đầu dẫn đường.")
            } else {
                appendLine("Đang ghi: $active")
                appendLine("Số bản ghi: ${rec.count}")
                appendLine("Thông báo gần nhất: ${rec.lastSummary}")
            }
            appendLine()
            appendLine("Tệp ghi: ${rec.logDir.listFiles { f -> f.name.endsWith(".jsonl") }?.size ?: 0} chuyến")
        }
    }

    private fun toggleTrip() {
        val rec = Recorder.get(this)
        val service = Intent(this, TripService::class.java)
        if (rec.activeFile == null) {
            if (!listenerGranted()) {
                toast("Cần cấp quyền đọc thông báo trước (nút 1).")
                return
            }
            rec.start()
            if (locationGranted()) {
                startForegroundService(service)
            } else {
                toast("Chưa có quyền vị trí: chỉ ghi thông báo, không ghi vị trí.")
            }
        } else {
            stopService(service)
            rec.stop()
        }
        refresh()
    }

    @Suppress("BatteryLife")
    private fun askIgnoreBatteryOptimizations() {
        if (batteryUnrestricted()) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            return
        }
        startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
        )
    }

    private fun export() {
        val rec = Recorder.get(this)
        Thread {
            try {
                rec.flush()
                val files = rec.logDir.walkTopDown().filter { it.isFile }.toList()
                if (files.isEmpty()) {
                    runOnUiThread { toast("Chưa có tệp ghi nào.") }
                    return@Thread
                }
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, "gnav-notiflog-$stamp.zip")
                    put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("không tạo được tệp trong Tải xuống")
                contentResolver.openOutputStream(uri)!!.use { out ->
                    ZipOutputStream(out).use { zip ->
                        for (f in files) {
                            zip.putNextEntry(ZipEntry(f.relativeTo(rec.logDir).invariantSeparatorsPath))
                            f.inputStream().use { it.copyTo(zip) }
                            zip.closeEntry()
                        }
                    }
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)
                runOnUiThread {
                    toast("Đã lưu gnav-notiflog-$stamp.zip vào Tải xuống")
                    val send = Intent(Intent.ACTION_SEND)
                        .setType("application/zip")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    startActivity(Intent.createChooser(send, "Gửi tệp ghi"))
                }
            } catch (e: Exception) {
                runOnUiThread { toast("Lỗi xuất tệp: ${e.message}") }
            }
        }.start()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
