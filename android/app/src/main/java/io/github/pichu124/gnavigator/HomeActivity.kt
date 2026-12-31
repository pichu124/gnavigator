package io.github.pichu124.gnavigator

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import io.github.pichu124.gnavigator.gmaps.TurnAlerts
import io.github.pichu124.gnavigator.link.WatchLink
import io.github.pichu124.gnavigator.route.Place
import io.github.pichu124.gnavigator.route.Route
import io.github.pichu124.gnavigator.safety.Fix
import io.github.pichu124.gnavigator.safety.Vehicle
import io.github.pichu124.gnavigator.ui.Flat
import io.github.pichu124.gnavigator.ui.Format
import io.github.pichu124.gnavigator.ui.HeadingRule
import io.github.pichu124.gnavigator.ui.HudView
import io.github.pichu124.gnavigator.ui.Kit
import io.github.pichu124.gnavigator.ui.RoadMapView
import io.github.pichu124.gnavigator.update.PackSync
import io.github.pichu124.gnavigator.update.Updater
import java.util.Calendar

/**
 * Màn hình chính: bản đồ, chỉ dẫn giống đồng hồ, và bảng dưới cùng đổi theo việc đang làm.
 * Chọn nơi đến bằng ô tìm, nút Nhà / Cơ quan / nơi vừa đi, nhấn giữ trên bản đồ, hoặc "Chia sẻ" từ
 * Google Maps. Không chọn nơi đến thì vẫn hiện chỉ dẫn đọc từ Google Maps.
 */
class HomeActivity : Activity() {
    /** Bảng dưới cùng đang ở trạng thái nào. */
    private enum class Sheet { IDLE, WAIT, PREVIEW, SAVE, NAV, DRIVING }

    /** Đang chọn chỗ để lưu thành Nhà hoặc Cơ quan. */
    private enum class Slot(val label: String, val icon: Int) { HOME("Nhà", R.drawable.ic_home), WORK("Cơ quan", R.drawable.ic_work) }

    private class Row(val icon: Int, val title: String, val sub: String, val place: Place?, val removable: Boolean = false)

    lateinit var map: RoadMapView; private set
    private lateinit var kit: Kit
    private lateinit var hud: HudView
    private lateinit var searchBar: LinearLayout
    private lateinit var searchBox: EditText
    private lateinit var results: ListView
    private lateinit var sheet: LinearLayout
    private lateinit var recenter: View
    private lateinit var report: View
    private lateinit var sound: ImageView
    private var sheetTitle: TextView? = null
    private var sheetSub: TextView? = null
    private var watchText: TextView? = null

    private val handler = Handler(Looper.getMainLooper())
    private var here: Fix? = null
    private var chosen: Place? = null
    private var preview: Route? = null
    /** Các tuyến để chọn, có cả [preview]; rỗng trong lúc còn đang tìm tuyến khác. */
    private var choices: List<Navigator.Choice> = emptyList()
    private var slot: Slot? = null
    private var planning = false
    private var message: String? = null
    private var rows: List<Row> = emptyList()
    private var shownSheet = ""
    private var insetTop = 0
    private var insetBottom = 0

    private fun px(v: Int) = kit.px(v)

