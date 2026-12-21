package io.github.pichu124.gnavigator.linktest

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.garmin.android.connectiq.ConnectIQ
import com.garmin.android.connectiq.IQApp
import com.garmin.android.connectiq.IQDevice
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Bài thử 1. Gửi 1 thông điệp mỗi giây trong 10 phút tới app "gnav thử" trên đồng hồ; đồng hồ gửi lại
 * ngay. Ghi thời gian khứ hồi, số lần gửi lỗi, mất gói, trạng thái kết nối ra tệp JSONL.
 * Nút "Thử kích thước" gửi các thông điệp to dần để tìm kích thước tối đa.
 */
class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var status: TextView
    private lateinit var runButton: Button
    private val ciq: ConnectIQ by lazy { ConnectIQ.getInstance(this, ConnectIQ.IQConnectType.WIRELESS) }
    private val app = IQApp(WATCH_APP_ID)
    private var device: IQDevice? = null
    private var sdkState = "chưa khởi tạo"
    private var deviceState = "-"

    private var running = false
    private var runEndsAt = 0L
    private var seq = 0
    private val sentAt = HashMap<Int, Long>()
    private val rtts = ArrayList<Long>()
    private var sendFailures = 0
    private var lastFailure = ""
    private var echoes = 0
    private var lastEchoAt = 0L
    private val sizeResults = LinkedHashMap<Int, String>()
    private var logFile: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
        }
        col.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 22f
            setPadding(0, 0, 0, pad)
        })
        fun button(text: String, onClick: () -> Unit) = Button(this).also {
            it.text = text
            it.isAllCaps = false
            it.setOnClickListener { onClick() }
            col.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        button("1. Kết nối Garmin Connect") { initSdk() }
        runButton = button("2. Đo 10 phút") { toggleRun() }
        button("3. Thử kích thước thông điệp") { sizeTest() }
        button("Xuất kết quả và gửi") { export() }
        status = TextView(this).apply { textSize = 15f; setPadding(0, pad, 0, 0) }
        col.addView(status)
        setContentView(Insets.fit(ScrollView(this).apply { addView(col) }))
        refresh()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try {
            ciq.shutdown(this)
        } catch (e: Exception) {
        }
        super.onDestroy()
    }

    private fun initSdk() {
        newLog()
        ciq.initialize(this, true, object : ConnectIQ.ConnectIQListener {
            override fun onSdkReady() {
                sdkState = "sẵn sàng"
                log("sdk", "state" to "ready")
                pickDevice()
            }

            override fun onInitializeError(err: ConnectIQ.IQSdkErrorStatus) {
                sdkState = "lỗi: $err"
                log("sdk", "state" to "error", "error" to err.name)
                refresh()
            }

            override fun onSdkShutDown() {
                sdkState = "đã tắt"
                log("sdk", "state" to "shutdown")
                refresh()
            }
        })
    }

    private fun pickDevice() {
        try {
            val known = ciq.knownDevices ?: emptyList()
            val connected = ciq.connectedDevices ?: emptyList()
            log("devices", "known" to known.map { it.friendlyName }, "connected" to connected.map { it.friendlyName })
            val d = connected.firstOrNull() ?: known.firstOrNull()
            device = d
            if (d == null) {
                deviceState = "không thấy đồng hồ nào trong Garmin Connect"
            } else {
                deviceState = d.status?.name ?: "UNKNOWN"
                ciq.registerForDeviceEvents(d) { dev, st ->
                    deviceState = st.name
                    log("device_status", "device" to dev.friendlyName, "status" to st.name)
                    refresh()
                }
                ciq.registerForAppEvents(d, app) { _, _, data, st -> onEcho(data, st) }
            }
        } catch (e: Exception) {
            sdkState = "lỗi: ${e.javaClass.simpleName}: ${e.message}"
            log("error", "where" to "pickDevice", "error" to e.toString())
        }
        refresh()
    }

    private fun onEcho(data: List<Any?>?, st: ConnectIQ.IQMessageStatus) {
        val now = SystemClock.elapsedRealtime()
        for (item in data ?: emptyList()) {
            val m = item as? Map<*, *> ?: continue
            val s = (m["s"] as? Number)?.toInt() ?: continue
            val sent = sentAt.remove(s)
            val rtt = if (sent != null) now - sent else null
            if (rtt != null) rtts.add(rtt)
            echoes++
            lastEchoAt = now
            log("echo", "seq" to s, "rtt_ms" to rtt, "watch_timer" to m["w"], "status" to st.name)
        }
        refresh()
    }

    private fun send(padChars: Int, onStatus: (ConnectIQ.IQMessageStatus, Long) -> Unit) {
        val d = device ?: return
        val s = seq++
        val t0 = SystemClock.elapsedRealtime()
        sentAt[s] = t0
        val msg = hashMapOf<String, Any>("s" to s, "t" to (t0 % Int.MAX_VALUE).toInt(), "p" to "x".repeat(padChars))
        log("sent", "seq" to s, "pad" to padChars)
        try {
            ciq.sendMessage(d, app, msg) { _, _, st ->
                val ms = SystemClock.elapsedRealtime() - t0
                log("send_status", "seq" to s, "status" to st.name, "ms" to ms)
                if (st != ConnectIQ.IQMessageStatus.SUCCESS) {
                    sendFailures++
                    lastFailure = st.name
                }
                onStatus(st, ms)
                refresh()
            }
        } catch (e: Exception) {
            sendFailures++
            lastFailure = e.javaClass.simpleName
            log("error", "where" to "send", "seq" to s, "error" to e.toString())
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            if (SystemClock.elapsedRealtime() >= runEndsAt) {
                stopRun()
                return
            }
            send(SMALL_PAD) { _, _ -> }
            refresh()
            handler.postDelayed(this, 1000)
        }
    }

    private fun toggleRun() {
        if (running) {
            stopRun()
            return
        }
        if (device == null) {
            toast("Bấm nút 1 trước và mở app \"gnav thử\" trên đồng hồ.")
            return
        }
        running = true
        runEndsAt = SystemClock.elapsedRealtime() + RUN_MS
        rtts.clear()
        sentAt.clear()
        sendFailures = 0
        echoes = 0
        log("run_start", "duration_ms" to RUN_MS)
        handler.post(tick)
        refresh()
    }

    private fun stopRun() {
        running = false
        handler.removeCallbacks(tick)
        log("run_end", "summary" to summary())
        refresh()
    }

    private fun sizeTest() {
        if (device == null) {
            toast("Bấm nút 1 trước.")
            return
        }
        sizeResults.clear()
        val sizes = listOf(100, 500, 1000, 2000, 4000, 8000, 16000)
        fun next(i: Int) {
            if (i >= sizes.size) {
                log("size_test", "results" to sizeResults.mapKeys { it.key.toString() })
                return
            }
            send(sizes[i]) { st, ms ->
                sizeResults[sizes[i]] = "${st.name} ${ms} ms"
                handler.postDelayed({ next(i + 1) }, 1500)
            }
        }
        next(0)
    }

    private fun summary(): Map<String, Any?> {
        val sorted = rtts.sorted()
        fun pct(p: Double) = if (sorted.isEmpty()) null else sorted[((sorted.size - 1) * p).toInt()]
        return linkedMapOf(
            "sent" to seq,
            "echoes" to echoes,
            "send_failures" to sendFailures,
            "rtt_median_ms" to pct(0.5),
            "rtt_p95_ms" to pct(0.95),
            "rtt_max_ms" to sorted.lastOrNull(),
            "unanswered" to sentAt.size,
        )
    }

    private fun refresh() {
        runOnUiThread {
            runButton.text = if (running) "Dừng đo" else "2. Đo 10 phút"
            val s = summary()
            val left = if (running) ((runEndsAt - SystemClock.elapsedRealtime()) / 1000).toString() + " s" else "-"
            val sinceEcho = if (lastEchoAt == 0L) "-" else ((SystemClock.elapsedRealtime() - lastEchoAt) / 1000).toString() + " s"
            status.text = buildString {
                appendLine("SDK: $sdkState")
                appendLine("Đồng hồ: ${device?.friendlyName ?: "-"} ($deviceState)")
                appendLine("Còn lại: $left")
                appendLine("Đã gửi: ${s["sent"]}  gửi lỗi: ${s["send_failures"]} $lastFailure")
                appendLine("Đồng hồ trả lời: ${s["echoes"]}  chưa trả lời: ${s["unanswered"]}")
                appendLine("Khứ hồi trung vị: ${s["rtt_median_ms"]} ms  p95: ${s["rtt_p95_ms"]} ms  tối đa: ${s["rtt_max_ms"]} ms")
                appendLine("Lần trả lời cuối: $sinceEcho trước")
                if (sizeResults.isNotEmpty()) {
                    appendLine()
                    appendLine("Kích thước (ký tự đệm → kết quả):")
                    sizeResults.forEach { (k, v) -> appendLine("  $k → $v") }
                }
                appendLine()
                appendLine("Tệp: ${logFile?.name ?: "-"}")
            }
        }
    }

    private fun newLog() {
        val dir = File(getExternalFilesDir(null), "linklogs").apply { mkdirs() }
        logFile = File(dir, "link-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".jsonl")
        log("session_start", "device" to "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
            "android" to android.os.Build.VERSION.RELEASE, "watch_app" to WATCH_APP_ID)
    }

    private fun log(type: String, vararg fields: Pair<String, Any?>) {
        val f = logFile ?: return
        val rec = linkedMapOf<String, Any?>("t" to System.currentTimeMillis(),
            "elapsed_ms" to SystemClock.elapsedRealtime(), "type" to type)
        rec.putAll(fields)
        f.appendText(Json.encode(rec) + "\n")
    }

    private fun export() {
        val dir = File(getExternalFilesDir(null), "linklogs")
        val files = dir.listFiles()?.filter { it.isFile }.orEmpty()
        if (files.isEmpty()) {
            toast("Chưa có kết quả.")
            return
        }
        val name = "gnav-linktest-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".zip"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/zip")
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
        contentResolver.openOutputStream(uri)!!.use { out ->
            java.util.zip.ZipOutputStream(out).use { zip ->
                for (f in files) {
                    zip.putNextEntry(java.util.zip.ZipEntry(f.name))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
        toast("Đã lưu $name vào Tải xuống")
        startActivity(Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            "Gửi kết quả",
        ))
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    companion object {
        /** id trong watch-spikes/manifest.xml. */
        const val WATCH_APP_ID = "3fe0abe55e4246d58d9465d17ae41aa9"
        const val RUN_MS = 10 * 60 * 1000L
        const val SMALL_PAD = 60
    }
}
