package io.github.pichu124.gnavigator

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.view.WindowInsets
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.pichu124.gnavigator.gmaps.Maneuver
import io.github.pichu124.gnavigator.link.WatchLink
import io.github.pichu124.gnavigator.ui.CameraMark
import io.github.pichu124.gnavigator.ui.Kit
import io.github.pichu124.gnavigator.update.PackSource
import io.github.pichu124.gnavigator.update.PackSync
import io.github.pichu124.gnavigator.update.Updater
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Cài đặt: những việc cần làm để app chạy đủ (có dấu tích khi xong), cập nhật app, và thử tại nhà.
 * Màn chính là HomeActivity.
 */
class MainActivity : Activity() {
    /** Một việc cần chuẩn bị: biểu tượng trạng thái, lời giải thích, và nút khi còn thiếu. */
    private inner class Item(title: String, private val check: () -> Triple<Boolean, String, String>, private val act: () -> Unit) {
        private val mark: ImageView = kit.icon(R.drawable.ic_error, size = 26)
        private val state: TextView = kit.text("", 16f, kit.muted)
        private var shown = ""
        private val slot = LinearLayout(this@MainActivity)
        val view: View = kit.row(mark).apply {
            val texts = kit.column(kit.text(title, 18f, strong = true), state)
            texts.setPadding(kit.px(14), 0, kit.px(8), 0)
            addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(slot)
            setPadding(0, kit.px(10), 0, kit.px(10))
        }

        fun update() {
            val (ok, text, button) = check()
            val key = "$ok$text$button"
            if (key == shown) return
            shown = key
            mark.setImageResource(if (ok) R.drawable.ic_check_circle else R.drawable.ic_error)
            mark.imageTintList = android.content.res.ColorStateList.valueOf(if (ok) Kit.GREEN else Kit.AMBER)
            state.text = text
            slot.removeAllViews()
            if (button.isNotEmpty()) slot.addView(kit.button(button, null, if (ok) kit.soft else Kit.SIGN, if (ok) kit.ink else Color.WHITE, act))
        }
    }

