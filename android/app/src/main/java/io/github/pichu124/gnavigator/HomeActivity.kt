package io.github.pichu124.gnavigator

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import io.github.pichu124.gnavigator.link.WatchLink
import io.github.pichu124.gnavigator.route.Place
import io.github.pichu124.gnavigator.route.Route
import io.github.pichu124.gnavigator.safety.Fix
import io.github.pichu124.gnavigator.safety.Vehicle
import io.github.pichu124.gnavigator.ui.Format
import io.github.pichu124.gnavigator.ui.HudView
import io.github.pichu124.gnavigator.ui.RoadMapView

/**
 * Màn hình chính: bản đồ và chỉ dẫn giống hệt đồng hồ. Chọn nơi đến bằng ô tìm, nhấn giữ trên bản đồ,
 * hoặc "Chia sẻ" từ Google Maps. Không chọn nơi đến thì vẫn hiện chỉ dẫn đọc từ Google Maps.
 */
class HomeActivity : Activity() {
    lateinit var map: RoadMapView; private set
    private lateinit var hud: HudView
    private lateinit var searchBar: LinearLayout
    private lateinit var searchBox: EditText
    private lateinit var results: ListView
    private lateinit var panel: LinearLayout
    private lateinit var panelText: TextView
    private lateinit var buttons: LinearLayout
    private lateinit var recenter: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var here: Fix? = null
    private var chosen: Place? = null
    private var preview: Route? = null
    private var planning = false
    private var message: String? = null
    private var found: List<Place> = emptyList()
    private var shownButtons = ""
    private var insetTop = 0

    private val dp get() = resources.displayMetrics.density
    private fun px(v: Int) = (v * dp).toInt()
    private val night get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private val surface get() = if (night) Color.rgb(0x26, 0x2B, 0x33) else Color.WHITE
    private val ink get() = if (night) Color.WHITE else Color.rgb(0x20, 0x20, 0x20)

