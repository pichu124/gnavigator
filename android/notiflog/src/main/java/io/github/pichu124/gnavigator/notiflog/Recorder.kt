package io.github.pichu124.gnavigator.notiflog

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Ghi mỗi sự kiện thành một dòng JSON trong logs/trip-*.jsonl; ảnh biểu tượng lưu một lần
 * theo mã băm trong logs/icons/. Chỉ ghi khi đang có chuyến.
 */
class Recorder private constructor(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("notiflog", Context.MODE_PRIVATE)
    private val io = Executors.newSingleThreadExecutor()
    private val knownIcons = HashSet<String>()

    val logDir: File = File(ctx.getExternalFilesDir(null), "logs")
    private val iconDir = File(logDir, "icons")

    val activeFile: String? get() = prefs.getString(KEY_ACTIVE, null)
    val count: Int get() = prefs.getInt(KEY_COUNT, 0)
    val lastSummary: String get() = prefs.getString(KEY_LAST, "") ?: ""

    fun start(): String {
        val name = "trip-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".jsonl"
        prefs.edit().putString(KEY_ACTIVE, name).putInt(KEY_COUNT, 0).putString(KEY_LAST, "").apply()
        log(linkedMapOf(
            "type" to "session_start",
            "format" to FORMAT_VERSION,
            "app_version" to appVersion(),
            "device" to "${Build.MANUFACTURER} ${Build.MODEL}",
            "android" to Build.VERSION.RELEASE,
            "sdk" to Build.VERSION.SDK_INT,
            "rom" to Build.DISPLAY,
            "locale" to Locale.getDefault().toLanguageTag(),
            "maps_version" to mapsVersion(),
        ))
        return name
    }

    fun stop() {
        log(linkedMapOf("type" to "session_end"))
        prefs.edit().remove(KEY_ACTIVE).apply()
    }

    /** Thêm t (giờ máy, ms) và elapsed_ms (đồng hồ đơn điệu) vào bản ghi rồi ghi ra tệp. */
    fun log(record: Map<String, Any?>, summary: String? = null) {
        val name = activeFile ?: return
        val full = LinkedHashMap<String, Any?>()
        full["t"] = System.currentTimeMillis()
        full["elapsed_ms"] = android.os.SystemClock.elapsedRealtime()
        full.putAll(record)
        val line = Json.encode(full)
        val edit = prefs.edit().putInt(KEY_COUNT, count + 1)
        if (summary != null) edit.putString(KEY_LAST, summary)
        edit.apply()
        io.execute {
            logDir.mkdirs()
            File(logDir, name).appendText(line + "\n")
        }
    }

    /** Lưu ảnh PNG theo mã băm, trả về mã băm (16 ký tự hex). */
    fun saveIcon(bitmap: Bitmap): String {
        val bytes = ByteArrayOutputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            it.toByteArray()
        }
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
            .take(8).joinToString("") { "%02x".format(it) }
        synchronized(knownIcons) {
            if (!knownIcons.add(hash)) return hash
        }
        io.execute {
            iconDir.mkdirs()
            val f = File(iconDir, "$hash.png")
            if (!f.exists()) f.writeBytes(bytes)
        }
        return hash
    }

    /** Chờ các lần ghi đang xếp hàng xong (trước khi xuất tệp). */
    fun flush() {
        io.submit {}.get(10, TimeUnit.SECONDS)
    }

    private fun appVersion(): String? = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
    } catch (e: Exception) {
        null
    }

    private fun mapsVersion(): String? = try {
        ctx.packageManager.getPackageInfo(MAPS_PACKAGE, 0).versionName
    } catch (e: Exception) {
        null
    }

    companion object {
        const val MAPS_PACKAGE = "com.google.android.apps.maps"
        const val FORMAT_VERSION = 1
        private const val KEY_ACTIVE = "active"
        private const val KEY_COUNT = "count"
        private const val KEY_LAST = "last"

        @Volatile
        private var instance: Recorder? = null

        fun get(ctx: Context): Recorder = instance ?: synchronized(this) {
            instance ?: Recorder(ctx.applicationContext).also { instance = it }
        }
    }
}
