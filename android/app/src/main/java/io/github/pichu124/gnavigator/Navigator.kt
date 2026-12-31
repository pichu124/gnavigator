package io.github.pichu124.gnavigator

import android.content.Context
import android.location.Geocoder
import android.os.Handler
import android.os.Looper
import io.github.pichu124.gnavigator.link.WatchLink
import io.github.pichu124.gnavigator.route.NavSession
import io.github.pichu124.gnavigator.route.Place
import io.github.pichu124.gnavigator.route.PlaceSearch
import io.github.pichu124.gnavigator.route.RoadGraph
import io.github.pichu124.gnavigator.route.Route
import io.github.pichu124.gnavigator.route.RouteChoices
import io.github.pichu124.gnavigator.route.RouteGuide
import io.github.pichu124.gnavigator.route.Router
import io.github.pichu124.gnavigator.route.SharedPlace
import io.github.pichu124.gnavigator.route.Wish
import io.github.pichu124.gnavigator.safety.Fix
import io.github.pichu124.gnavigator.safety.Geo
import io.github.pichu124.gnavigator.safety.Planned
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.concurrent.Executors

/**
 * Dẫn đường bằng tuyến tự tính trên điện thoại. Việc nặng chạy ở một luồng nền; mọi hàm và mọi
 * lời gọi lại đều ở luồng chính. Khi đang chạy thì chỉ dẫn từ Google Maps bị bỏ qua (NavListener).
 */
object Navigator {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var graph: RoadGraph? = null      // chỉ dùng ở luồng nền
    private var search: PlaceSearch? = null   // chỉ dùng ở luồng nền
    private var session: NavSession? = null
    private var destination: Place? = null
    private var ownsService = false

    val active get() = session?.finished == false
    val rerouting get() = session?.rerouting == true
    /** Đang đi lệch tuyến và chưa có tuyến mới. */
    val offRoute get() = active && session?.guide?.offRoute == true
    /** Tới nơi, phiên tự kết thúc (không phải do bấm Kết thúc). Màn hình đang mở đặt, gọi ở luồng chính. */
    var onArrived: (() -> Unit)? = null
    val route: Route? get() = if (active) session?.guide?.route else null
    /** Xe đang ở đâu trên [route]; null khi đang đi lệch. */
    val spot: RouteGuide.Spot? get() = if (active) session?.guide?.spot else null
    /** Tuyến phía trước xe, cho phần cảnh báo; null khi đang đi lệch. */
    val planned: Planned? get() = if (active) session?.guide?.planned() else null
    val destinationName get() = destination?.name ?: ""

    private fun graphInBackground(context: Context, done: (RoadGraph?) -> Unit) = Roads.load(context) { data ->
        worker.execute {
            val g = graph ?: runCatching { RoadGraph(data) }.getOrNull()?.also { graph = it }
            done(g)
        }
    }

    /** Mạng đường (dựng một lần); trả lời ở luồng chính. */
    fun graph(context: Context, done: (RoadGraph?) -> Unit) = graphInBackground(context) { g -> main.post { done(g) } }

    fun plan(context: Context, from: Fix, to: Place, wish: Wish = Wish(), onDone: (Route?) -> Unit) {
        val vehicle = Roads.vehicle(context)
        graphInBackground(context) { g ->
            val r = g?.let { runCatching { Router(it, vehicle).route(from.lat, from.lon, headingOf(from), to.lat, to.lon, to.name, wish) }.getOrNull() }
            main.post { onDone(r) }
        }
    }

    /** Một tuyến để chọn, kèm những gì cần hiện. */
    class Choice(val route: Route, val road: String, val cameras: Int, val lights: Int)

    /** Tuyến đã có [best] và tối đa hai tuyến khác. Lâu gấp mấy lần tìm một tuyến, nên gọi sau khi đã hiện [best]. */
    fun choices(context: Context, from: Fix, to: Place, best: Route, onDone: (List<Choice>) -> Unit) {
        val vehicle = Roads.vehicle(context)
        graphInBackground(context) { g ->
            val all = listOf(best) + (g?.let {
                runCatching { Router(it, vehicle).others(best, from.lat, from.lon, headingOf(from), to.lat, to.lon, to.name) }.getOrNull()
            } ?: emptyList())
            val data = g?.data
            val roads = if (data == null) all.map { "" } else RouteChoices.names(all, data)
            val list = all.mapIndexed { i, r -> Choice(r, roads[i], if (data == null) 0 else RouteChoices.cameras(r, data), if (data == null) 0 else RouteChoices.lights(r, data)) }
            main.post { onDone(list) }
        }
    }

    private fun headingOf(f: Fix) = f.bearing.takeIf { (f.speedMps ?: 0.0) >= 2 }