    private val refresher = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 500)
        }
    }
    private val listener = LocationListener { if (!DriveService.running) onFix(it.toFix()) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this)
        map = RoadMapView(this)
        hud = HudView(this, WatchLink.hud)
        root.addView(map)
        root.addView(hud)
        buildSearch(root)
        buildPanel(root)
        setContentView(root)
        root.setOnApplyWindowInsetsListener { _, insets -> applyInsets(insets); insets }
        map.onFollowChanged = { refresh() }
        map.onLongPress = { lat, lon -> if (!Navigator.active) choose(Place("Điểm đã chọn", lat, lon, 0.0, false)) }

        WatchLink.start(this)
        Roads.load(this) { map.setData(it) }
        lastKnown()?.let { onFix(it) }
        if (savedInstanceState == null) {
            handleIntent(intent)
            if (!DriveService.hasLocation(this)) askLocation()
        }
    }

    // --- giao diện ---

    private fun card(radius: Int, color: Int = surface) = GradientDrawable().apply { setColor(color); cornerRadius = radius * dp }

    private fun chip(label: String, color: Int, textColor: Int, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 16f
        setTextColor(textColor)
        gravity = Gravity.CENTER
        background = card(22, color)
        setPadding(px(14), px(11), px(14), px(11))
        setOnClickListener { onClick() }
    }

    @SuppressLint("SetTextI18n")
    private fun buildSearch(root: FrameLayout) {
        searchBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        searchBox = EditText(this).apply {
            hint = "Tìm nơi đến"
            textSize = 17f
            setTextColor(ink)
            setHintTextColor(Color.GRAY)
            isSingleLine = true
            background = card(26)
            elevation = 4 * dp
            setPadding(px(20), px(13), px(20), px(13))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable) = search(s.toString())
            })
        }
        searchBar.addView(searchBox, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        searchBar.addView(chip("⚙", surface, ink) { startActivity(Intent(this, MainActivity::class.java)) }.apply {
            contentDescription = "Cài đặt"
            elevation = 4 * dp
        }, LinearLayout.LayoutParams(px(52), LinearLayout.LayoutParams.MATCH_PARENT).apply { leftMargin = px(8) })
        root.addView(searchBar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        results = ListView(this).apply {
            background = card(16)
            elevation = 4 * dp
            visibility = View.GONE
            setOnItemClickListener { _, _, i, _ -> found.getOrNull(i)?.let(::choose) }
        }
        root.addView(results, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        recenter = chip("◎", surface, ink) { map.follow() }.apply {
            contentDescription = "Về vị trí của tôi"
            textSize = 30f
            setPadding(0, 0, 0, 0)
            elevation = 4 * dp
        }
        root.addView(recenter, FrameLayout.LayoutParams(px(54), px(54), Gravity.BOTTOM or Gravity.END))
    }

    private fun buildPanel(root: FrameLayout) {
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = card(20)
            elevation = 6 * dp
            setPadding(px(16), px(12), px(16), px(12))
        }
        panelText = TextView(this).apply { textSize = 17f; setTextColor(ink) }
        buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        panel.addView(panelText)
        panel.addView(buttons, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = px(10) })
        root.addView(panel, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        panel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placeRecenter() }
    }

    private fun placeRecenter() {
        val lp = recenter.layoutParams as FrameLayout.LayoutParams
        val bottom = panel.height + (panel.layoutParams as FrameLayout.LayoutParams).bottomMargin + px(12)
        if (lp.bottomMargin != bottom) {
            lp.bottomMargin = bottom
            lp.rightMargin = px(12)
            recenter.post { recenter.layoutParams = lp }
        }
    }

    @Suppress("DEPRECATION") // máy Android 10 chưa có WindowInsets.Type
    private fun applyInsets(insets: WindowInsets) {
        val top: Int
        val bottom: Int
        if (Build.VERSION.SDK_INT >= 30) {
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            top = bars.top
            bottom = maxOf(bars.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom)
        } else {
            top = insets.systemWindowInsetTop
            bottom = insets.systemWindowInsetBottom
        }
        insetTop = top
        hud.insetTop = top
        hud.insetBottom = bottom
        margins(searchBar, top + px(10), 0)
        margins(results, top + px(72), bottom + px(12))
        margins(panel, 0, bottom + px(12))
        hud.invalidate()
    }

    private fun margins(v: View, top: Int, bottom: Int) {
        v.layoutParams = (v.layoutParams as FrameLayout.LayoutParams).apply { setMargins(px(12), top, px(12), bottom) }
    }

    /** Nội dung bảng dưới cùng và nút, theo việc đang làm. */
    private fun refresh() {
        val nav = Navigator.active
        val h = WatchLink.hud
        val busy = nav || h.guiding || DriveService.running
        if (!nav && hud.big && !busy) hud.big = false
        searchBar.visibility = if (nav || h.guiding || hud.big) View.GONE else View.VISIBLE
        recenter.visibility = if (map.following || hud.big) View.GONE else View.VISIBLE
        map.visibility = if (hud.big) View.INVISIBLE else View.VISIBLE
        if (nav) map.setRoute(Navigator.route)
        val text: String?
        val kind: String
        when {
            nav -> {
                text = when {
                    Navigator.rerouting -> "Đi lệch tuyến, đang tính lại…"
                    DriveService.isDemo -> "Chạy thử tới ${Navigator.destinationName}"
                    else -> null
                }
                kind = "nav"
            }
            chosen != null -> {
                val r = preview
                text = when {
                    message != null -> message
                    r != null -> "${chosen!!.name}\n${Format.distanceText(r.lengthM.toInt())} · khoảng ${Format.duration(r.seconds)} (${Roads.vehicle(this).label.lowercase()}, chưa tính kẹt xe)"
                    here == null -> "${chosen!!.name}\nĐang chờ vị trí…"
                    else -> "${chosen!!.name}\nĐang tính tuyến…"
                }
                kind = if (r != null) "preview" else "wait"
            }
            else -> {
                text = message ?: if (Roads.data == null) "Dữ liệu đường: ${Roads.state}" else null
                kind = if (DriveService.running) "driving" else "idle"
            }
        }
        panelText.text = text ?: ""
        panelText.visibility = if (text == null) View.GONE else View.VISIBLE
        val key = "$kind|${hud.big}|${Roads.vehicle(this)}"
        if (key != shownButtons) {
            shownButtons = key
            fillButtons(kind)
        }
        hud.invalidate()
        if (busy) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun fillButtons(kind: String) {
        buttons.removeAllViews()
        val soft = if (night) Color.rgb(0x3A, 0x41, 0x4C) else Color.rgb(0xE8, 0xEA, 0xED)
        fun add(label: String, primary: Boolean = false, danger: Boolean = false, onClick: () -> Unit) {
            val b = chip(label, if (primary) BLUE else if (danger) RED else soft, if (primary || danger) Color.WHITE else ink, onClick)
            buttons.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (buttons.childCount > 0) leftMargin = px(8)
            })
        }
        val page = if (hud.big) "Bản đồ" else "Mũi tên"
        val flip = { hud.big = !hud.big; refresh() }
        when (kind) {
            "nav" -> {
                add(page, onClick = flip)
                add("Kết thúc", danger = true) { Navigator.stop(this); forget() }
            }
            "preview" -> {
                add("Bắt đầu", primary = true) { begin(demo = false) }
                add("Chạy thử") { begin(demo = true) }
                add("Bỏ") { forget() }
            }
            "wait" -> add("Bỏ") { forget() }
            "driving" -> {
                add(page, onClick = flip)
                add("Dừng cảnh báo", danger = true) { DriveService.stop(this); refresh() }
            }
            else -> {
                add(Roads.vehicle(this).label + " ⇄") { swapVehicle() }
                add("Cảnh báo tốc độ", primary = true) { if (DriveService.hasLocation(this)) DriveService.start(this) else askLocation() }
            }
        }
    }

    private fun swapVehicle() {
        Roads.setVehicle(this, if (Roads.vehicle(this) == Vehicle.CAR) Vehicle.MOTORCYCLE else Vehicle.CAR)
        refresh()
    }

    // --- nơi đến ---

    private fun search(query: String) {
        if (query.trim().length < 2) {
            results.visibility = View.GONE
            return
        }
        val at = here?.let { it.lat to it.lon } ?: CENTER
        Navigator.find(this, query, at.first, at.second) { list ->
            if (searchBox.text.toString() != query) return@find
            found = list
            val rows = list.map { "${it.name}\n${if (it.isRoad) "đường · " else ""}cách ${Format.distanceText(it.distM.toInt())}" }
            results.adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, rows.ifEmpty { listOf("Không thấy. Thử chia sẻ địa điểm từ Google Maps sang app này.") }) {
                override fun getView(i: Int, v: View?, parent: android.view.ViewGroup) =
                    super.getView(i, v, parent).also { (it as TextView).setTextColor(ink) }
            }
            results.visibility = View.VISIBLE
        }
    }

    private fun choose(p: Place) {
        closeSearch()
        chosen = p
        preview = null
        message = null
        map.setTarget(p.lat, p.lon)
        map.setRoute(null)
        map.showPoint(p.lat, p.lon)
        planIfReady()
        refresh()
    }

    private fun planIfReady() {
        val to = chosen ?: return
        val from = here ?: return
        if (planning || preview != null || message != null) return
        planning = true
        Navigator.plan(this, from, to) { r ->
            planning = false
            if (chosen !== to) return@plan planIfReady()
            preview = r
            if (r == null) message = "${to.name}\nKhông tìm được tuyến. Dữ liệu đường chỉ có quanh Hà Nội."
            map.setRoute(r)
            refresh()
            panel.post { map.showRoute(insetTop + px(80), panel.height + px(24)) }
        }
    }

    private fun begin(demo: Boolean) {
        val r = preview ?: return
        val to = chosen ?: return
        if (!DriveService.hasLocation(this)) return askLocation()
        Navigator.start(this, r, to, demo)
        map.follow()
        refresh()
    }

    private fun forget() {
        chosen = null
        preview = null
        message = null
        map.clearTarget()
        map.setRoute(null)
        map.follow()
        refresh()
    }

    private fun closeSearch() {
        results.visibility = View.GONE
        searchBox.setText("")
        searchBox.clearFocus()
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(searchBox.windowToken, 0)
    }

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
        Navigator.resolveShared(this, text, here?.let { it.lat to it.lon } ?: CENTER) { place, name ->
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

    fun onFix(fix: Fix) {
        here = fix
        map.setPosition(fix.lat, fix.lon, fix.bearing.takeIf { (fix.speedMps ?: 0.0) >= 1.5 })
        planIfReady()
    }

    private fun Location.toFix() = Fix(latitude, longitude, elapsedRealtimeNanos / 1_000_000,
        if (hasSpeed()) speed.toDouble() else null, if (hasBearing()) bearing.toDouble() else null,
        if (hasAccuracy()) accuracy.toDouble() else 100.0)

    @SuppressLint("MissingPermission") // đã kiểm tra hasLocation
    private fun lastKnown(): Fix? {
        if (!DriveService.hasLocation(this)) return null
        val lm = getSystemService(LocationManager::class.java)
        return lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.elapsedRealtimeNanos }?.toFix()
    }

    @SuppressLint("MissingPermission")
    private fun listen() {
        if (!DriveService.hasLocation(this)) return
        val lm = getSystemService(LocationManager::class.java)
        val provider = if (Build.VERSION.SDK_INT >= 31 && LocationManager.FUSED_PROVIDER in lm.allProviders) LocationManager.FUSED_PROVIDER
        else LocationManager.GPS_PROVIDER
        runCatching { lm.requestLocationUpdates(provider, 1_000L, 0f, listener, mainLooper) }
    }

    override fun onResume() {
        super.onResume()
        DriveService.watcher = ::onFix
        listen()
        handler.post(refresher)
    }

    override fun onPause() {
        DriveService.watcher = null
        getSystemService(LocationManager::class.java).removeUpdates(listener)
        handler.removeCallbacks(refresher)
        super.onPause()
    }

    override fun onDestroy() {
        map.release()
        super.onDestroy()
    }

    private companion object {
        val CENTER = 21.0285 to 105.8522
        val BLUE = Color.rgb(0x1A, 0x73, 0xE8)
        val RED = Color.rgb(0xD9, 0x30, 0x25)
    }
}