    private lateinit var kit: Kit
    private lateinit var items: List<Item>
    private lateinit var updateText: TextView
    private lateinit var updateNotes: TextView
    private lateinit var updateButton: LinearLayout
    private lateinit var details: TextView
    private lateinit var packText: TextView
    private lateinit var packRemove: View
    private lateinit var syncText: TextView
    private lateinit var syncOn: View
    private lateinit var syncRow: View
    private lateinit var reportText: TextView
    private lateinit var reportRow: View
    private lateinit var voiceText: TextView
    private lateinit var voiceFix: View
    private var voice: Voice? = null
    private var installAfterGrant = false
    private var askedAt = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val refresher = object : Runnable {
        override fun run() {
            WatchLink.start(this@MainActivity)
            refresh()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        kit = Kit(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun add(v: View, top: Int = 0) = col.addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.px(top) })
        fun heading(s: String) = add(kit.text(s, 22f, strong = true), 30)

        add(kit.row(kit.iconButton(R.drawable.ic_arrow_back, "Quay lại") { finish() }, kit.text("Cài đặt", 28f, strong = true).apply { setPadding(kit.px(2), 0, 0, 0) }).apply { translationX = -kit.px(14).toFloat() })

        heading("Chuẩn bị")
        items = listOf(
            Item("Vị trí", ::locationState, ::askLocation),
            Item("Đồng hồ", ::watchState, ::fixWatch),
            Item("Chỉ dẫn từ Google Maps", {
                if (listenerAllowed()) Triple(true, "Tự chuyển sang đồng hồ khi Google Maps dẫn đường", "")
                else Triple(false, "Cho app đọc thông báo dẫn đường của Google Maps", "Cho phép")
            }) { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
            Item("Tự bật cùng Google Maps", ::autoState, ::allowAuto),
        )
        items.forEach { add(it.view) }

        heading("Cập nhật app")
        updateText = kit.text("", 17f)
        add(updateText, 6)
        updateNotes = kit.text("", 16f, kit.muted)
        add(updateNotes, 4)
        updateButton = LinearLayout(this)
        add(updateButton, 10)
        add(switch("Tự cập nhật khi có Wi-Fi", Updater.auto(this)) { Updater.setAuto(this, it) }, 6)

        heading("Giọng đọc camera")
        add(switch("Đọc khi sắp tới camera", Voice.isOn(this)) { Voice.setOn(this, it) }, 6)
        add(switch("Đọc cả camera chưa chắc chắn", Voice.readsMaybe(this)) { Voice.setReadsMaybe(this, it) })
        voiceText = kit.text("", 16f, kit.muted)
        add(voiceText, 4)
        add(kit.button("Nghe thử", R.drawable.ic_volume_up) {
            (voice ?: Voice(this).also { voice = it }).say("Phía trước 300 mét có camera phạt nguội.")
            refresh()
        }, 10)
        voiceFix = kit.button("Cài giọng tiếng Việt", null, Kit.SIGN, Color.WHITE) {
            voice?.close()
            voice = null // cài xong bấm Nghe thử thì mở lại từ đầu
            runCatching { startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) }
                .onFailure { runCatching { startActivity(Intent("com.android.settings.TTS_SETTINGS")) } }
        }
        add(voiceFix, 8)

        heading("Thử tại nhà")
        add(kit.button("Gửi thử sang đồng hồ", R.drawable.ic_watch) {
            WatchLink.start(this)
            val arrow = WatchLink.sendSample()
            Toast.makeText(this, if (arrow) "Đồng hồ sẽ rung và hiện mũi tên rẽ phải trong 10 giây."
                else "Đang dẫn đường nên chỉ thử rung, chỉ dẫn trên đồng hồ vẫn giữ nguyên.", Toast.LENGTH_LONG).show()
        }, 12)
        add(kit.button("Chạy thử qua một camera", R.drawable.ic_speed) {
            if (!DriveService.hasLocation(this)) askLocation()
            else if (DriveService.running) Toast.makeText(this, "Đang chạy rồi, hãy dừng trước.", Toast.LENGTH_SHORT).show()
            else {
                DriveService.start(this, demo = true)
                finish() // xem ngay trên màn chính
            }
        }, 8)

        heading("Các dấu cảnh báo trên màn hình")
        fun mark(kind: CameraMark.Kind, title: String, note: String) = add(kit.row(
            CameraMark.Sample(this, kind).apply { layoutParams = LinearLayout.LayoutParams(kit.px(40), kit.px(40)) },
            kit.column(kit.text(title, 17f, strong = true), kit.text(note, 16f, kit.muted)).apply {
                setPadding(kit.px(12), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }), 10)
        mark(CameraMark.Kind.SURE, "Camera đang hoạt động", "Rung nếu bạn đang vượt tốc độ khi sắp tới. Camera đo tốc độ thì luôn rung.")
        mark(CameraMark.Kind.MAYBE, "Chưa chắc chắn", "Có trong danh sách dự kiến, chưa rõ đúng chỗ, hoặc camera của gói biển báo mà chưa rõ có phạt không. Cũng rung nếu bạn đang vượt tốc độ.")
        mark(CameraMark.Kind.SPOT, "Chỗ hay phạt tốc độ", "Công an vừa công bố có xe bị phạt chạy quá tốc độ ở đây. Không chắc có camera cố định, " +
            "và vị trí có thể lệch vài trăm mét. Luôn rung từ xa. Đồng hồ hiện dấu “?”.")

        heading("Gói biển báo")
        packText = kit.text("", 16f, kit.muted)
        add(packText, 6)
        add(kit.button("Chọn tệp gói biển báo") {
            // Tệp .gnav không có kiểu riêng nên phải cho chọn mọi loại; đọc xong mới biết có đúng không.
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_PACK)
        }, 10)
        packRemove = kit.button("Gỡ gói biển báo", R.drawable.ic_delete) {
            PackSync.turnOff(this) // không thì gói sẽ tự quay lại
            Roads.removePack(this)
            refresh()
        }
        add(packRemove, 8)
        syncText = kit.text("", 16f, kit.muted)
        add(syncText, 14)
        syncOn = kit.button("Bật tự cập nhật gói", R.drawable.ic_system_update) { askToken() }
        add(syncOn, 10)
        syncRow = kit.row().apply {
            addView(kit.button("Kiểm tra gói mới") {
                PackSync.check(this@MainActivity) { e -> syncDone(e, "Gói biển báo đang là bản mới nhất") }
                refresh()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(kit.button("Tắt") { PackSync.turnOff(this@MainActivity); refresh() },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = kit.px(8) })
        }
        add(syncRow, 10)

        heading("Chỗ bạn đã báo")
        reportText = kit.text("", 16f, kit.muted)
        add(reportText, 6)
        reportRow = kit.row().apply {
            addView(kit.button("Gửi các chỗ đã báo", R.drawable.ic_flag) {
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, ReportLog.export(this@MainActivity)), "Gửi các chỗ đã báo"))
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(kit.button("Xoá") {
                AlertDialog.Builder(this@MainActivity).setTitle("Xoá các chỗ đã báo?").setMessage("Hãy gửi trước nếu chưa gửi.")
                    .setPositiveButton("Xoá") { _, _ -> ReportLog.clear(this@MainActivity); refresh() }.setNegativeButton("Bỏ qua", null).show()
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = kit.px(8) })
        }
        add(reportRow, 10)

        val arrows = ArrowLog.entries(this)
        heading("Mũi tên Google Maps")
        if (arrows.isEmpty()) add(kit.text("Gặp kiểu mũi tên lạ, app sẽ giữ hình ở đây để bạn gửi đi bổ sung.", 16f, kit.muted), 6)
        else {
            val unknown = arrows.count { it.maneuver == Maneuver.UNKNOWN }
            add(kit.text("Đã gặp ${arrows.size} kiểu mũi tên mới" + (if (unknown > 0) ", $unknown kiểu chưa nhận ra và hiện dấu “?”." else ", app đều đoán được hướng.") +
                " Ảnh chỉ có hình mũi tên, không có vị trí.", 16f, kit.muted), 6)
            val sheet = ArrowLog.sheet(this, arrows)
            add(ImageView(this).apply {
                setImageBitmap(sheet)
                adjustViewBounds = true
                contentDescription = arrows.joinToString { ArrowLog.label(it.maneuver) }
            }, 10)
            add(kit.button("Gửi hình mũi tên") {
                val uri = ArrowLog.export(this, sheet)
                if (uri == null) Toast.makeText(this, "Không lưu được ảnh. Bạn chụp màn hình này cũng được.", Toast.LENGTH_LONG).show()
                else startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Gửi hình mũi tên"))
            }, 10)
        }

        heading("Riêng tư")
        add(kit.text("Nơi đã lưu, lịch sử và các chỗ bạn báo chỉ nằm trong điện thoại này. Vị trí chỉ gửi sang đồng hồ của bạn, qua Garmin Connect.", 16f, kit.muted), 6)
        add(kit.button("Xoá nơi đã lưu và lịch sử", R.drawable.ic_delete) {
            AlertDialog.Builder(this).setTitle("Xoá Nhà, Cơ quan và các nơi vừa đi?")
                .setPositiveButton("Xoá") { _, _ ->
                    Roads.clearPlaces(this)
                    Toast.makeText(this, "Đã xoá", Toast.LENGTH_SHORT).show()
                }.setNegativeButton("Bỏ qua", null).show()
        }, 10)

        heading("Thông tin thêm")
        add(kit.text("Bản đồ © những người đóng góp OpenStreetMap, giấy phép ODbL. Phông chữ Overpass, giấy phép OFL. Biểu tượng Material, giấy phép Apache 2.0.", 15f, kit.muted), 6)
        details = kit.text("", 14f, kit.muted).apply {
            visibility = View.GONE
            setTextIsSelectable(true)
        }
        add(kit.button("Chi tiết kỹ thuật") { details.visibility = if (details.visibility == View.GONE) View.VISIBLE else View.GONE }, 12)
        add(details, 10)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(kit.surface)
            clipToPadding = false
            addView(col)
            setOnApplyWindowInsetsListener { v, i ->
                val (top, bottom) = bars(i)
                v.setPadding(kit.px(20), top + kit.px(8), kit.px(20), bottom + kit.px(24))
                i
            }
        })
        WatchLink.start(this)
        Roads.load(this, onFail = {
            if (!isDestroyed) Toast.makeText(this, "Chưa mở được dữ liệu đường. Đóng hẳn app rồi mở lại; vẫn vậy thì cài lại bản mới nhất.", Toast.LENGTH_LONG).show()
        })
        installAfterGrant = savedInstanceState == null && intent.getBooleanExtra(INSTALL, false)
        if (installAfterGrant && !Updater.mayInstall(this)) explainInstall()
    }

    @Suppress("DEPRECATION") // máy Android 10 chưa có WindowInsets.Type
    private fun bars(i: WindowInsets): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= 30) i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).let { it.top to it.bottom }
        else i.systemWindowInsetTop to i.systemWindowInsetBottom

    @Suppress("UseSwitchCompatOrMaterialCode") // app không dùng AppCompat
    private fun switch(label: String, on: Boolean, onChange: (Boolean) -> Unit) = Switch(this).apply {
        text = label
        textSize = 17f
        typeface = Kit.regular(this@MainActivity)
        setTextColor(kit.ink)
        minHeight = kit.px(52)
        isChecked = on
        setOnCheckedChangeListener { _, v -> onChange(v) }
    }

    // --- chuẩn bị ---

    private fun locationState(): Triple<Boolean, String, String> = when {
        !DriveService.hasLocation(this) -> Triple(false, "Cần để dẫn đường và cảnh báo. Chọn vị trí chính xác.", "Cho phép")
        else -> Triple(true, "Đã cho phép", "")
    }

    /** Android chỉ để app bật cảnh báo từ phía sau khi có đủ hai thứ: vị trí "Luôn cho phép" và miễn tiết kiệm pin. */
    private fun autoState(): Triple<Boolean, String, String> = when {
        !DriveService.hasLocation(this) -> Triple(false, "Cho phép vị trí trước", "")
        !DriveService.hasBackgroundLocation(this) -> Triple(false, "Chọn vị trí “${alwaysLabel()}” để cảnh báo tự bật. Nếu không, hãy mở gnavigator một lần sau khi bấm đi ở Google Maps.", "Đổi")
        !DriveService.mayStartBehind(this) -> Triple(false, "Còn một bước: cho app chạy ở phía sau, nếu không Android sẽ chặn việc tự bật", "Cho phép")
        // Smart mode của ColorOS cho app ngủ dù đã đủ quyền Android; app không đọc được mục này nên chỉ nhắc.
        COLOR_OS -> Triple(true, "Đã đủ quyền của Android. Máy OnePlus, OPPO cần thêm: mở Battery usage, chọn “Allow background activity”.", "Mở")
        else -> Triple(true, "Cảnh báo tự bật khi Google Maps dẫn đường", "")
    }

    @SuppressLint("BatteryLife") // app tự cài, không qua Play; chỉ chạy trong lúc đi đường
    private fun allowAuto() {
        if (!DriveService.hasBackgroundLocation(this)) return askLocation()
        if (DriveService.mayStartBehind(this)) return openAppInfo()
        runCatching { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", packageName, null))) }
            .onFailure { openAppInfo() }
    }

    private fun openAppInfo() = startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

    /** Đúng chữ Android đang hiện, theo ngôn ngữ của máy ("Allow all the time"). */
    private fun alwaysLabel(): CharSequence =
        if (Build.VERSION.SDK_INT >= 30) packageManager.backgroundPermissionOptionLabel else "Luôn cho phép"

    /**
     * Lần đầu: hỏi quyền vị trí và thông báo. Lần sau: mở chỗ chọn "Luôn cho phép", cần để tự bật
     * cảnh báo khi Google Maps bắt đầu dẫn đường (Android bắt hỏi riêng hai bước).
     */
    private fun askLocation() {
        if (!DriveService.hasLocation(this)) {
            val wanted = arrayListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
            requestPermissions(wanted.toTypedArray(), ASK_LOCATION)
        } else {
            askedAt = SystemClock.elapsedRealtime()
            requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), ASK_ALWAYS)
        }
    }

    /** Đã từ chối hai lần thì Android không hỏi nữa: mở thẳng trang quyền của app. */
    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        val refused = permissions.indices.any {
            permissions[it] != Manifest.permission.POST_NOTIFICATIONS && permissions[it] != Manifest.permission.ACCESS_COARSE_LOCATION &&
                results[it] != PackageManager.PERMISSION_GRANTED && !shouldShowRequestPermissionRationale(permissions[it])
        }
        // Với "Luôn cho phép": trả lời ngay lập tức nghĩa là Android không hỏi nữa, chứ không phải vừa xem rồi bỏ qua.
        if (refused && (code == ASK_LOCATION || SystemClock.elapsedRealtime() - askedAt < NOT_ASKED_MS)) openAppInfo()
        refresh()
    }

    private fun watchState(): Triple<Boolean, String, String> = when {
        !garminConnectInstalled() -> Triple(false, "Cài app Garmin Connect và ghép đồng hồ trước", "")
        WatchLink.silent -> Triple(false, "Garmin Connect chưa trả lời. Mở Garmin Connect, đợi nó hiện đồng hồ rồi quay lại đây.", "Mở")
        WatchLink.deviceName == null && !WatchLink.ready -> Triple(false, "Đang tìm đồng hồ…", "")
        WatchLink.deviceName == null -> Triple(false, "Garmin Connect chưa có đồng hồ nào. Mở Garmin Connect và ghép đồng hồ.", "Mở")
        !WatchLink.connected -> Triple(false, "${WatchLink.deviceName} đang mất kết nối", "Tìm lại")
        WatchLink.watchApp == "chưa cài" -> Triple(false, "${WatchLink.deviceName} đã nối nhưng chưa cài gnavigator", "Tìm lại")
        !WatchLink.appOpen -> Triple(true, "${WatchLink.deviceName} đã nối, chưa mở app trên đồng hồ", "")
        else -> Triple(true, "${WatchLink.deviceName} đã nối", "")
    }

    /** Bluetooth của máy nối rồi vẫn chưa đủ: app nói chuyện với đồng hồ qua Garmin Connect. */
    private fun fixWatch() {
        val garmin = if (WatchLink.silent || WatchLink.deviceName == null) packageManager.getLaunchIntentForPackage(GARMIN_CONNECT) else null
        if (garmin != null) startActivity(garmin) else WatchLink.findAgain(this)
        refresh()
    }

    // --- cập nhật ---

    private var shownUpdate = ""

    private fun refreshUpdate() {
        val name = Updater.latest?.versionName
        val current = Updater.currentName(this)
        val text = Updater.error ?: when (Updater.step) {
            Updater.Step.IDLE -> "Đang dùng bản $current"
            Updater.Step.CHECKING -> "Đang kiểm tra…"
            Updater.Step.UP_TO_DATE -> "Bản $current là mới nhất"
            Updater.Step.AVAILABLE -> "Có bản $name (${Updater.latest?.sizeText})"
            Updater.Step.DOWNLOADING -> "Đang tải bản $name: ${Updater.percent}%"
            Updater.Step.READY -> "Bản $name đã tải xong"
            Updater.Step.INSTALLING -> "Đang cài bản $name. App sẽ tự đóng khi xong."
            Updater.Step.FAILED -> ""
        }
        if (updateText.text.toString() != text) updateText.text = text
        val newer = (Updater.latest?.versionCode ?: 0) > Updater.currentCode(this)
        val key = "${Updater.step}$newer"
        if (key == shownUpdate) return
        shownUpdate = key
        updateNotes.text = if (newer) Updater.latest!!.notes.joinToString("\n") else ""
        updateNotes.visibility = if (updateNotes.text.isEmpty()) View.GONE else View.VISIBLE
        updateButton.removeAllViews()
        val busy = Updater.step in listOf(Updater.Step.CHECKING, Updater.Step.DOWNLOADING, Updater.Step.INSTALLING)
        if (!busy) updateButton.addView(
            if (newer) kit.button("Cập nhật", R.drawable.ic_system_update, Kit.SIGN, Color.WHITE, ::installUpdate)
            else kit.button("Kiểm tra bản mới", R.drawable.ic_system_update) { Updater.check(this); refresh() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    private fun installUpdate() {
        if (Updater.mayInstall(this)) Updater.install(this) else explainInstall()
        refresh()
    }

    private fun explainInstall() {
        installAfterGrant = true
        AlertDialog.Builder(this).setTitle("Cho phép gnavigator tự cập nhật")
            .setMessage("Ở màn hình tiếp theo, bật công tắc cho gnavigator rồi quay lại. Chỉ cần làm một lần.")
            .setPositiveButton("Mở cài đặt") { _, _ ->
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            }
            .setNegativeButton("Để sau") { _, _ -> installAfterGrant = false }.show()
    }

    override fun onResume() {
        super.onResume()
        Updater.screen = this
        if (installAfterGrant && Updater.mayInstall(this)) {
            installAfterGrant = false
            Updater.install(this)
        }
        if (WatchLink.silent) WatchLink.findAgain(this) // vừa mở Garmin Connect rồi quay lại
        handler.post(refresher)
    }

    override fun onPause() {
        if (Updater.screen === this) Updater.screen = null
        handler.removeCallbacks(refresher)
        super.onPause()
    }

    override fun onDestroy() {
        voice?.close()
        super.onDestroy()
    }

    // --- gói biển báo ---

    @Deprecated("Activity thường, không dùng AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != PICK_PACK || resultCode != RESULT_OK || uri == null) return
        val resolver = applicationContext.contentResolver
        Roads.importPack(this, { resolver.openInputStream(uri) }) { error ->
            Toast.makeText(applicationContext, if (error == null) "Đã nạp gói biển báo" else "Không nạp được: $error", Toast.LENGTH_LONG).show()
            if (!isDestroyed) refresh()
        }
    }

    private fun refreshPack() {
        val p = Roads.pack
        val s = if (p == null && Roads.packBroken) "Tệp gói trong máy bị hỏng nên chưa dùng được. " +
            (if (PackSync.isOn(this)) "Bấm Kiểm tra gói mới để tải lại." else "Hãy chọn lại tệp gói.")
        else if (p == null) "Chưa nạp. Có gói thì app báo biển sắp tới khi đang chạy, hiện biển tốc độ trên bản đồ và thêm camera thấy trong ảnh."
        else "Đang dùng ${p.signs.size} biển, ${p.cameras.size} camera. Có thể sai hoặc đã cũ, hãy nhìn biển thật. " + (Roads.data?.signLimitCount ?: 0).let { n -> if (n > 0) "$n đoạn đường lấy giới hạn tốc độ theo biển." else "Gói này chưa có giới hạn tốc độ." } + "\n${p.note}"
        if (packText.text.toString() != s) packText.text = s
        packRemove.visibility = if (p == null && !Roads.packBroken) View.GONE else View.VISIBLE
        val on = PackSync.isOn(this)
        val at = PackSync.checkedAt(this)
        val sync = when {
            PackSync.busy -> "Đang kiểm tra gói mới…"
            !on -> "Gói để ở kho riêng của bạn, nên app cần một mã chỉ đọc. Dán mã một lần, sau đó app tự lấy gói mới."
            else -> "Tự cập nhật gói đang bật. " + (PackSync.error(this) ?: "Kiểm tra lần cuối lúc ${SimpleDateFormat("HH:mm dd/MM", Locale.US).format(Date(at))}.")
        }
        if (syncText.text.toString() != sync) syncText.text = sync
        syncOn.visibility = if (on) View.GONE else View.VISIBLE
        syncRow.visibility = if (on) View.VISIBLE else View.GONE
    }

    private fun syncDone(error: String?, ok: String) {
        Toast.makeText(applicationContext, error ?: ok, Toast.LENGTH_LONG).show()
        if (!isDestroyed) refresh()
    }

    private fun askToken() {
        val box = EditText(this).apply {
            hint = "github_pat_…"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this).setTitle("Tự cập nhật gói")
            .setMessage("1. Bấm Tạo mã, đăng nhập GitHub.\n2. Ở Repository access, chọn Only select repositories rồi chọn ${PackSource.REPO}.\n" +
                "3. Bấm Generate token, chép mã.\n4. Quay lại app, bấm lại nút này rồi dán vào ô dưới.\n\nMã chỉ đọc được kho đó và chỉ nằm trong máy này.")
            .setView(LinearLayout(this).apply {
                setPadding(kit.px(20), 0, kit.px(20), 0)
                addView(box, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            })
            .setPositiveButton("Bật") { _, _ ->
                if (box.text.isBlank()) return@setPositiveButton
                PackSync.turnOn(this, box.text.toString()) { e -> syncDone(e, "Đã bật. Gói biển báo là bản mới nhất") }
                refresh()
            }
            .setNeutralButton("Tạo mã") { _, _ -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PackSource.NEW_TOKEN))) } }
            .setNegativeButton("Bỏ qua", null).show()
    }

    // --- trạng thái ---

    private fun listenerAllowed(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(this, NavListener::class.java).flattenToString()
        return flat.split(':').any { it == me }
    }

    private fun refresh() {
        items.forEach { it.update() }
        refreshUpdate()
        refreshPack()
        val missing = voice?.state == Voice.State.NO_VIETNAMESE || voice?.state == Voice.State.NO_ENGINE
        voiceText.text = if (missing) "Máy chưa có giọng tiếng Việt nên app chỉ kêu bíp. Cài giọng tiếng Việt rồi bấm Nghe thử lại."
        else "Ví dụ: “Phía trước 300 mét có camera phạt nguội.” Âm lượng theo nút chỉnh nhạc. Đang gọi điện thì app không đọc."
        voiceFix.visibility = if (missing) View.VISIBLE else View.GONE
        val reports = ReportLog.lines(this).size
        val s = if (reports == 0) "Đang lái mà thấy app báo sai hoặc thiếu, bấm nút lá cờ trên bản đồ. App ghi lại chỗ đó để lần quét sau xem trước."
        else "Đã ghi $reports chỗ. Tệp gửi đi có vị trí từng chỗ, chỉ gửi cho người bạn tin."
        if (reportText.text.toString() != s) reportText.text = s
        reportRow.visibility = if (reports == 0) View.GONE else View.VISIBLE
        if (details.visibility == View.VISIBLE) refreshDetails()
    }

    private fun refreshDetails() {
        val r = WatchLink.relay
        val last = WatchLink.lastSentAt
        val time = if (last == 0L) "-" else SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(last))
        details.text = buildString {
            appendLine("Dịch vụ đọc thông báo: " + if (NavListener.connected) "đang chạy" else "chưa chạy")
            appendLine()
            appendLine("Dữ liệu đường: ${Roads.state}")
            appendLine("Cảnh báo tốc độ và camera: ${DriveService.state}")
            DriveService.engine?.let { e ->
                appendLine("  ${e.road.ifEmpty { "chưa rõ đường" }}: ${e.speedKmh} km/h, giới hạn " + when (e.limit.confidence) {
                    0 -> "không rõ"
                    1 -> "${e.limit.kmh} (theo luật)"
                    else -> "${e.limit.kmh} (theo OSM hoặc biển)"
                } + if (e.over) ", ĐANG VƯỢT" else "")
                appendLine("  Camera phía trước: " + when {
                    e.cameraM >= 0 -> "${e.cameraM} m"
                    e.maybeCameraM >= 0 -> "${e.maybeCameraM} m " + if (e.isSpot) "(chỗ hay phạt)" else "(chưa chắc)"
                    else -> "không"
                })
                appendLine("  GPS: ${DriveService.fixes} lần, sai số ${DriveService.lastAccuracyM} m")
            }
            appendLine("Chuyến gần nhất: ${DriveService.lastTrip(this@MainActivity)}")
            appendLine("Gửi sang đồng hồ trong chuyến đó: ${DriveService.lastSends(this@MainActivity)}")
            appendLine("Không tự bật được: ${DriveService.lastRefusal(this@MainActivity)}")
            appendLine("Vị trí: " + when {
                !DriveService.hasLocation(this@MainActivity) -> "chưa cho phép"
                !DriveService.hasBackgroundLocation(this@MainActivity) -> "chỉ khi dùng app"
                else -> "luôn cho phép"
            } + ", miễn tiết kiệm pin: " + if (DriveService.mayStartBehind(this@MainActivity)) "có" else "không")
            appendLine()
            appendLine("Garmin Connect: " + if (garminConnectInstalled()) "có" else "không thấy")
            appendLine("Connect IQ: ${WatchLink.sdkState}" + if (WatchLink.silent) ", không trả lời, đã gọi ${WatchLink.tries} lần" else "")
            appendLine("Đồng hồ: ${WatchLink.deviceName ?: "-"} (${WatchLink.deviceState})")
            appendLine("App gnavigator trên đồng hồ: ${WatchLink.watchApp}, " + if (WatchLink.appOpen) "đang mở" else "chưa thấy mở")
            appendLine("Gọi app đồng hồ mở: ${WatchLink.openReply}")
            WatchLink.speedReport?.let { appendLine("Đo trên đồng hồ: $it") }
            appendLine()
            appendLine("Bước dẫn đường đọc được: ${NavListener.parsed}")
            appendLine("Đang tìm lại đường: ${NavListener.rerouting}")
            appendLine("Góc rẽ khi Google Maps dẫn: ${DriveService.cornerCounts(this@MainActivity)}")
            appendLine("Thông điệp: gửi ${r.sent}, bỏ qua ${r.skipped}, lỗi ${r.failed}")
            appendLine("Gửi lần cuối: $time")
            WatchLink.lastMessage?.let { m -> appendLine("  " + when (m["k"]) {
                "g" -> "${m["m"]} ${m["d"]} m · ${m["n"]}"
                "s" -> "tốc độ ${m["kmh"]}, giới hạn ${m["lim"]}"
                "a" -> "rung ${m["p"]}"
                "p" -> "camera quanh đây"
                "r" -> "hình tuyến, khối ${(m["i"] as Int) + 1}/${m["of"]}"
                "b" -> "bản đồ quanh xe, lớp ${m["l"]}, khối ${(m["i"] as Int) + 1}/${m["of"]}"
                else -> "lệnh ${m["x"]}"
            }) }
            WatchLink.lastError?.let { appendLine("Lỗi gần nhất: $it") }
            appendLine("Thông báo không kèm hình: ${NavListener.noIcon}")
            Roads.data?.let { appendLine(); appendLine("Dữ liệu: ${it.note}") }
        }
    }

    private fun garminConnectInstalled(): Boolean = try {
        packageManager.getPackageInfo(GARMIN_CONNECT, 0)
        true
    } catch (e: Exception) {
        false
    }

    companion object {
        /** Mở màn này để cài bản mới ngay sau khi được phép. */
        const val INSTALL = "install"
        private const val GARMIN_CONNECT = "com.garmin.android.apps.connectmobile"
        private const val ASK_LOCATION = 1
        private const val ASK_ALWAYS = 2
        private const val PICK_PACK = 3
        private const val NOT_ASKED_MS = 400L
        private val COLOR_OS = Build.MANUFACTURER.lowercase() in listOf("oneplus", "oppo", "realme")
    }
}
