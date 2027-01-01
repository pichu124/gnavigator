package io.github.pichu124.gnavigator

import android.content.Context
import android.location.Geocoder
import android.os.Handler
import android.os.Looper
import io.github.pichu124.gnavigator.link.WatchLink
import io.github.pichu124.gnavigator.route.Latest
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
import io.github.pichu124.gnavigator.safety.RoadData
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Dẫn đường bằng tuyến tự tính trên điện thoại. Việc nặng chạy ở luồng nền; mọi hàm và mọi
 * lời gọi lại đều ở luồng chính. Hàm nào nhận onDone cũng luôn gọi nó đúng một lần, kể cả khi không nạp được
 * dữ liệu đường hay việc bị bỏ dở (null hoặc rỗng). Khi đang chạy thì chỉ dẫn từ Google Maps bị bỏ qua (NavListener).
 */
object Navigator {
    private val worker = Executors.newSingleThreadExecutor()  // tính tuyến
    // Việc phụ có luồng riêng để tính tuyến và ô tìm kiếm không phải chờ.
    private val finder = Executors.newSingleThreadExecutor()  // tìm địa điểm
    private val side = Executors.newSingleThreadExecutor()    // các tuyến khác để chọn
    private val previews = Latest()
    private val reroutes = Latest()
    private val others = Latest()
    @Volatile private var typed = "" // chữ đang tìm; luồng nền đọc để bỏ các lần tìm đã cũ
    private val main = Handler(Looper.getMainLooper())
    private var graph: RoadGraph? = null      // chỉ qua graphOf
    private var search: PlaceSearch? = null   // chỉ dùng ở luồng finder
    private var session: NavSession? = null
    private var destination: Place? = null
    private var ownsService = false

    val active get() = session?.finished == false
    val rerouting get() = session?.rerouting == true
    /** Đang đi lệch tuyến và chưa có tuyến mới. */
    val offRoute get() = active && session?.lost == true
    /** Tới nơi, phiên tự kết thúc (không phải do bấm Kết thúc). Màn hình đang mở đặt, gọi ở luồng chính. */
    var onArrived: (() -> Unit)? = null
    val route: Route? get() = if (active) session?.guide?.route else null
    /** Xe đang ở đâu trên [route]; null khi đang đi lệch. */
    val spot: RouteGuide.Spot? get() = if (active) session?.guide?.spot else null
    /** Tuyến phía trước xe, cho phần cảnh báo; null khi đang đi lệch. */
    val planned: Planned? get() = if (active) session?.guide?.planned() else null
    val destinationName get() = destination?.name ?: ""

    enum class PlanFailure {
        /** Nơi đi hoặc nơi đến không có đường nào trong dữ liệu ở gần. */
        OUTSIDE,
        /** Có đường ở nơi đến nhưng không nối với nơi đi, như ngoài đảo: phải đi phà. */
        ISLAND,
        /** Không nạp được dữ liệu đường. */
        LOAD_FAILED,
        /** Không tìm ra vì lý do khác, hoặc lần tính này bị bỏ vì đã có lần mới hơn. */
        NONE_FOUND,
    }

    /** Vì sao lần [plan] vừa trả lời không ra tuyến; đặt ngay trước khi gọi onDone, null khi có tuyến. */
    var lastPlanFailure: PlanFailure? = null; private set

    @Synchronized
    private fun graphOf(data: RoadData): RoadGraph? = graph ?: runCatching { RoadGraph(data) }.getOrNull()?.also { graph = it }

    /** Gọi [work] ở luồng [on]; null khi không nạp được dữ liệu đường. */
    private fun graphInBackground(context: Context, on: Executor = worker, work: (RoadGraph?) -> Unit) =
        Roads.load(context, onFail = { work(null) }) { data -> on.execute { work(graphOf(data)) } }

    /** Mạng đường (dựng một lần); trả lời ở luồng chính. */
    fun graph(context: Context, done: (RoadGraph?) -> Unit) = graphInBackground(context) { g -> main.post { done(g) } }

    /** Tính tuyến để xem trước. Gọi lần nữa thì lần trước bị bỏ (trả null). */
    fun plan(context: Context, from: Fix, to: Place, wish: Wish = Wish(), onDone: (Route?) -> Unit) {
        others.cancel()
        plan(context, from, to, wish, previews.next(), onDone)
    }

    private fun plan(context: Context, from: Fix, to: Place, wish: Wish, old: () -> Boolean, onDone: (Route?) -> Unit) {
        val vehicle = Roads.vehicle(context)
        graphInBackground(context) { g ->
            var why = if (g == null) PlanFailure.LOAD_FAILED else PlanFailure.NONE_FOUND
            val r = if (g == null || old()) null else runCatching {
                val router = Router(g, vehicle, old)
                router.route(from.lat, from.lon, headingOf(from), to.lat, to.lon, to.name, wish).also {
                    why = when (router.failure) {
                        Router.Failure.OUTSIDE -> PlanFailure.OUTSIDE
                        Router.Failure.ISLAND -> PlanFailure.ISLAND
                        else -> why
                    }
                }
            }.getOrNull()
            main.post {
                lastPlanFailure = if (r == null) why else null
                onDone(r)
            }
        }
    }

    /** Một tuyến để chọn, kèm những gì cần hiện. */
    class Choice(val route: Route, val road: String, val cameras: Int, val lights: Int)

