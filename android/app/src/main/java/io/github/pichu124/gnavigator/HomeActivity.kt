package io.github.pichu124.gnavigator

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import io.github.pichu124.gnavigator.gmaps.TurnAlerts
import io.github.pichu124.gnavigator.link.WatchLink
import io.github.pichu124.gnavigator.route.Place
import io.github.pichu124.gnavigator.route.Route
import io.github.pichu124.gnavigator.route.Wish
import io.github.pichu124.gnavigator.safety.Fix
import io.github.pichu124.gnavigator.safety.Vehicle
import io.github.pichu124.gnavigator.ui.Flat
import io.github.pichu124.gnavigator.ui.Format
import io.github.pichu124.gnavigator.ui.HeadingRule
import io.github.pichu124.gnavigator.ui.HomeRules
import io.github.pichu124.gnavigator.ui.HudSpeech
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

    /** Thiếu gì để có vị trí: chưa cho quyền, chỉ cho vị trí gần đúng, hoặc Vị trí của cả máy đang tắt. */
    private enum class Need { NONE, DENIED, APPROX, OFF }

    /** Những gì phải còn khi Android dựng lại màn hình (như lúc máy đổi sang nền tối). */
    private class Kept(val chosen: Place?, val guessed: Boolean, val preview: Route?, val choices: List<Navigator.Choice>, val plannedFrom: Fix?,
                       val slot: Slot?, val message: String?, val started: Place?, val sharing: String?, val big: Boolean)

    private class Row(val icon: Int, val title: String, val sub: String, val place: Place?, val removable: Boolean = false)

    lateinit var map: RoadMapView; private set
    private lateinit var kit: Kit
    private lateinit var hud: HudView
    private lateinit var searchBar: LinearLayout
    private lateinit var searchBox: EditText
    private lateinit var results: ListView
    private lateinit var sheet: LinearLayout
    /** Khung ngoài của [sheet]: bảng cao quá màn hình (xoay ngang, chữ lớn, bàn phím mở) thì cuộn được. */
    private lateinit var sheetBox: ScrollView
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
    /** [chosen] chỉ đoán theo tên, có thể là chỗ khác trùng tên. */
    private var guessed = false
    private var planning = false
    /** Xe ở đâu lúc tính tuyến gần nhất, đó có phải vị trí cũ không, và tính lúc nào. */
    private var plannedFrom: Fix? = null
    private var plannedOld = false
    private var plannedAt = 0L
    /** Lần tính gần nhất không ra tuyến; [message] nói vì sao. */
    private var failed = false
    /** Đã bấm Bắt đầu nhưng tuyến đã lệch: tính lại xong thì đi luôn. */
    private var startWhenReady = false
    /** Nơi đang được dẫn tới, từ lúc bấm Bắt đầu; để biết khi chuyến tự hết. */
    private var started: Place? = null
    private var arrivedAt = -NOTICE_MS
    /** Nội dung chia sẻ đang đọc dở. */
    private var sharing: String? = null
    private var hereOld = false
    private var loadFailed = false
    private var askedAt = 0L
    private var askedByHand = false
    private var message: String? = null
    private var rows: List<Row> = emptyList()
    private var shownSheet = ""
    private var insetTop = 0
    private var insetBottom = 0
    private var insetLeft = 0
    private var insetRight = 0
    /** Như [insetBottom] nhưng không tính bàn phím. */
    private var barBottom = 0
    /** Màn nằm ngang mà bảng cao: bảng thành cột bên trái, để còn thấy bản đồ. */
    private var side = false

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
        root.isFocusableInTouchMode = true // để ô tìm không tự nhận con trỏ rồi mở danh sách
        map = RoadMapView(this)
        hud = HudView(this, WatchLink.hud)
        root.addView(map)
        root.addView(hud)
        buildSheet(root)
        buildSearch(root)
        setContentView(root)
        root.setOnApplyWindowInsetsListener { _, insets -> applyInsets(insets); insets }
        map.onFollowChanged = { refresh() }
        map.contentDescription = "Bản đồ"
        map.onLongPress = ::pickOnMap

        WatchLink.start(this)
        loadRoads()
        Updater.onAppOpened(this)
        PackSync.onAppOpened(this)
        (lastNonConfigurationInstance as? Kept)?.let(::restore)
        lastKnown()?.let { onFix(it, ageMs = SystemClock.elapsedRealtime() - it.timeMs) }
        if (savedInstanceState == null) {
            handleIntent(intent)
            if (!DriveService.hasLocation(this)) askLocation()
        }
    }

    private fun loadRoads() {
        loadFailed = false
        Roads.load(this, onFail = { loadFailed = true; refresh() }) { if (!isDestroyed) map.setData(it) }
    }

    override fun onRetainNonConfigurationInstance(): Any =
        Kept(chosen, guessed, preview, choices, plannedFrom, slot, message, started, sharing, hud.big)

    private fun restore(k: Kept) {
        started = k.started
        slot = k.slot
        message = k.message
        hud.big = k.big
        k.sharing?.let { return readShared(it) }
        val p = k.chosen ?: return
        chosen = p
        guessed = k.guessed
        preview = k.preview
        choices = k.choices
        plannedFrom = k.plannedFrom
        plannedAt = SystemClock.elapsedRealtime()
        if (preview == null && slot == null) message = null // tính lại
        if (Navigator.active) return
        map.setTarget(p.lat, p.lon)
        map.setRoute(preview)
        map.showPoint(p.lat, p.lon)
        if (preview != null) showWholeRoute()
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
            // Xoay ngang thì bàn phím không được chiếm cả màn hình, kẻo mất danh sách.
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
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
        if (Roads.data == null) showRows(listOf(if (loadFailed) Row(R.drawable.ic_error, "Không mở được bản đồ", "Đóng danh sách này rồi bấm Thử lại.", null)
            else Row(R.drawable.ic_search, "Đang mở bản đồ…", "", null)))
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
        showResults(list.isNotEmpty())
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

    /** Danh sách mở thì cất bảng dưới đi, vì bảng đè lên các dòng cuối. */
    private fun showResults(on: Boolean) {
        results.visibility = if (on) View.VISIBLE else View.GONE
        sheetBox.visibility = if (on) View.INVISIBLE else View.VISIBLE
        updateBack()
    }

    private fun closeSearch() {
        searchBox.setText("")
        searchBox.clearFocus()
        showResults(false)
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(searchBox.windowToken, 0)
    }

    // --- bảng dưới cùng ---

    private fun buildSheet(root: FrameLayout) {
        recenter = kit.iconButton(R.drawable.ic_my_location, "Về vị trí của tôi", kit.surface, kit.link, 56) { map.follow() }.apply {
            elevation = px(4).toFloat()
        }
        root.addView(recenter, FrameLayout.LayoutParams(px(56), px(56)))
        report = kit.iconButton(R.drawable.ic_flag, "Báo camera hoặc biển sai", kit.surface, kit.link, 56) { reportHere() }.apply {
            elevation = px(4).toFloat()
            visibility = View.GONE
        }
        root.addView(report, FrameLayout.LayoutParams(px(56), px(56)))
        sound = kit.iconButton(R.drawable.ic_volume_up, "Tắt giọng đọc", kit.surface, kit.link, 56) {
            Voice.setOn(this, !Voice.isOn(this))
            Toast.makeText(this, if (Voice.isOn(this)) "Đã bật giọng đọc camera" else "Đã tắt giọng đọc camera", Toast.LENGTH_SHORT).show()
            refresh()
        }.apply {
            elevation = px(4).toFloat()
            visibility = View.GONE
        }
        root.addView(sound, FrameLayout.LayoutParams(px(56), px(56)))
        sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipToPadding = false
            isClickable = true // chạm vào bảng không kéo bản đồ
        }
        sheetBox = ScrollView(this).apply {
            elevation = px(8).toFloat()
            addView(sheet)
        }
        root.addView(sheetBox, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.LEFT))
        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob -> if (r - l != or - ol || b - t != ob - ot) root.post { refresh(); showWholeRoute() } } // xoay máy, hoặc lần đầu có cỡ màn hình
        sheetBox.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placeButtons() }
    }

    /** Bảng rộng hết màn, hoặc thành cột bên trái khi xoay ngang; không bao giờ cao tới ô tìm. */
    private fun placeSheet(kind: Sheet) {
        val w = map.width
        side = w > map.height && kind != Sheet.NAV && kind != Sheet.DRIVING
        val lp = sheetBox.layoutParams as FrameLayout.LayoutParams
        val wide = if (side) insetLeft + minOf(px(400), (w - insetLeft - insetRight) * 46 / 100) else FrameLayout.LayoutParams.MATCH_PARENT
        val top = map.coveredTop + px(4)
        if (lp.width != wide || lp.topMargin != top) {
            lp.width = wide
            lp.topMargin = top
            sheetBox.layoutParams = lp
        }
        padSheet()
        map.coveredLeft = if (side) wide else 0
        map.coveredBottom = if (side) barBottom else sheetBox.height
    }

    private fun placeButtons() {
        if (map.width == 0) return
        hud.insetLeft = if (side) sheetBox.width else insetLeft
        hud.insetRight = insetRight
        hud.insetBottom = if (side) barBottom else sheetBox.height
        val left = listOf(report, sound).filter { it.visibility == View.VISIBLE }
        hud.leftButtons = left.size
        hud.recenter = recenter.visibility == View.VISIBLE
        val places = hud.places()
        for ((v, box) in left.zip(places.buttons) + listOfNotNull(places.recenterBox?.let { recenter to it })) {
            val lp = v.layoutParams as FrameLayout.LayoutParams
            val x = box.left.toInt()
            val y = box.top.toInt()
            if (lp.leftMargin == x && lp.topMargin == y) continue
            lp.gravity = Gravity.TOP or Gravity.LEFT
            lp.setMargins(x, y, 0, 0)
            v.post { v.layoutParams = lp }
        }
    }

    @Suppress("DEPRECATION") // máy Android 10 chưa có WindowInsets.Type
    private fun applyInsets(insets: WindowInsets) {
        if (Build.VERSION.SDK_INT >= 30) {
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            insetTop = b.top
            barBottom = b.bottom
            insetLeft = b.left
            insetRight = b.right
            insetBottom = maxOf(b.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom)
        } else {
            insetTop = insets.systemWindowInsetTop
            insetBottom = insets.systemWindowInsetBottom
            barBottom = insetBottom
            insetLeft = insets.systemWindowInsetLeft
            insetRight = insets.systemWindowInsetRight
        }
        hud.insetTop = insetTop
        margins(searchBar, insetTop + px(10), 0)
        margins(results, insetTop + px(74), insetBottom + px(12))
        refresh()
    }

    private fun padSheet() {
        sheetBox.setPadding(0, px(14), 0, insetBottom + px(14))
        sheet.setPadding(px(16) + insetLeft, 0, px(16) + if (side) 0 else insetRight, 0)
    }

    private fun margins(v: View, top: Int, bottom: Int) {
        v.layoutParams = (v.layoutParams as FrameLayout.LayoutParams).apply { setMargins(insetLeft + px(12), top, insetRight + px(12), bottom) }
    }

    /** Chọn trạng thái của bảng; chỉ dựng lại khi trạng thái đổi, còn lại chỉ thay chữ. */
    private fun refresh() {
        val nav = Navigator.active
        val h = WatchLink.hud
        if (started != null && !nav) tripEnded() // hết chuyến mà không bấm Kết thúc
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
        if (kind != Sheet.IDLE && message != null && arrivedAt >= 0 && SystemClock.elapsedRealtime() - arrivedAt >= NOTICE_MS) {
            message = null
            arrivedAt = -NOTICE_MS
        }
        hud.offRoute = nav && (Navigator.offRoute || Navigator.rerouting)
        hud.gpsLost = noGps()
        map.coveredTop = insetTop + if (h.guiding) hud.stripHeight().toInt() else px(76)
        placeSheet(kind)
        val ahead = DriveService.engine
        hud.signs = ahead?.signs.orEmpty()
        placeButtons()
        map.panels = hud.panels()
        map.turnM = h.stepM.coerceAtLeast(0).takeIf { h.guiding && !hud.offRoute && h.maneuver in TurnAlerts.ALERTED }
        map.nextRoad = if (h.guiding) h.road else ""
        map.tick(driving = kind == Sheet.NAV || kind == Sheet.DRIVING)
        map.setOthers(if (kind == Sheet.PREVIEW) choices.map { it.route }.filter { it !== preview } else emptyList())
        val update = if (kind == Sheet.IDLE) updateLine() else null
        val hint = slot?.let { "Tìm địa chỉ ${it.label.lowercase()}" } ?: "Tìm nơi đến"
        if (searchBox.hint?.toString() != hint) searchBox.hint = hint
        val need = need()
        val key = "$kind|$side|${map.width}|$need|$loadFailed|$guessed|${System.identityHashCode(choices)}|${choices.indexOfFirst { it.route === preview }}|${hud.big}|${Roads.vehicle(this)}|${chosen?.name}|$slot|$update|${DriveService.running}|${if (kind == Sheet.IDLE) message else null}|${Roads.places(this).write().hashCode()}"
        if (key != shownSheet) {
            shownSheet = key
            fillSheet(kind, update)
        }
        fillTexts(kind)
        updateBack()
        val said = HudSpeech.of(h, hud.offRoute, hud.gpsLost)
        if (hud.contentDescription?.toString() != said) hud.contentDescription = said
        hud.invalidate()
        if (busy) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun fillSheet(kind: Sheet, update: String?) {
        // Màn mũi tên nền đen nên bảng cũng tối, kể cả ban ngày.
        val k = if (hud.big) Kit(this, night = true) else kit
        sheet.removeAllViews()
        sheetBox.background = k.plate(if (hud.big) Color.BLACK else k.surface, 18).apply {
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

    /** Lời báo và nút khi thiếu quyền vị trí hoặc Vị trí của máy đang tắt. */
    private fun needButton(k: Kit) {
        if (need() == Need.APPROX) gap(k.text("Đang chỉ có vị trí gần đúng, chưa đủ để dẫn đường và cảnh báo.", 16f, k.muted))
        when (need()) {
            Need.NONE -> return
            Need.OFF -> k.button("Bật Vị trí của máy", R.drawable.ic_location_on, Kit.SIGN, Color.WHITE, ::openLocationSettings)
            Need.APPROX -> k.button("Cho phép vị trí chính xác", R.drawable.ic_location_on, Kit.SIGN, Color.WHITE) { askLocation(byHand = true) }
            Need.DENIED -> k.button("Cho phép vị trí để bắt đầu", R.drawable.ic_location_on, Kit.SIGN, Color.WHITE) { askLocation(byHand = true) }
        }.let { gap(it) }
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
        if (loadFailed) {
            gap(k.text(HomeRules.NO_MAP, 17f))
            gap(k.button("Thử lại", R.drawable.ic_map) { loadRoads(); refresh() })
        }
        if (slot != null) return // đang chọn chỗ cho Nhà hoặc Cơ quan: chỉ để lời nhắc
        if (update != null) gap(kit.button(update, R.drawable.ic_system_update, onClick = ::installUpdate))
        needButton(k)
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
        gap(k.row(k.button("Chỉ cảnh báo, không dẫn đường", R.drawable.ic_speed, onClick = ::startAlerts).apply {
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
            dropPlan()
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
        if (guessed) gap(k.text(GUESSED, 17f, if (k.night) Kit.AMBER else Kit.RED, strong = true), 8)
        if (kind != Sheet.SAVE) needButton(k)
        when (kind) {
            Sheet.SAVE -> gap(k.button("Lưu làm ${slot!!.label}", slot!!.icon, Kit.SIGN, Color.WHITE) { store(slot!!, chosen!!); forget() })
            else -> {
                if (side && kind == Sheet.PREVIEW) gap(goRow(k)) // xoay ngang thì bảng phải cuộn: nút chính lên trước
                gap(vehicleChoice(k))
                if (kind == Sheet.PREVIEW) {
                    if (choices.size > 1) gap(k.cards(choices.mapIndexed { i, c -> Format.shortDuration(c.route.seconds) to choiceLabel(i, c) },
                        choices.indexOfFirst { it.route === preview }) { pickRoute(choices[it].route) })
                    if (!side) gap(goRow(k))
                }
            }
        }
    }

    private fun goRow(k: Kit) = k.row().apply {
        addView(k.button("Bắt đầu", R.drawable.ic_navigation, Kit.SIGN, Color.WHITE) { begin(demo = false) },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.6f))
        stretch(this, k.button("Chạy thử", onClick = { begin(demo = true) }), 8)
    }

    private fun goingSheet(k: Kit, kind: Sheet) {
        // Chữ hệ thống lớn thì giờ đến tự nhỏ lại cho vừa, không được mất.
        val big = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 28f, resources.displayMetrics).toInt()
        sheetTitle = k.text("", 28f, k.ink, strong = true).apply {
            maxLines = 1
            setAutoSizeTextTypeUniformWithConfiguration(px(14), maxOf(big, px(15)), 1, TypedValue.COMPLEX_UNIT_PX)
        }
        sheetSub = k.text("", 16f, k.muted).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        val row = k.row()
        val texts = k.column(sheetSub!!)
        texts.addView(sheetTitle, 0, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, big * 14 / 10)) // tự co chữ thì chiều cao phải cố định
        stretch(row, texts)
        row.addView(k.iconButton(if (hud.big) R.drawable.ic_map else R.drawable.ic_watch, if (hud.big) "Xem bản đồ" else "Xem mũi tên lớn như đồng hồ", k.soft) {
            hud.big = !hud.big
            refresh()
        })
        val stop: (() -> Unit)? = when {
            kind == Sheet.NAV -> { -> Navigator.stop(this); forget() }
            DriveService.running -> { -> DriveService.stopByHand(this); refresh() }
            else -> null // chỉ dẫn của Google Maps: kết thúc ở Google Maps
        }
        val act = if (stop == null) k.button("Bật cảnh báo", null, Kit.SIGN, Color.WHITE, ::startAlerts)
        else k.button(if (kind == Sheet.NAV) "Kết thúc" else "Dừng", null, Kit.RED, Color.WHITE, stop)
        // Máy hẹp, chữ lớn: nút xuống dòng riêng, để chữ không bị ép còn vài chữ cái.
        act.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val left = map.width - insetLeft - insetRight - px(32 + 52 + 8) - act.measuredWidth
        val narrow = map.width > 0 && left < sheetTitle!!.paint.apply { textSize = big.toFloat() }.measureText("Đến 00:00") * 0.8f
        if (!narrow) row.addView(act, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = px(8) })
        gap(row)
        if (narrow) gap(act, 8)
        if (DriveService.running && !DriveService.isDemo) needButton(k)
    }

    private fun fillTexts(kind: Sheet) {
        val h = WatchLink.hud
        val p = chosen
        val r = preview
        val title: String
        val sub: String
        when (kind) {
            Sheet.NAV -> {
                title = if (hud.gpsLost) NO_GPS else if (hud.offRoute) "Đang đi" else if (h.etaMin >= 0) "Đến ${Format.clock(h.etaMin)}" else "Đang đi"
                sub = when {
                    hud.gpsLost -> lostText()
                    hud.offRoute -> "Đi lệch tuyến, đang tìm lại đường…"
                    DriveService.isDemo -> "Chạy thử, còn ${Format.distanceText(h.remainM.coerceAtLeast(0))}"
                    h.remainM >= 0 -> remainText(h.etaMin, h.remainM)
                    else -> Navigator.destinationName
                }
            }
            Sheet.DRIVING -> {
                title = if (hud.gpsLost) NO_GPS else if (h.guiding) (if (h.etaMin >= 0) "Đến ${Format.clock(h.etaMin)}" else "Đang đi") else "Đang cảnh báo"
                sub = when {
                    message != null && arrivedAt >= 0 -> message!!
                    hud.gpsLost -> lostText()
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
                sub = if (startWhenReady) "Đang tính lại tuyến từ chỗ bạn đang đứng…" else "${Format.distanceText(r.lengthM.toInt())}, khoảng ${Format.duration(r.seconds)} nếu không kẹt xe" +
                    (if (c == null) "" else listOfNotNull(c.road.ifEmpty { null }?.let { "qua $it" }, if (c.cameras > 0) "${c.cameras} camera" else "không có camera",
                        if (c.lights > 0) "${c.lights} đèn đỏ" else null)
                        .joinToString(", ").replaceFirstChar(Char::uppercase).let { "\n$it" }) +
                    if (short > GAP_M) "\nTuyến dừng cách nơi đến ${Format.distanceText(short)}, app không có đường nhỏ ở đó" else ""
            }
            Sheet.SAVE -> { title = p!!.name; sub = "Xem ghim đỏ đã đúng chỗ chưa" }
            Sheet.WAIT -> { title = p!!.name; sub = message ?: when {
                here != null -> "Đang tính tuyến…"
                need() == Need.OFF -> "Vị trí của máy đang tắt"
                need() == Need.NONE -> "Đang chờ vị trí của bạn…"
                else -> "Cần vị trí của bạn để tính tuyến"
            } }
            Sheet.IDLE -> { title = ""; sub = "" }
        }
        put(sheetTitle, title)
        put(sheetSub, sub)
        put(watchText, when {
            loadFailed -> "Không mở được bản đồ"
            Roads.data == null -> "Đang mở bản đồ…"
            WatchLink.appOpen -> "Đồng hồ đã nối"
            WatchLink.connected -> "Đồng hồ đã nối, chưa mở app trên đồng hồ"
            else -> "Chưa nối đồng hồ, xem trong Cài đặt"
        })
    }

    private fun lostText() = if (need() == Need.OFF) "Vị trí của máy đang tắt" else "Tốc độ và camera tạm ngừng tới khi có lại vị trí"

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
            ReportLog.add(this, ReportLog.line(now, kind, at.lat, at.lon, e?.heading ?: at.bearing, e?.speedKmh ?: 0, e?.limit?.kmh ?: 0, e?.road.orEmpty())) { error ->
                Toast.makeText(applicationContext, error ?: "Đã ghi. Xem và gửi trong Cài đặt.", Toast.LENGTH_SHORT).show()
            }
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

    /** Đang lái mà chạm giữ thì thường là lỡ tay: không để mất màn đang lái. Dừng xe thì chọn được như thường. */
    private fun pickOnMap(lat: Double, lon: Double) {
        if (Navigator.active) return
        if (HomeRules.mayPick(DriveService.running || WatchLink.hud.guiding, here?.speedMps ?: 0.0)) choose(Place("Điểm đã chọn", lat, lon, 0.0, false))
        else Toast.makeText(this, "Dừng xe rồi nhấn giữ để chọn nơi đến", Toast.LENGTH_SHORT).show()
    }

    private fun choose(p: Place, guessed: Boolean = false) {
        closeSearch()
        sharing = null
        chosen = p
        this.guessed = guessed
        dropPlan()
        map.setTarget(p.lat, p.lon)
        map.setRoute(null)
        map.showPoint(p.lat, p.lon)
        if (slot == null) planIfReady()
        refresh()
    }

    private fun dropPlan() {
        preview = null
        choices = emptyList()
        message = null
        failed = false
        startWhenReady = false
        plannedFrom = null
        arrivedAt = -NOTICE_MS
    }

    /** Xe đã rời chỗ tính tuyến bao xa. */
    private fun movedM(at: Fix) = plannedFrom?.let { Place("", it.lat, it.lon, 0.0, false).distanceTo(at.lat, at.lon) } ?: 0.0

    /** Tính tuyến tới [chosen] nếu chưa có, hoặc tính lại khi xe đã đi khỏi chỗ tính lần trước. */
    private fun planIfReady() {
        val to = chosen ?: return
        val from = here ?: return
        if (planning || slot != null || Navigator.active) return
        val old = preview
        val again = old != null || failed
        if (again) {
            if (hereOld || !startWhenReady && !HomeRules.planAgain(movedM(from), plannedOld, SystemClock.elapsedRealtime() - plannedAt, from.accuracyM)) return
        } else if (message != null) return
        planning = true
        val far = movedM(from) > FAR_M
        val fromOld = hereOld
        val vehicle = Roads.vehicle(this)
        fun changed() = isDestroyed || Navigator.active || chosen !== to || preview !== old || Roads.vehicle(this) != vehicle
        fun use(r: Route?, list: List<Navigator.Choice>) {
            planning = false
            plannedFrom = from
            plannedOld = fromOld
            plannedAt = SystemClock.elapsedRealtime()
            preview = r
            choices = list
            failed = r == null
            message = if (r == null) HomeRules.noRoute(planFailure()) else null
            map.setRoute(r)
            val go = startWhenReady && r != null
            startWhenReady = false
            if (go) return go(r!!, to, demo = false)
            refresh()
            if (old == null || far) showWholeRoute()
        }
        // Tính lại thì giữ đúng kiểu tuyến đã chọn.
        Navigator.plan(this, from, to, old?.sameAgain() ?: Wish()) { r ->
            if (changed()) {
                planning = false
                if (!isDestroyed) planIfReady()
                return@plan
            }
            // Lần đầu thì hiện ngay; tính lại thì đợi có đủ các tuyến rồi thay một lần, cho bảng khỏi nháy.
            if (old == null || r == null || startWhenReady) use(r, emptyList())
            if (r == null || Navigator.active) return@plan
            Navigator.choices(this, from, to, r) { list ->
                if (old == null || preview === r) {
                    if (preview !== r || Navigator.active || isDestroyed) return@choices // đã đổi nơi đến, đổi loại xe hoặc đã đi
                    choices = list
                    refresh()
                    if (list.size > 1) showWholeRoute()
                } else if (changed()) {
                    planning = false
                    if (!isDestroyed) planIfReady()
                } else use(r, list)
            }
        }
    }

    /** Vì sao lần tính vừa rồi không ra tuyến: tên trong Navigator.PlanFailure. */
    private fun planFailure(): String? = Navigator.lastPlanFailure?.name

    private fun showWholeRoute() = sheet.post { if (preview != null && !Navigator.active) map.showRoute(insetTop + px(86), (if (side) barBottom else sheetBox.height) + px(24)) }

    private fun pickRoute(r: Route) {
        preview = r
        map.setRoute(r)
        refresh()
    }

    private fun choiceLabel(i: Int, c: Navigator.Choice) = when {
        i == 0 && !c.route.wish.isOther && !c.route.wish.noMotorway -> "Nên đi"
        c.route.wish.noMotorway -> "Không đi cao tốc"
        c.road.isEmpty() -> "Đường khác"
        else -> "Qua ${c.road}"
    }

    private fun begin(demo: Boolean) {
        val r = preview ?: return
        val to = chosen ?: return
        if (!DriveService.hasLocation(this)) return askLocation(byHand = true)
        if (!demo && need() == Need.OFF) return openLocationSettings()
        val at = here
        if (!demo && at != null && !hereOld && HomeRules.strayed(movedM(at))) {
            startWhenReady = true
            planIfReady()
            return refresh()
        }
        go(r, to, demo)
    }

    private fun go(r: Route, to: Place, demo: Boolean) {
        startWhenReady = false
        Roads.places(this).visited(to)
        Roads.keepPlaces(this)
        Navigator.start(this, r, to, demo)
        started = to
        map.follow()
        refresh()
    }

    private fun startAlerts() {
        when (need()) {
            Need.NONE -> DriveService.startByHand(this)
            Need.OFF -> openLocationSettings()
            else -> askLocation(byHand = true)
        }
        refresh()
    }

    private fun forget() {
        started = null
        chosen = null
        guessed = false
        sharing = null
        dropPlan()
        slot = null
        map.clearTarget()
        map.setRoute(null)
        map.follow()
        refresh()
    }

    /** Chuyến đã hết mà không phải do bấm Kết thúc ở đây: bỏ nơi đến, đừng mời đi lại tuyến cũ. */
    private fun tripEnded() {
        val at = started ?: return
        started = null
        if (chosen == null || chosen === at) forget()
    }

    private fun arrived() {
        val name = started?.name ?: Navigator.destinationName
        forget()
        message = "Đã tới $name"
        arrivedAt = SystemClock.elapsedRealtime()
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

    @SuppressLint("GestureBackNavigation") // từ Android 13 đã có backCallback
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
        if (slot == null) forget() // đang chọn chỗ cho Nhà, Cơ quan thì vẫn chọn tiếp
        readShared(text)
    }

    private fun readShared(text: String) {
        sharing = text
        message = "Đang đọc địa điểm được chia sẻ…"
        Navigator.resolveShared(this, text, here?.let { it.lat to it.lon } ?: CENTER) { place, name, guessed ->
            if (isDestroyed || sharing !== text) return@resolveShared // đã chọn nơi khác, hoặc màn hình mới đang đọc lại
            sharing = null
            if (place != null) choose(place, guessed) else {
                message = "Không đọc được vị trí từ link này. Hãy gõ tên vào ô tìm, hoặc nhấn giữ trên bản đồ."
                if (name.isNotEmpty()) searchBox.setText(name)
                refresh()
            }
        }
    }

    // --- vị trí ---

    private fun granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun need() = when {
        !DriveService.hasLocation(this) -> if (granted(Manifest.permission.ACCESS_COARSE_LOCATION)) Need.APPROX else Need.DENIED
        !getSystemService(LocationManager::class.java).isLocationEnabled -> Need.OFF
        else -> Need.NONE
    }

    /** Đang chạy thật mà không có vị trí; tắt Vị trí của máy thì biết ngay, khỏi đợi. */
    private fun noGps() = DriveService.running && !DriveService.isDemo && (DriveService.gpsLost || need() == Need.OFF)

    private fun openLocationSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
    }

    /** [byHand]: bấm nút. Lúc đó chỉ hỏi vị trí, để biết chắc Android có hiện hộp hỏi không. */
    private fun askLocation(byHand: Boolean = false) {
        val wanted = arrayListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (!byHand && Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        askedByHand = byHand
        askedAt = SystemClock.elapsedRealtime()
        requestPermissions(wanted.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        val fine = Manifest.permission.ACCESS_FINE_LOCATION
        // Không hỏi nữa thì bấm nút phải mở trang quyền của app, thay vì không có gì xảy ra.
        if (askedByHand && permissions.isNotEmpty() &&
            HomeRules.notAsked(granted(fine), shouldShowRequestPermissionRationale(fine), SystemClock.elapsedRealtime() - askedAt)) {
            Toast.makeText(this, "Chọn Quyền, Vị trí, rồi bật vị trí chính xác", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
        askedByHand = false
        listen()
    }

    fun onFix(fix: Fix) = onFix(fix, ageMs = 0)

    private fun onFix(fix: Fix, ageMs: Long) {
        here = fix
        hereOld = ageMs > OLD_MS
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
        Navigator.onArrived = ::arrived
        // Chuyến hết lúc app ở phía sau: xe đang ở nơi đến thì là đã tới, không thì bị dừng từ thông báo.
        started?.takeIf { !Navigator.active }?.let { to ->
            if (lastKnown()?.let { to.distanceTo(it.lat, it.lon) <= HomeRules.ARRIVED_M } == true) arrived() else tripEnded()
        }
        listen()
        DriveService.onScreen(this)
        compass.start()
        handler.post(refresher)
    }

    override fun onPause() {
        if (Updater.screen === this) Updater.screen = null
        DriveService.watcher = null
        Navigator.onArrived = null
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
        /** Vị trí cũ hơn chừng này thì tuyến tính từ đó chỉ là tạm. */
        const val OLD_MS = 10_000L
        /** Tính lại từ chỗ khác xa hơn chừng này thì phải nhìn lại cả tuyến. */
        const val FAR_M = 1_000.0
        const val NOTICE_MS = 60_000L
        const val NO_GPS = "Mất GPS"
        const val GUESSED = "Vị trí đoán theo tên, xem ghim đỏ đã đúng chưa"
    }
}