    private val refresher = object : Runnable {
        override fun run() {
            WatchLink.start(this@HomeActivity)
            refresh()
            handler.postDelayed(this, 500)
        }
    }
    private val headings = HeadingRule()
    @Suppress("DEPRECATION") // cách mới cần Android 11
    private val compass by lazy { Compass(this, { windowManager.defaultDisplay.rotation }, ::faceCompass) }
    private fun faceCompass() { map.facing = headings.facing(compass.heading, SystemClock.elapsedRealtime()) }
    private val feed by lazy { PositionFeed(this) { if (!DriveService.running) onFix(it) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        kit = Kit(this)
        val root = FrameLayout(this)
        map = RoadMapView(this)
        hud = HudView(this, WatchLink.hud)
        root.addView(map)
        root.addView(hud)
        buildSheet(root)
        buildSearch(root)
        setContentView(root)
        root.setOnApplyWindowInsetsListener { _, insets -> applyInsets(insets); insets }
        map.onFollowChanged = { refresh() }
        map.onLongPress = { lat, lon -> if (!Navigator.active) choose(Place("Điểm đã chọn", lat, lon, 0.0, false)) }

        WatchLink.start(this)
        Roads.load(this) { map.setData(it) }
        Updater.onAppOpened(this)
        PackSync.onAppOpened(this)
        lastKnown()?.let { onFix(it, ageMs = SystemClock.elapsedRealtime() - it.timeMs) }
        if (savedInstanceState == null) {
            handleIntent(intent)
            if (!DriveService.hasLocation(this)) askLocation()
        }
    }

    // --- ô tìm ---

    private fun buildSearch(root: FrameLayout) {
        searchBox = EditText(this).apply {
            hint = "Tìm nơi đến"
            textSize = 19f
            typeface = Kit.regular(this@HomeActivity)
            setTextColor(kit.ink)
            setHintTextColor(kit.muted)
            isSingleLine = true
            background = null
            setPadding(px(12), 0, px(8), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable) = search(s.toString())
            })
            setOnFocusChangeListener { _, on -> if (on) search(text.toString()) }
        }
        searchBar = kit.row(kit.icon(R.drawable.ic_search, kit.muted)).apply {
            background = kit.plate(kit.surface, 14)
            elevation = px(4).toFloat()
            setPadding(px(16), 0, px(4), 0)
            minimumHeight = px(56)
            addView(searchBox, LinearLayout.LayoutParams(0, px(56), 1f))
            addView(kit.iconButton(R.drawable.ic_settings, "Cài đặt", color = kit.muted) { startActivity(Intent(this@HomeActivity, MainActivity::class.java)) })
        }
        root.addView(searchBar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        results = ListView(this).apply {
            background = kit.plate(kit.surface, 14)
            clipToOutline = true
            elevation = px(4).toFloat()
            divider = null
            visibility = View.GONE
            setOnItemClickListener { _, _, i, _ -> rows.getOrNull(i)?.place?.let(::choose) }
        }
        root.addView(results, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
    }

    private fun search(query: String) {
        if (query.trim().length < 2) {
            showRows(if (searchBox.hasFocus()) savedRows() else emptyList())
            return
        }
        val at = here?.let { it.lat to it.lon } ?: CENTER
        Navigator.find(this, query, at.first, at.second) { list ->
            if (searchBox.text.toString() != query) return@find
            showRows(list.map {
                Row(if (it.isRoad) R.drawable.ic_route else R.drawable.ic_place, it.name, "Cách ${Format.distanceText(it.distM.toInt())}", it)
            }.ifEmpty { listOf(Row(R.drawable.ic_search, "Không thấy nơi này", "Tìm trong Google Maps rồi bấm Chia sẻ, chọn gnavigator.", null)) })
        }
    }

    private fun savedRows(): List<Row> {
        val s = Roads.places(this)
        fun sub(p: Place) = here?.let { "Cách ${Format.distanceText(p.distanceTo(it.lat, it.lon).toInt())}" } ?: ""
        return listOfNotNull(
            s.home?.let { Row(Slot.HOME.icon, Slot.HOME.label, sub(it), it) },
            s.work?.let { Row(Slot.WORK.icon, Slot.WORK.label, sub(it), it) },
        ) + s.recent.map { Row(R.drawable.ic_history, it.name, sub(it), it, removable = true) }
    }

    private fun showRows(list: List<Row>) {
        rows = list
        results.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        results.adapter = object : BaseAdapter() {
            override fun getCount() = list.size
            override fun getItem(i: Int) = list[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun isEnabled(i: Int) = list[i].place != null
            override fun getView(i: Int, old: View?, parent: ViewGroup): View {
                val r = list[i]
                val texts = kit.column(kit.text(r.title, 18f).apply { maxLines = 2 })
                if (r.sub.isNotEmpty()) texts.addView(kit.text(r.sub, 15f, kit.muted))
                texts.setPadding(px(14), 0, 0, 0)
                return kit.row(kit.icon(r.icon, kit.muted)).apply {
                    setPadding(px(16), px(10), px(6), px(10))
                    addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    if (r.removable) addView(kit.iconButton(R.drawable.ic_close, "Xoá ${r.title}", color = kit.muted, size = 48) {
                        Roads.places(this@HomeActivity).forget(r.place!!)
                        Roads.keepPlaces(this@HomeActivity)
                        shownSheet = ""
                        search(searchBox.text.toString())
                    }.apply { isFocusable = false })
                }
            }
        }
    }

    private fun closeSearch() {
        searchBox.setText("")
        searchBox.clearFocus()
        results.visibility = View.GONE
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(searchBox.windowToken, 0)
    }

    // --- bảng dưới cùng ---

    private fun buildSheet(root: FrameLayout) {
        recenter = kit.iconButton(R.drawable.ic_my_location, "Về vị trí của tôi", kit.surface, kit.link, 56) { map.follow() }.apply {
            elevation = px(4).toFloat()
        }
        root.addView(recenter, FrameLayout.LayoutParams(px(56), px(56), Gravity.BOTTOM or Gravity.END))
        report = kit.iconButton(R.drawable.ic_flag, "Báo camera hoặc biển sai", kit.surface, kit.link, 56) { reportHere() }.apply {
            elevation = px(4).toFloat()
            visibility = View.GONE
        }
        root.addView(report, FrameLayout.LayoutParams(px(56), px(56), Gravity.BOTTOM or Gravity.START))
        sound = kit.iconButton(R.drawable.ic_volume_up, "Tắt giọng đọc", kit.surface, kit.link, 56) {
            Voice.setOn(this, !Voice.isOn(this))
            Toast.makeText(this, if (Voice.isOn(this)) "Đã bật giọng đọc camera" else "Đã tắt giọng đọc camera", Toast.LENGTH_SHORT).show()
            refresh()
        }.apply {
            elevation = px(4).toFloat()
            visibility = View.GONE
        }
        root.addView(sound, FrameLayout.LayoutParams(px(56), px(56), Gravity.BOTTOM or Gravity.START))
        sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            elevation = px(8).toFloat()
            clipToPadding = false
            isClickable = true // chạm vào bảng không kéo bản đồ
        }
        root.addView(sheet, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        sheet.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placeRecenter() }
    }

    private fun placeRecenter() {
        for (v in listOf(recenter, report, sound)) {
            val lp = v.layoutParams as FrameLayout.LayoutParams
            val bottom = sheet.height + px(12) + if (v === sound && !DriveService.isDemo) px(68) else 0 // nằm trên nút lá cờ
            if (lp.bottomMargin == bottom) continue
            lp.setMargins(px(12), 0, px(12), bottom)
            v.post { v.layoutParams = lp }
        }
    }

    @Suppress("DEPRECATION") // máy Android 10 chưa có WindowInsets.Type
    private fun applyInsets(insets: WindowInsets) {
        var bars = 0
        if (Build.VERSION.SDK_INT >= 30) {
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            insetTop = b.top
            bars = b.bottom
            insetBottom = maxOf(b.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom)
        } else {
            insetTop = insets.systemWindowInsetTop
            insetBottom = insets.systemWindowInsetBottom
            bars = insetBottom
        }
        hud.insetTop = insetTop
        hud.insetBottom = bars
        margins(searchBar, insetTop + px(10), 0)
        margins(results, insetTop + px(74), insetBottom + px(12))
        padSheet()
        hud.invalidate()
    }

    private fun padSheet() = sheet.setPadding(px(16), px(14), px(16), insetBottom + px(14))

    private fun margins(v: View, top: Int, bottom: Int) {
        v.layoutParams = (v.layoutParams as FrameLayout.LayoutParams).apply { setMargins(px(12), top, px(12), bottom) }
    }

    /** Chọn trạng thái của bảng; chỉ dựng lại khi trạng thái đổi, còn lại chỉ thay chữ. */
    private fun refresh() {
        val nav = Navigator.active
        val h = WatchLink.hud
        val busy = nav || h.guiding || DriveService.running
        if (!busy) hud.big = false
        searchBar.visibility = if (nav || h.guiding || hud.big) View.GONE else View.VISIBLE
        recenter.visibility = if (map.auto || hud.big) View.GONE else View.VISIBLE
        val driving = DriveService.running && !hud.big
        sound.visibility = if (driving) View.VISIBLE else View.GONE
        val on = Voice.isOn(this)
        sound.setImageResource(if (on) R.drawable.ic_volume_up else R.drawable.ic_volume_off)
        sound.contentDescription = if (on) "Tắt giọng đọc" else "Bật giọng đọc"
        report.visibility = if (driving && !DriveService.isDemo) View.VISIBLE else View.GONE
        map.visibility = if (hud.big) View.INVISIBLE else View.VISIBLE
        if (nav) map.setRoute(Navigator.route) else if (chosen == null) map.setRoute(DriveService.line?.route)
        val kind = when {
            nav -> Sheet.NAV
            chosen != null && slot != null -> Sheet.SAVE
            chosen != null -> if (preview != null) Sheet.PREVIEW else Sheet.WAIT
            DriveService.running || h.guiding -> Sheet.DRIVING
            else -> Sheet.IDLE
        }
        map.coveredTop = insetTop + if (h.guiding) hud.stripHeight().toInt() else px(76)
        map.coveredBottom = sheet.height
        val ahead = DriveService.engine
        hud.signs = ahead?.signs.orEmpty()
        map.panels = hud.panels()
        map.turnM = h.stepM.coerceAtLeast(0).takeIf { h.guiding && !Navigator.rerouting && h.maneuver in TurnAlerts.ALERTED }
        map.nextRoad = if (h.guiding) h.road else ""
        map.tick(driving = kind == Sheet.NAV || kind == Sheet.DRIVING)
        map.setOthers(if (kind == Sheet.PREVIEW) choices.map { it.route }.filter { it !== preview } else emptyList())
        val update = if (kind == Sheet.IDLE) updateLine() else null
        val key = "$kind|${choices.size}|${choices.indexOfFirst { it.route === preview }}|${hud.big}|${Roads.vehicle(this)}|${chosen?.name}|$slot|$update|${DriveService.running}|${if (kind == Sheet.IDLE) message else null}|${DriveService.hasLocation(this)}|${Roads.places(this).write().hashCode()}"
        if (key != shownSheet) {
            shownSheet = key
            fillSheet(kind, update)
        }
        fillTexts(kind)
        updateBack()
        hud.invalidate()
        if (busy) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun fillSheet(kind: Sheet, update: String?) {
        // Màn mũi tên nền đen nên bảng cũng tối, kể cả ban ngày.
        val k = if (hud.big) Kit(this, night = true) else kit
        sheet.removeAllViews()
        sheet.background = k.plate(if (hud.big) Color.BLACK else k.surface, 18).apply {
            cornerRadii = FloatArray(8) { if (it < 4) px(18).toFloat() else 0f }
        }
        padSheet()
        if (Build.VERSION.SDK_INT >= 30) { // chữ trên thanh trạng thái phải đọc được trên nền đang hiện
            val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (k.night) 0 else light, light)
        }
        sheetTitle = null
        sheetSub = null
        watchText = null
        when (kind) {
            Sheet.IDLE -> idleSheet(k, update)
            Sheet.WAIT, Sheet.PREVIEW, Sheet.SAVE -> placeSheet(k, kind)
            Sheet.NAV, Sheet.DRIVING -> goingSheet(k, kind)
        }
    }

    private fun gap(v: View, top: Int = 12) = sheet.addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        .apply { if (sheet.childCount > 0) topMargin = px(top) })