    fun find(context: Context, query: String, lat: Double, lon: Double, onDone: (List<Place>) -> Unit) = Roads.load(context) { data ->
        worker.execute {
            val s = search ?: PlaceSearch(data).also { search = it }
            val found = s.find(query, lat, lon)
            main.post { onDone(found) }
        }
    }

    /** [demo]: chạy giả dọc tuyến thay cho GPS. */
    fun start(context: Context, route: Route, to: Place, demo: Boolean) {
        val app = context.applicationContext
        session?.stop()
        destination = to
        val s = NavSession(WatchLink::offer, ::secondsOfDay) { fix -> reroute(app, fix) }
        session = s
        ownsService = ownsService || demo || !DriveService.running
        WatchLink.start(app)
        s.setRoute(route)
        if (!DriveService.running || demo || DriveService.isDemo) DriveService.start(app, demoRoute = if (demo) route else null)
    }

    private fun reroute(app: Context, fix: Fix) {
        val s = session ?: return
        val to = destination ?: return
        val wish = s.guide?.route?.sameAgain() ?: Wish()
        plan(app, fix, to, wish) { if (session === s) s.setRoute(it) }
    }

    fun onFix(context: Context, fix: Fix) {
        val s = session ?: return
        s.onFix(fix)
        if (s.finished) ended(context)
    }

    fun stop(context: Context) {
        val s = session ?: return
        s.stop()
        ended(context)
    }

    /** Google Maps dẫn xong trước khi tuyến riêng xong: dịch vụ tự bật theo Google Maps giờ dừng cùng tuyến này. */
    fun ownService() { ownsService = true }

    private fun ended(context: Context) {
        session = null
        if (ownsService) DriveService.release(context)
        ownsService = false
    }

    private fun secondsOfDay() = Calendar.getInstance().let {
        it.get(Calendar.HOUR_OF_DAY) * 3600 + it.get(Calendar.MINUTE) * 60 + it.get(Calendar.SECOND)
    }

    // --- địa điểm chia sẻ từ app khác ---

    /** Đổi nội dung chia sẻ thành địa điểm; guessed: chỉ đoán theo tên, có thể là chỗ khác trùng tên. Có thể phải mở link rút gọn (cần mạng). null: không ra được. */
    fun resolveShared(context: Context, text: String, near: Pair<Double, Double>, onDone: (Place?, name: String, guessed: Boolean) -> Unit) {
        val app = context.applicationContext
        val p = SharedPlace.parse(text)
        if (p.lat != null && p.lon != null) {
            onDone(Place(p.name.ifEmpty { "Điểm được chia sẻ" }, p.lat, p.lon, 0.0, false), p.name, false)
            return
        }
        Thread {
            val finalUrl = p.url?.let { runCatching { follow(it) }.getOrNull() }
            val address = finalUrl?.let(SharedPlace::nameInUrl)
            val name = p.name.ifEmpty { address ?: "" }
            val at = finalUrl?.let(SharedPlace::coordinates)
                ?: listOfNotNull(address, name.ifEmpty { null }).firstNotNullOfOrNull { geocode(app, it, near) }
            main.post {
                if (at != null) onDone(Place(name.ifEmpty { "Điểm được chia sẻ" }, at.first, at.second, 0.0, false), name, false)
                else if (name.isEmpty()) onDone(null, "", false)
                else find(app, name, near.first, near.second) { onDone(it.firstOrNull(), name, true) }
            }
        }.start()
    }

    /** Lần theo link rút gọn, chỉ trong các trang của Google; dừng ngay khi thấy toạ độ. */
    private fun follow(start: String): String {
        var url = start
        repeat(6) {
            if (SharedPlace.coordinates(url) != null) return url
            val u = URL(url)
            if (u.protocol != "https" || !(u.host == "goo.gl" || u.host.endsWith(".goo.gl") || u.host == "google.com" || u.host.endsWith(".google.com"))) return url
            val c = u.openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 8_000
                c.readTimeout = 8_000
                val next = if (c.responseCode in 300..399) c.getHeaderField("Location") else null
                url = URL(u, next ?: return url).toString()
            } finally {
                c.disconnect()
            }
        }
        return url
    }

    @Suppress("DEPRECATION") // bản không đồng bộ chỉ có từ Android 13; ở đây đã chạy ở luồng riêng
    private fun geocode(context: Context, name: String, near: Pair<Double, Double>): Pair<Double, Double>? = runCatching {
        // Khung miền Bắc; tên phố trùng nhau ở nhiều tỉnh thì lấy chỗ gần nhất.
        Geocoder(context).getFromLocationName(name, 5, 19.85, 102.0, 23.5, 108.3)?.map { it.latitude to it.longitude }
            ?.minByOrNull { (la, lo) -> Geo.offset(near.first, near.second, la, lo).let { (x, y) -> Geo.hypot(x, y) } }
    }.getOrNull()
}