    /**
     * Tuyến đã có [best] và tối đa hai tuyến khác. Lâu gấp mấy lần tìm một tuyến, nên gọi sau khi đã hiện [best].
     * Bắt đầu đi hoặc tính tuyến khác thì bỏ dở, trả về những gì đã có.
     */
    fun choices(context: Context, from: Fix, to: Place, best: Route, onDone: (List<Choice>) -> Unit) {
        val vehicle = Roads.vehicle(context)
        val old = others.next()
        graphInBackground(context, side) { g ->
            val list = if (g == null || old()) null else runCatching {
                val all = listOf(best) + Router(g, vehicle, old).others(best, from.lat, from.lon, headingOf(from), to.lat, to.lon, to.name)
                val roads = RouteChoices.names(all, g.data)
                all.mapIndexed { i, r -> Choice(r, roads[i], RouteChoices.cameras(r, g.data), RouteChoices.lights(r, g.data)) }
            }.getOrNull()
            main.post { onDone(list ?: listOf(Choice(best, "", 0, 0))) }
        }
    }

    private fun headingOf(f: Fix) = f.bearing.takeIf { (f.speedMps ?: 0.0) >= 2 }

    /** Tìm theo chữ đang gõ. Gõ thêm chữ mới thì lần tìm cũ chưa kịp chạy bị bỏ (trả danh sách rỗng). */
    fun find(context: Context, query: String, lat: Double, lon: Double, onDone: (List<Place>) -> Unit) {
        typed = query
        lookUp(context, query, lat, lon, { typed != query }, onDone)
    }

    private fun lookUp(context: Context, query: String, lat: Double, lon: Double, old: () -> Boolean, onDone: (List<Place>) -> Unit) =
        Roads.load(context, onFail = { onDone(emptyList()) }) { data ->
            finder.execute {
                val found = if (old()) null else runCatching { (search ?: PlaceSearch(data).also { search = it }).find(query, lat, lon) }.getOrNull()
                main.post { onDone(found ?: emptyList()) }
            }
        }

    /** [demo]: chạy giả dọc tuyến thay cho GPS. */
    fun start(context: Context, route: Route, to: Place, demo: Boolean) {
        val app = context.applicationContext
        // Từ giờ chỉ còn tuyến đang đi là quan trọng: đừng để việc xem trước giữ luồng tính tuyến.
        previews.cancel()
        reroutes.cancel()
        others.cancel()
        session?.stop()
        destination = to
        val s = NavSession(WatchLink::offer, ::secondsOfDay) { fix -> reroute(app, fix) }
        session = s
        ownsService = ownsService || demo || !DriveService.running
        WatchLink.start(app)
        if (!demo) WatchLink.tripStarted()
        s.setRoute(route)
        if (!DriveService.running || demo || DriveService.isDemo) DriveService.start(app, demoRoute = if (demo) route else null)
    }

    private fun reroute(app: Context, fix: Fix) {
        val s = session ?: return
        val to = destination ?: return
        val wish = s.guide?.route?.sameAgain() ?: Wish()
        previews.cancel()
        plan(app, fix, to, wish, reroutes.next()) { if (session === s) s.setRoute(it) }
    }

    fun onFix(context: Context, fix: Fix) {
        val s = session ?: return
        s.onFix(fix)
        if (!s.finished) return
        // Phiên chỉ tự kết thúc khi đã tới nơi.
        ended(context)
        onArrived?.invoke()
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
        reroutes.cancel()
        WatchLink.tripEnded()
        if (ownsService) DriveService.release(context)
        ownsService = false
    }

    private fun secondsOfDay() = Calendar.getInstance().let {
        it.get(Calendar.HOUR_OF_DAY) * 3600 + it.get(Calendar.MINUTE) * 60 + it.get(Calendar.SECOND)
    }

    // --- địa điểm chia sẻ từ app khác ---

    /**
     * Đổi nội dung chia sẻ thành địa điểm. Có thể phải mở link rút gọn (cần mạng). null: không ra được.
     *
     * guessed = false khi biết đúng chỗ: link có toạ độ, hoặc link hay lời nhắn có số nhà kèm tên đường và máy tra ra tới
     * đường đó. Còn lại chỉ là khớp theo tên (tra trên mạng hay trong máy): có thể là chỗ khác trùng tên.
     */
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
            val pin = finalUrl?.let(SharedPlace::coordinates)
            val found = if (pin != null) null else listOfNotNull(address, name.ifEmpty { null }).distinct().firstNotNullOfOrNull { geocode(app, it, near) }
            main.post {
                val at = pin ?: found?.at
                if (at != null) onDone(Place(name.ifEmpty { "Điểm được chia sẻ" }, at.first, at.second, 0.0, false), name, found?.guessed == true)
                else if (name.isEmpty()) onDone(null, "", false)
                else lookUp(app, name, near.first, near.second, { false }) { onDone(it.firstOrNull(), name, it.isNotEmpty()) }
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

    private class Found(val at: Pair<Double, Double>, val guessed: Boolean)

    @Suppress("DEPRECATION") // bản không đồng bộ chỉ có từ Android 13; ở đây đã chạy ở luồng riêng
    private fun geocode(context: Context, name: String, near: Pair<Double, Double>): Found? = runCatching {
        // Khung miền Bắc; tên phố trùng nhau ở nhiều tỉnh thì lấy chỗ gần nhất.
        Geocoder(context).getFromLocationName(name, 5, 19.85, 102.0, 23.5, 108.3)
            ?.minByOrNull { a -> Geo.offset(near.first, near.second, a.latitude, a.longitude).let { (x, y) -> Geo.hypot(x, y) } }
            // Không tra ra tên đường thì điểm trả về chỉ là giữa phường hay giữa thành phố.
            ?.let { Found(it.latitude to it.longitude, guessed = !SharedPlace.isAddress(name) || it.thoroughfare == null) }
    }.getOrNull()
}