    private fun stretch(row: LinearLayout, v: View, left: Int = 0) =
        row.addView(v, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = px(left) })

    private fun idleSheet(k: Kit, update: String?) {
        message?.let { m ->
            val note = k.row()
            stretch(note, k.text(m, 17f))
            note.addView(k.iconButton(R.drawable.ic_close, "Đóng") { forget() })
            gap(note)
        }
        if (slot != null) return // đang chọn chỗ cho Nhà hoặc Cơ quan: chỉ để lời nhắc
        if (update != null) gap(kit.button(update, R.drawable.ic_system_update, onClick = ::installUpdate))
        if (!DriveService.hasLocation(this))
            gap(k.button("Cho phép vị trí để bắt đầu", R.drawable.ic_location_on, Kit.SIGN, Color.WHITE) { askLocation() })
        val saved = Roads.places(this)
        val quick = k.row()
        fun add(icon: Int, label: String, held: (() -> Unit)? = null, onClick: () -> Unit) = quick.addView(k.button(label, icon, onClick = onClick).apply {
            held?.let { setOnLongClickListener { _ -> it(); true } }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { if (quick.childCount > 0) leftMargin = px(8) })
        for (s in Slot.entries) {
            val p = if (s == Slot.HOME) saved.home else saved.work
            if (p != null) add(s.icon, s.label, held = { editSlot(s) }) { choose(p) } else add(s.icon, "Lưu ${s.label}") { pickFor(s) }
        }
        saved.recent.take(4).forEach { p -> add(R.drawable.ic_history, if (p.name.length > 22) p.name.take(21).trim() + "…" else p.name) { choose(p) } }
        val strip = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(px(16), 0, px(16), 0)
            addView(quick)
        }
        gap(strip)
        (strip.layoutParams as LinearLayout.LayoutParams).apply { leftMargin = -px(16); rightMargin = -px(16) } // cuộn sát mép màn hình
        gap(vehicleChoice(k))
        // Chọn nơi đến thì cảnh báo tự bật; nút này chỉ cho lúc lái mà không cần chỉ đường, nên để nhỏ.
        gap(k.row(k.button("Chỉ cảnh báo, không dẫn đường", R.drawable.ic_speed) {
            if (DriveService.hasLocation(this)) DriveService.startByHand(this) else askLocation()
            refresh()
        }.apply {
            minimumHeight = px(48)
            (getChildAt(1) as TextView).textSize = 15f
        }).apply { gravity = Gravity.CENTER })
        watchText = k.text("", 15f, k.muted)
        gap(k.row(k.icon(R.drawable.ic_watch, k.muted, 18)).apply {
            gravity = Gravity.CENTER
            addView(watchText!!.apply { setPadding(px(6), 0, 0, 0) })
        }, 10)
    }

    private fun vehicleChoice(k: Kit) = k.choice(
        listOf(R.drawable.ic_two_wheeler to Vehicle.MOTORCYCLE.label, R.drawable.ic_directions_car to Vehicle.CAR.label),
        if (Roads.vehicle(this) == Vehicle.MOTORCYCLE) 0 else 1,
    ) {
        Roads.setVehicle(this, if (it == 0) Vehicle.MOTORCYCLE else Vehicle.CAR)
        // Hai loại xe đi đường khác nhau: tính lại tuyến đang xem.
        if (chosen != null) {
            preview = null
            message = null
            map.setRoute(null)
            planIfReady()
        }
        refresh()
    }

    private fun placeSheet(k: Kit, kind: Sheet) {
        sheetTitle = k.text("", 22f, k.ink, strong = true).apply { maxLines = 2 }
        sheetSub = k.text("", 17f, k.muted)
        val top = k.row()
        stretch(top, k.column(sheetTitle!!, sheetSub!!))
        if (kind != Sheet.SAVE) top.addView(k.iconButton(R.drawable.ic_star, "Lưu nơi này") { saveDialog() })
        top.addView(k.iconButton(R.drawable.ic_close, "Bỏ nơi này") { forget() })
        gap(top)
        when (kind) {
            Sheet.SAVE -> gap(k.button("Lưu làm ${slot!!.label}", slot!!.icon, Kit.SIGN, Color.WHITE) { store(slot!!, chosen!!); forget() })
            else -> {
                gap(vehicleChoice(k))
                if (kind == Sheet.PREVIEW) {
                    if (choices.size > 1) gap(k.cards(choices.mapIndexed { i, c -> Format.shortDuration(c.route.seconds) to choiceLabel(i, c) },
                        choices.indexOfFirst { it.route === preview }) { pickRoute(choices[it].route) })
                    val go = k.row()
                    go.addView(k.button("Bắt đầu", R.drawable.ic_navigation, Kit.SIGN, Color.WHITE) { begin(demo = false) },
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.6f))
                    stretch(go, k.button("Chạy thử", onClick = { begin(demo = true) }), 8)
                    gap(go)
                }
            }
        }
    }

    private fun goingSheet(k: Kit, kind: Sheet) {
        sheetTitle = k.text("", 28f, k.ink, strong = true).apply { maxLines = 1 }
        sheetSub = k.text("", 16f, k.muted).apply { maxLines = 2 }
        val row = k.row()
        stretch(row, k.column(sheetTitle!!, sheetSub!!))
        row.addView(k.iconButton(if (hud.big) R.drawable.ic_map else R.drawable.ic_watch, if (hud.big) "Xem bản đồ" else "Xem mũi tên lớn như đồng hồ", k.soft) {
            hud.big = !hud.big
            refresh()
        })
        val stop: (() -> Unit)? = when {
            kind == Sheet.NAV -> { -> Navigator.stop(this); forget() }
            DriveService.running -> { -> DriveService.stopByHand(this); refresh() }
            else -> null // chỉ dẫn của Google Maps: kết thúc ở Google Maps
        }
        if (stop == null) row.addView(k.button("Bật cảnh báo", null, Kit.SIGN, Color.WHITE) {
            if (DriveService.hasLocation(this)) DriveService.startByHand(this) else askLocation()
            refresh()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = px(8) })
        if (stop != null) row.addView(k.button(if (kind == Sheet.NAV) "Kết thúc" else "Dừng", null, Kit.RED, Color.WHITE, stop),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = px(8) })
        gap(row)
    }

    private fun fillTexts(kind: Sheet) {
        val h = WatchLink.hud
        val p = chosen
        val r = preview
        val title: String
        val sub: String
        when (kind) {
            Sheet.NAV -> {
                title = if (h.etaMin >= 0) "Đến ${Format.clock(h.etaMin)}" else "Đang đi"
                sub = when {
                    Navigator.rerouting -> "Đi lệch tuyến, đang tính lại…"
                    DriveService.isDemo -> "Chạy thử, còn ${Format.distanceText(h.remainM.coerceAtLeast(0))}"
                    h.remainM >= 0 -> remainText(h.etaMin, h.remainM)
                    else -> Navigator.destinationName
                }
            }
            Sheet.DRIVING -> {
                title = if (h.guiding) (if (h.etaMin >= 0) "Đến ${Format.clock(h.etaMin)}" else "Đang đi") else "Đang cảnh báo"
                sub = when {
                    !DriveService.running -> "Cảnh báo tốc độ và camera đang tắt"
                    h.guiding && h.remainM >= 0 -> "${remainText(h.etaMin, h.remainM)}, theo Google Maps"
                    h.guiding -> "Theo Google Maps"
                    h.hereRoad.isNotEmpty() -> h.hereRoad
                    else -> "Tốc độ và camera"
                }
            }
            Sheet.PREVIEW -> {
                title = p!!.name
                val short = p.distanceTo(r!!.lat.last(), r.lon.last()).toInt()
                val c = choices.firstOrNull { it.route === r }
                sub = "${Format.distanceText(r.lengthM.toInt())}, khoảng ${Format.duration(r.seconds)} nếu không kẹt xe" +
                    (if (c == null) "" else listOfNotNull(c.road.ifEmpty { null }?.let { "qua $it" }, if (c.cameras > 0) "${c.cameras} camera" else "không có camera",
                        if (c.lights > 0) "${c.lights} đèn đỏ" else null)
                        .joinToString(", ").replaceFirstChar(Char::uppercase).let { "\n$it" }) +
                    if (short > GAP_M) "\nTuyến dừng cách nơi đến ${Format.distanceText(short)}, app không có đường nhỏ ở đó" else ""
            }
            Sheet.SAVE -> { title = p!!.name; sub = "Xem ghim đỏ đã đúng chỗ chưa" }
            Sheet.WAIT -> { title = p!!.name; sub = message ?: if (here == null) "Đang chờ vị trí của bạn…" else "Đang tính tuyến…" }
            Sheet.IDLE -> { title = ""; sub = "" }
        }
        put(sheetTitle, title)
        put(sheetSub, sub)
        put(watchText, when {
            Roads.data == null -> "Đang mở bản đồ…"
            WatchLink.connected -> "Đồng hồ đã nối"
            else -> "Chưa nối đồng hồ, xem trong Cài đặt"
        })
    }

    private fun remainText(etaMin: Int, m: Int): String {
        val now = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
        val time = if (etaMin < 0) "" else Format.duration(Format.minutesTo(etaMin, now) * 60.0) + ", "
        return "Còn $time${Format.distanceText(m)}"
    }

    private fun put(v: TextView?, s: String) { if (v != null && v.text.toString() != s) v.text = s }

    // --- báo chỗ sai ---

    /** Lấy vị trí ngay lúc bấm. Đang lái thì khỏi cần chọn: vài giây sau tự ghi lại, về nhà xem sau. */
    private fun reportHere() {
        val at = here ?: return
        val e = DriveService.engine
        val now = System.currentTimeMillis()
        var done = false
        fun keep(kind: ReportLog.Kind) {
            if (done) return
            done = true
            ReportLog.add(this, ReportLog.line(now, kind, at.lat, at.lon, e?.heading ?: at.bearing, e?.speedKmh ?: 0, e?.limit?.kmh ?: 0, e?.road.orEmpty()))
            Toast.makeText(this, "Đã ghi. Xem và gửi trong Cài đặt.", Toast.LENGTH_SHORT).show()
        }
        val dialog = AlertDialog.Builder(this).setTitle("Chỗ này sai gì?")
            .setItems(ReportLog.Kind.entries.map { it.label }.toTypedArray()) { _, i -> keep(ReportLog.Kind.entries[i]) }
            .setNegativeButton("Bỏ") { _, _ -> done = true }
            .setOnCancelListener { done = true }.show()
        handler.postDelayed({
            if (!done && !isFinishing && !isDestroyed) {
                keep(ReportLog.Kind.OTHER)
                dialog.dismiss()
            }
        }, REPORT_WAIT_MS)
    }

    // --- cập nhật app ---

    private fun updateLine(): String? = when (Updater.step) {
        Updater.Step.AVAILABLE, Updater.Step.READY -> "Cập nhật lên bản ${Updater.latest?.versionName}"
        Updater.Step.DOWNLOADING -> "Đang tải bản mới ${Updater.percent / 10 * 10}%"
        Updater.Step.INSTALLING -> "Đang cài bản mới…"
        else -> null
    }

    /** Lần đầu phải xin quyền cài; phần đó nằm ở màn Cài đặt, kèm lời giải thích. */
    private fun installUpdate() {
        if (Updater.mayInstall(this)) Updater.install(this)
        else startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.INSTALL, true))
    }

    // --- nơi đến ---

    private fun choose(p: Place) {
        closeSearch()
        chosen = p
        preview = null
        message = null
        map.setTarget(p.lat, p.lon)
        map.setRoute(null)
        map.showPoint(p.lat, p.lon)
        if (slot == null) planIfReady()
        refresh()
    }

    private fun planIfReady() {
        val to = chosen ?: return
        val from = here ?: return
        if (planning || preview != null || message != null || slot != null) return
        planning = true
        val vehicle = Roads.vehicle(this)
        Navigator.plan(this, from, to) { r ->
            planning = false
            if (chosen !== to || Roads.vehicle(this) != vehicle) return@plan planIfReady()
            preview = r
            choices = emptyList()
            if (r == null) message = "Không tìm được tuyến. App chỉ có đường ở miền Bắc."
            map.setRoute(r)
            refresh()
            showWholeRoute()
            if (r != null) Navigator.choices(this, from, to, r) { list ->
                if (preview !== r || Navigator.active) return@choices // đã đổi nơi đến, đổi loại xe hoặc đã đi
                choices = list
                refresh()
                if (list.size > 1) showWholeRoute()
            }
        }
    }

    private fun showWholeRoute() = sheet.post { if (preview != null && !Navigator.active) map.showRoute(insetTop + px(86), sheet.height + px(24)) }

    private fun pickRoute(r: Route) {
        preview = r
        map.setRoute(r)
        refresh()
    }

    private fun choiceLabel(i: Int, c: Navigator.Choice) = when {
        i == 0 -> "Nên đi"
        c.route.wish.noMotorway -> "Không đi cao tốc"
        c.road.isEmpty() -> "Đường khác"
        else -> "Qua ${c.road}"
    }

    private fun begin(demo: Boolean) {
        val r = preview ?: return
        val to = chosen ?: return
        if (!DriveService.hasLocation(this)) return askLocation()
        Roads.places(this).visited(to)
        Roads.keepPlaces(this)
        Navigator.start(this, r, to, demo)
        map.follow()
        refresh()
    }

    private fun forget() {
        chosen = null
        preview = null
        message = null
        slot = null
        map.clearTarget()
        map.setRoute(null)
        map.follow()
        refresh()
    }

    // --- Nhà và Cơ quan ---

    private fun pickFor(s: Slot) {
        slot = s
        message = "Tìm địa chỉ ${s.label.lowercase()}, hoặc nhấn giữ trên bản đồ"
        searchBox.requestFocus()
        getSystemService(InputMethodManager::class.java).showSoftInput(searchBox, 0)
        refresh()
    }

    private fun store(s: Slot, p: Place) {
        val saved = Roads.places(this)
        if (s == Slot.HOME) saved.home = p else saved.work = p
        saved.recent.filter { it.distanceTo(p.lat, p.lon) < 100 }.forEach(saved::forget)
        Roads.keepPlaces(this)
        Toast.makeText(this, "Đã lưu ${s.label}", Toast.LENGTH_SHORT).show()
    }

    private fun saveDialog() {
        val p = chosen ?: return
        AlertDialog.Builder(this).setTitle("Lưu nơi này")
            .setItems(Slot.entries.map { "Lưu làm ${it.label}" }.toTypedArray()) { _, i -> store(Slot.entries[i], p); refresh() }
            .setNegativeButton("Bỏ qua", null).show()
    }

    private fun editSlot(s: Slot) {
        AlertDialog.Builder(this).setTitle(s.label)
            .setItems(arrayOf("Đổi chỗ khác", "Xoá")) { _, i ->
                if (i == 0) pickFor(s) else {
                    Roads.places(this).let { if (s == Slot.HOME) it.home = null else it.work = null }
                    Roads.keepPlaces(this)
                    refresh()
                }
            }.setNegativeButton("Bỏ qua", null).show()
    }

    // --- nút quay lại: lùi từng bước trong app trước khi thoát ---

    private val backCallback by lazy { OnBackInvokedCallback { goBack() } }
    private var backRegistered = false

    private fun canGoBack() = results.visibility == View.VISIBLE || hud.big || (!Navigator.active && (chosen != null || slot != null))

    private fun goBack() {
        when {
            results.visibility == View.VISIBLE -> { closeSearch(); if (chosen == null) forget() }
            hud.big -> hud.big = false
            else -> forget()
        }
        refresh()
    }

    private fun updateBack() {
        if (Build.VERSION.SDK_INT < 33) return
        val want = canGoBack()
        if (want == backRegistered) return
        backRegistered = want
        if (want) onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback)
        else onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backCallback)
    }

    @Deprecated("Chỉ dùng trên Android 12 trở xuống")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (canGoBack()) goBack() else super.onBackPressed()
    }

    // --- chia sẻ từ app khác ---

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** "Chia sẻ" từ Google Maps, hoặc link geo: từ app khác. */
    private fun handleIntent(i: Intent) {
        val text = when (i.action) {
            Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> i.dataString
            else -> null
        } ?: return
        if (Navigator.active) {
            Toast.makeText(this, "Đang dẫn đường. Bấm Kết thúc rồi chia sẻ lại.", Toast.LENGTH_LONG).show()
            return
        }
        message = "Đang đọc địa điểm được chia sẻ…"
        Navigator.resolveShared(this, text, here?.let { it.lat to it.lon } ?: CENTER) { place, name, _ ->
            if (place != null) choose(place) else {
                message = "Không đọc được vị trí từ link này. Hãy gõ tên vào ô tìm, hoặc nhấn giữ trên bản đồ."
                if (name.isNotEmpty()) searchBox.setText(name)
                refresh()
            }
        }
    }

    // --- vị trí ---

    private fun askLocation() {
        val wanted = arrayListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        requestPermissions(wanted.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        listen()
    }

    fun onFix(fix: Fix) = onFix(fix, ageMs = 0)

    private fun onFix(fix: Fix, ageMs: Long) {
        here = fix
        val nav = Navigator.active
        val line = DriveService.line
        val route = if (nav) Navigator.route else if (chosen == null) line?.route else null
        if (route != null) map.setRoute(route)
        val speed = fix.speedMps ?: 0.0
        val course = headings.course(Flat.x(fix.lon), Flat.y(fix.lat), fix.bearing, if (ageMs > 0) 0.0 else speed, SystemClock.elapsedRealtime())
        faceCompass()
        map.setPosition(fix.lat, fix.lon, course, speed, route, if (nav) Navigator.spot else line?.spot,
            good = fix.accuracyM <= GOOD_M, ageMs = ageMs)
        planIfReady()
    }

    @SuppressLint("MissingPermission") // đã kiểm tra hasLocation
    private fun lastKnown(): Fix? {
        if (!DriveService.hasLocation(this)) return null
        val lm = getSystemService(LocationManager::class.java)
        return lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.elapsedRealtimeNanos }?.toFix()
    }

    private fun listen() {
        if (DriveService.hasLocation(this)) feed.start()
    }

    override fun onResume() {
        super.onResume()
        Updater.screen = this
        DriveService.watcher = ::onFix
        listen()
        DriveService.onScreen(this)
        compass.start()
        handler.post(refresher)
    }

    override fun onPause() {
        if (Updater.screen === this) Updater.screen = null
        DriveService.watcher = null
        feed.stop()
        compass.stop()
        handler.removeCallbacks(refresher)
        super.onPause()
    }

    override fun onDestroy() {
        map.release()
        super.onDestroy()
    }

    private companion object {
        val CENTER = 21.0285 to 105.8522
        /** Tuyến hết trước nơi đến xa hơn chừng này thì nói cho biết. */
        const val GAP_M = 200
        const val REPORT_WAIT_MS = 10_000L
        /** Sai số quá mức này thì coi như chưa có vị trí. */
        const val GOOD_M = 50.0
    }
}
