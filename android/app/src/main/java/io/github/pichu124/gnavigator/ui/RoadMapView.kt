package io.github.pichu124.gnavigator.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import io.github.pichu124.gnavigator.route.Route
import io.github.pichu124.gnavigator.route.RouteGuide
import io.github.pichu124.gnavigator.safety.Camera
import io.github.pichu124.gnavigator.safety.RoadSign
import io.github.pichu124.gnavigator.safety.RoadData
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Bản đồ vẽ từ dữ liệu có sẵn trong app, không cần mạng. Nền được vẽ sẵn thành ảnh ở luồng nền;
 * mỗi khung hình chỉ xoay/dời ảnh rồi vẽ tuyến, tên đường, camera và vị trí xe lên trên.
 */
class RoadMapView(context: Context) : View(context) {
    /** Bám theo xe, hướng đi luôn quay lên trên. Kéo hẳn bản đồ thì thôi bám. */
    var following = true; private set
    /** Đã tự chỉnh mức phóng bằng tay: giữ nguyên, thôi phóng theo tốc độ và chỗ rẽ. */
    private var ownZoom = false
    /** Bản đồ đang tự lo cả chỗ nhìn lẫn mức phóng. */
    val auto get() = following && !ownZoom
    var onFollowChanged: () -> Unit = {}
    var onLongPress: (lat: Double, lon: Double) -> Unit = { _, _ -> }
    /** Vẽ nền ngay trong onDraw và không chạy hiệu ứng; chỉ dùng khi chụp màn hình lúc kiểm thử. */
    var synchronous = false
    /** Phần bị biển chỉ đường và bảng dưới cùng che, pixel. */
    var coveredTop = 0
    var coveredBottom = 0
    /** Phần bên trái bị bảng che khi xoay ngang; tâm nhìn dời sang giữa phần còn lại. */
    var coveredLeft = 0
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    /** Các ô nhỏ (tốc độ, camera) đang đè lên bản đồ. */
    var panels = emptyList<RectF>()
    /** Còn bao nhiêu mét tới chỗ rẽ; null khi không có. */
    var turnM: Int? = null
    /** Đường sắp rẽ vào: tên này được ưu tiên hiện. */
    var nextRoad = ""

    private val dp = resources.displayMetrics.density
    private val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private val colors = if (night) Palette.NIGHT else Palette.DAY
    private val worker = Executors.newSingleThreadExecutor()
    private var painter: MapPainter? = null
    private var data: RoadData? = null
    private var frame: MapFrame? = null
    private var painting = false

    private var cx = Flat.x(105.8522) // tâm nhìn, mét; trước khi có vị trí: Hồ Gươm
    private var cy = Flat.y(21.0285)
    private var mpp = 0.0             // mét mỗi pixel màn hình; 0: chưa biết cỡ màn hình
    private var turn = 0.0            // bản đồ đang quay bao nhiêu độ (hướng đi ở phía trên)

    private val car = Glide()
    private val look = Turner() // hướng mũi tên đang hiện
    /** Hướng máy đang quay, khi nên theo la bàn thay cho hướng đi; null thì theo hướng đi. */
    var facing: Double? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    private var speedMps = 0.0
    private var seenAt = 0L     // lần cuối có vị trí tốt
    private var stale = false
    private var touchedAt = 0L
    private var drawnAt = -1L
    // Lúc quay về xe: còn cách chỗ phải nhìn bao nhiêu, giảm dần về 0.
    private var offX = 0.0
    private var offY = 0.0
    private var offTurn = 0.0
    /** Tâm nhìn nằm ở bao nhiêu phần chiều cao. */
    private var anchor = 0.68

    /** Khúc từ điểm [first] tới [last] của tuyến. */
    private class Part(val first: Int, val last: Int, val path: Path, val x0: Float, val y0: Float, val x1: Float, val y1: Float)

    /** Hình một tuyến, mét tính từ đầu tuyến. Tuyến dài có hàng chục nghìn điểm: cắt khúc để mỗi khung hình chỉ vẽ khúc đang thấy. */
    private class Line(val route: Route) {
        val track = Track(route)
        val x = track.x[0]
        val y = track.y[0]
        private val coarse = route.simplify(WIDE_MPP * 2) // cả tuyến đã rút gọn, để nhìn rộng
        private val parts = (0 until route.size - 1 step PART).map { a -> part((a..minOf(a + PART, route.size - 1)).toList()) }
        private val wide = part(coarse).path
        private val rest = Path()

        private fun part(points: List<Int>): Part {
            val path = Path()
            val xs = points.map { (track.x[it] - x).toFloat() }
            val ys = points.map { (track.y[it] - y).toFloat() }
            for (i in points.indices) if (i == 0) path.moveTo(xs[0], ys[0]) else path.lineTo(xs[i], ys[i])
            return Part(points.first(), points.last(), path, xs.min(), ys.min(), xs.max(), ys.max())
        }

        /** Các nét cần vẽ trong khoảng [reach] mét quanh ([cx], [cy]), bỏ phần trước mét [cutM]. */
        fun paths(cx: Double, cy: Double, reach: Double, isWide: Boolean, cutM: Double): List<Path> {
            val at = if (cutM > 0) route.indexAt(cutM) else -1
            if (isWide) return if (at < 0) listOf(wide) else listOf(from(cutM, coarse.filter { it > at }))
            val seen = parts.filter { it.last > at && it.x1 >= cx - reach && it.x0 <= cx + reach && it.y1 >= cy - reach && it.y0 <= cy + reach }
            return seen.map { if (it.first <= at) from(cutM, (at + 1..it.last)) else it.path }
        }

        private fun from(cutM: Double, points: Iterable<Int>): Path {
            val (sx, sy) = track.at(cutM)
            rest.rewind()
            rest.moveTo((sx - x).toFloat(), (sy - y).toFloat())
            for (i in points) rest.lineTo((track.x[i] - x).toFloat(), (track.y[i] - y).toFloat())
            return rest
        }
    }
    private var route: Line? = null
    private var routeNames = emptySet<String>()
    private var others = emptyList<Line>()
    private var target: Pair<Double, Double>? = null

    private val image = Paint(Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mark = CameraMark(context)
    private val signMark = SignMark(context)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Kit.bold(context) }
    private val matrix = Matrix()

    /** Một tên đang hiện, hoặc đang mờ dần đi. */
    private class Shown(val text: String, val spot: MapLabel.Spot) {
        var alpha = 0f
        var wanted = true
    }
    private val shown = HashMap<String, Shown>()
    private val widths = HashMap<String, Float>()
    private var namedAt = 0L
    private var namedFrame: MapFrame? = null
    private var namedMpp = 0.0

    /** Toạ độ tính sẵn của các dấu; camera và biển đổi khi nạp gói mới. */
    private var cameraSpots = Spots(0, { 0.0 }, { 0.0 })
    private var lightSpots = cameraSpots
    private var signSpots = cameraSpots
    private var spotCameras: List<Camera>? = null
    private var spotSigns: List<RoadSign>? = null

    private fun loadSpots(cameras: List<Camera>, signs: List<RoadSign>) {
        if (cameras !== spotCameras) {
            spotCameras = cameras
            cameraSpots = Spots(cameras.size, { cameras[it].lat }, { cameras[it].lon })
        }
        if (signs !== spotSigns) {
            spotSigns = signs
            signSpots = Spots(signs.size, { signs[it].lat }, { signs[it].lon })
        }
    }

    fun setData(d: RoadData) {
        data = d
        lightSpots = d.lights.let { l -> Spots(l.size, { l[it].first }, { l[it].second }) }
        painter = MapPainter(d)
        frame = null
        invalidate()
    }

    fun setRoute(r: Route?) {
        if (r === route?.route) return
        route = r?.let(::reuse)
        val d = data
        routeNames = if (r == null || d == null) emptySet() else r.ways.mapTo(HashSet()) { d.name(it) }
        invalidate()
    }

    /** Các tuyến khác có thể chọn, vẽ mờ bên dưới. */
    fun setOthers(list: List<Route>) {
        if (list == others.map { it.route }) return
        others = list.map(::reuse)
        invalidate()
    }

    private fun reuse(r: Route) = (others + listOfNotNull(route)).firstOrNull { it.route === r } ?: Line(r)

    fun setTarget(lat: Double, lon: Double) {
        target = Flat.x(lon) to Flat.y(lat)
        invalidate()
    }

    fun clearTarget() {
        target = null
        invalidate()
    }

    private fun now() = SystemClock.elapsedRealtime()

    /**
     * Vị trí mới. [on], [spot]: đang ở đâu trên tuyến đang vẽ, null khi không đi theo tuyến. [good]: đủ chính xác để tin.
     * [ageMs]: vị trí đã cũ bao lâu.
     */
    fun setPosition(lat: Double, lon: Double, heading: Double?, speedMps: Double = 0.0, on: Route? = null, spot: RouteGuide.Spot? = null,
                    good: Boolean = true, ageMs: Long = 0) {
        val t = now()
        val line = route?.takeIf { on != null && it.route === on }
        car.aim(Flat.x(lon), Flat.y(lat), heading, speedMps, line?.track, spot, t, jump = synchronous)
        this.speedMps = speedMps
        if (good) seenAt = t - ageMs
        stale = t - seenAt > FollowRule.STALE_MS
        invalidate()
    }

    /** Gọi đều đặn: nhận ra lúc mất GPS, và tự quay về xe khi đang đi mà bản đồ bị kéo đi chỗ khác. */
    fun tick(driving: Boolean) {
        val t = now()
        val old = car.ready && t - seenAt > FollowRule.STALE_MS
        if (old != stale) {
            stale = old
            invalidate()
        }
        if (driving && !auto && !stale && speedMps >= MOVING_MPS && t - touchedAt >= FollowRule.RETURN_MS) follow()
    }

    /** Khi bám theo, xe nằm hơi thấp trong phần không bị che, để thấy đường phía trước. */
    private fun carAt(): Double {
        if (height == 0) return anchor
        val open = (height - coveredTop - coveredBottom).coerceAtLeast(height / 4)
        return ((coveredTop + open * CAR_AT) / height).coerceAtMost(0.8)
    }

    /** Mức phóng nên có khi bám theo xe. */
    private fun goalMpp(): Double {
        val ahead = (height * carAt() - coveredTop).coerceAtLeast(150.0 * dp)
        return (FollowRule.aheadM(speedMps * 3.6, turnM) / ahead).coerceIn(CLOSEST / dp, FARTHEST / dp)
    }

    fun follow() {
        following = true
        ownZoom = false
        val far = hypot(cx - car.x, cy - car.y) > 3 * height * mpp || goalMpp().let { it > 3 * mpp || it < mpp / 3 }
        if (far || synchronous || height == 0) {
            offX = 0.0
            offY = 0.0
            offTurn = 0.0
            anchor = carAt()
            if (height > 0) mpp = goalMpp()
        } else {
            offX = cx - car.x
            offY = cy - car.y
            offTurn = Glide.turn(look.shown, turn)
        }
        onFollowChanged()
        invalidate()
    }

    /** Tính chỗ nhìn cho khung hình lúc [t]; true: còn chuyển động, phải vẽ tiếp. */
    private fun advance(t: Long): Boolean {
        val ms = if (drawnAt < 0) 0.0 else (t - drawnAt).coerceIn(0, 100).toDouble()
        drawnAt = t
        var moving = car.step(t)
        if (look.step(car.heading, facing, ms, jump = synchronous)) moving = true
        if (!following) return moving
        val left = FollowRule.left(ms)
        offX *= left
        offY *= left
        offTurn *= left
        if (hypot(offX, offY) > mpp || abs(offTurn) > 0.2) moving = true else {
            offX = 0.0
            offY = 0.0
            offTurn = 0.0
        }
        val at = carAt()
        anchor = if (synchronous || abs(anchor - at) * height < 1) at else at + (anchor - at) * left
        if (anchor != at) moving = true
        if (car.ready) {
            cx = car.x + offX
            cy = car.y + offY
            turn = look.shown + offTurn
        }
        if (!ownZoom) {
            val goal = goalMpp()
            mpp = if (synchronous) goal else FollowRule.approach(mpp, goal, ms)
            if (mpp != goal) moving = true
        }
        return moving
    }

    /** Nhìn cả tuyến; [top] và [bottom]: phần màn hình bị che (pixel). */
    fun showRoute(top: Int, bottom: Int) {
        val r = route ?: return
        if (width == 0) return
        unfollow()
        touchedAt = now()
        turn = 0.0
        val all = others + r
        val xs = all.flatMap { it.route.lon.map(Flat::x) }
        val ys = all.flatMap { it.route.lat.map(Flat::y) }
        val margin = 40 * dp
        // Màn thấp mà bảng cao thì phần trống có khi còn rất ít.
        val wide = (width - coveredLeft - 2 * margin).coerceAtLeast(margin)
        val tall = (height - top - bottom - 2 * margin).coerceAtLeast(margin)
        mpp = max((xs.max() - xs.min()) / wide, (ys.max() - ys.min()) / tall)
            .coerceIn(MIN_MPP, MAX_MPP)
        cx = (xs.max() + xs.min()) / 2
        cy = (ys.max() + ys.min()) / 2 + (bottom - top) / 2.0 * mpp
        invalidate()
    }

    fun showPoint(lat: Double, lon: Double) {
        unfollow()
        touchedAt = now()
        cx = Flat.x(lon)
        cy = Flat.y(lat)
        if (width > 0) mpp = 900.0 / width
        invalidate()
    }

    private fun unfollow() {
        if (!following) return
        following = false
        anchor = 0.5
        onFollowChanged()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (mpp == 0.0 && h > 0) mpp = goalMpp()
    }

    private fun anchorX() = (coveredLeft + width) / 2f
    private fun anchorY() = (height * anchor).toFloat()

    override fun onDraw(c: Canvas) {
        c.drawColor(colors.land)
        if (mpp == 0.0) return
        val t = now()
        val ms = if (drawnAt < 0) 0L else t - drawnAt
        var moving = advance(t)
        val ax = anchorX()
        val ay = anchorY()
        ensureFrame()
        frame?.let { f ->
            matrix.reset()
            matrix.postTranslate(-f.bitmap.width / 2f, -f.bitmap.height / 2f)
            matrix.postScale((f.mpp / mpp).toFloat(), (f.mpp / mpp).toFloat())
            matrix.postTranslate(((f.x - cx) / mpp).toFloat(), ((f.y - cy) / mpp).toFloat())
            matrix.postRotate(-turn.toFloat())
            matrix.postTranslate(ax, ay)
            c.drawBitmap(f.bitmap, matrix, image)
        }
        for (o in others) drawRoute(c, ax, ay, o, OTHER, OTHER_EDGE, 0.0)
        route?.let { drawRoute(c, ax, ay, it, ROUTE, ROUTE_EDGE, if (car.isOn(it.track)) car.cutM else 0.0) }
        val marks = marks()
        frame?.let { if (drawLabels(c, it, marks, t, ms)) moving = true }
        // Dấu chắc chắn vẽ sau để không bị dấu chưa chắc che.
        for (m in marks) m.sign?.let { signMark.draw(c, m.x, m.y, m.r, it) }
        for (m in marks) if (m.camera == null && m.sign == null) light(c, m.x, m.y)
        for (m in marks) if (m.camera?.sure == false) camera(c, m, m.camera)
        for (m in marks) if (m.camera?.sure == true) camera(c, m, m.camera)
        target?.let { (x, y) -> pin(c, x, y) }
        if (car.ready) drawCar(c)
        if (moving) postInvalidateOnAnimation()
    }

    private fun drawRoute(c: Canvas, ax: Float, ay: Float, r: Line, color: Int, edge: Int, cutM: Double) {
        c.save()
        c.translate(ax, ay)
        c.rotate(-turn.toFloat())
        c.scale((1 / mpp).toFloat(), (1 / mpp).toFloat())
        c.translate((r.x - cx).toFloat(), (r.y - cy).toFloat())
        val reach = (hypot(width.toDouble(), height.toDouble()) + 12 * dp) * mpp
        val wide = FollowRule.routeDp(mpp * dp)
        val paths = r.paths(cx - r.x, cy - r.y, reach, mpp >= WIDE_MPP, cutM)
        line.color = edge
        line.strokeWidth = (wide * dp * mpp).toFloat()
        for (p in paths) c.drawPath(p, line)
        line.color = color
        line.strokeWidth = (wide * 0.7 * dp * mpp).toFloat()
        for (p in paths) c.drawPath(p, line)
        c.restore()
    }

    private fun screen(x: Double, y: Double): Pair<Float, Float> {
        val r = -turn * PI / 180
        val dx = (x - cx) / mpp
        val dy = (y - cy) / mpp
        return (anchorX() + dx * cos(r) - dy * sin(r)).toFloat() to (anchorY() + dx * sin(r) + dy * cos(r)).toFloat()
    }

    /** Dấu camera, biển báo, hoặc cột đèn (cả hai null) đang thấy trên màn hình; [r]: bán kính chỗ nó chiếm. */
    private class Mark(val x: Float, val y: Float, val r: Float, val camera: Camera?, val sign: RoadSign? = null, val pinned: Boolean = false)

    private fun marks(): List<Mark> {
        val d = data ?: return emptyList()
        val perDp = mpp * dp
        val out = ArrayList<Mark>()
        val cameras = d.cameras // giữ một bản: gói mới có thể vào giữa chừng
        val signs = d.signs
        loadSpots(cameras, signs)
        // Màn hình xoay kiểu gì cũng nằm trong khoảng này quanh xe; phần lớn dấu bị loại ngay, không phải tính góc.
        val reach = hypot(max(anchorX(), width - anchorX()).toDouble(), max(anchorY(), height - anchorY()).toDouble()) * mpp + 1
        fun seen(x: Float, y: Float) = x >= 0 && y >= 0 && x <= width && y <= height
        if (perDp <= CAMERA_M_PER_DP) cameraSpots.near(cx, cy, reach) { i -> // nhìn rộng thì camera chỉ che mất đường
            val cam = cameras[i]
            val (x, y) = screen(cameraSpots.x[i], cameraSpots.y[i])
            if (!seen(x, y)) return@near
            // Nhìn gần thì là ghim, mũi chỉ đúng chỗ đặt; nhìn rộng thì thu lại thành chấm tròn có hình camera.
            val pinned = perDp <= PIN_M_PER_DP && !cam.isSpot
            val r = (if (pinned) 12.5f else if (perDp > PIN_M_PER_DP) (if (cam.sure) 7.5f else 3.5f) else 10f) * dp
            out.add(Mark(x, if (pinned) y - CameraMark.TIP * r else y, r, cam, pinned = pinned))
        }
        if (perDp <= LIGHT_M_PER_DP) lightSpots.near(cx, cy, reach) { i ->
            val (x, y) = screen(lightSpots.x[i], lightSpots.y[i])
            if (!seen(x, y)) return@near
            // Ngã tư có cả camera thì đèn đứng sang bên phải dấu camera cho khỏi bị che.
            val cam = cameraSpots.first(lightSpots.x[i], lightSpots.y[i], LIGHT_CLEAR_DP * dp * mpp)
            out.add(Mark(if (cam < 0) x else screen(cameraSpots.x[cam], cameraSpots.y[cam]).first + LIGHT_CLEAR_DP * dp, y, 9 * dp, null))
        }
        if (perDp <= SIGN_M_PER_DP) signSpots.near(cx, cy, reach) { i ->
            val s = signs[i]
            if (!s.kind.onMap) return@near
            val (x, y) = screen(signSpots.x[i], signSpots.y[i])
            if (!seen(x, y)) return@near
            val r = 8 * dp
            // Phố dày biển: chỗ đã có dấu thì thôi, kẻo che mất đường.
            if (out.none { hypot((it.x - x).toDouble(), (it.y - y).toDouble()) < it.r + r }) out.add(Mark(x, y, r, null, s))
        }
        return out
    }

    /** Chọn lại tên nào hiện ở đâu. Tên sắp rẽ vào được chọn chỗ trước, rồi đường lớn, rồi tên đang hiện sẵn. */
    private fun chooseLabels(f: MapFrame, marks: List<Mark>) {
        val layout = LabelLayout(pad = (if (mpp * dp >= 11) 26 else 8) * dp, apart = 230 * dp)
        for (m in marks) layout.block(m.x, m.y, m.r)
        for (p in panels) layout.cover(p.left, p.top, p.right, p.bottom)
        layout.cover(0f, 0f, width.toFloat(), coveredTop.toFloat())
        if (coveredLeft > 0) layout.cover(0f, 0f, coveredLeft.toFloat(), height.toFloat())
        layout.cover(0f, (height - coveredBottom).toFloat(), width.toFloat(), height.toFloat())
        route?.let { r -> // chấm đều dọc phần tuyến phía trước đang thấy
            var m = if (car.isOn(r.track)) car.cutM else 0.0
            val end = min(m + LINE_DOTS * 12 * dp * mpp, r.route.lengthM)
            while (m <= end) {
                val (x, y) = r.track.at(m).let { (wx, wy) -> screen(wx, wy) }
                layout.line(x, y, 6 * dp)
                m += 12 * dp * mpp
            }
        }
        if (car.ready) screen(car.x, car.y).let { (x, y) -> layout.block(x, y, 18 * dp) }
        target?.let { (wx, wy) -> screen(wx, wy).let { (x, y) -> layout.block(x, y - 24 * dp, 20 * dp) } }
        for (s in shown.values) s.wanted = false
        fun key(l: MapLabel, s: MapLabel.Spot) = "${l.text}|${s.x.toInt()}|${s.y.toInt()}"
        val now = shown.values.filter { it.alpha > 0 }.mapTo(HashSet()) { it.text }
        fun isNext(l: MapLabel) = nextRoad.contains(l.text, ignoreCase = true)
        val order = f.labels.sortedWith(compareBy({ if (isNext(it)) -1 else it.rank }, { it.text !in now }))
        for (l in order) {
            val spots = l.spots.filter {
                val (x, y) = screen(it.x, it.y)
                x > coveredLeft && x < width && y > coveredTop && y < height - coveredBottom
            }.sortedByDescending { shown.containsKey(key(l, it)) } // chỗ đang hiện mà còn trống thì giữ
            if (spots.isEmpty()) continue
            val w = widths.getOrPut(l.text) { text.measureText(l.text) }
            if (l.roadM / mpp < w * 0.75 && !isNext(l)) continue // tên dài hơn cả con đường thì không biết là của đường nào
            val i = layout.place(l.text, w, text.textSize, spots.map { s -> screen(s.x, s.y).let { (x, y) -> LabelLayout.Spot(x, y, (s.angle - turn).toFloat()) } },
                onLine = l.text in routeNames)
            if (i >= 0) shown.getOrPut(key(l, spots[i])) { Shown(l.text, spots[i]) }.wanted = true
        }
    }

    /** true: còn tên đang hiện dần hoặc mờ dần. */
    private fun drawLabels(c: Canvas, f: MapFrame, marks: List<Mark>, t: Long, ms: Long): Boolean {
        text.textSize = 12.5f * dp
        if (synchronous) shown.clear()
        if (synchronous || f !== namedFrame || t - namedAt >= NAME_MS || abs(mpp / namedMpp - 1) > 0.1) {
            namedAt = t
            namedFrame = f
            namedMpp = mpp
            chooseLabels(f, marks)
        }
        var fading = false
        val all = shown.values.iterator()
        while (all.hasNext()) {
            val l = all.next()
            val step = if (synchronous) 1f else ms.coerceAtMost(100) / FADE_MS
            l.alpha = (l.alpha + if (l.wanted) step else -step).coerceIn(0f, 1f)
            if (!l.wanted && l.alpha == 0f) {
                all.remove()
                continue
            }
            if (l.alpha < 1f) fading = true
            val (x, y) = screen(l.spot.x, l.spot.y)
            // Chữ chạy dọc theo đường nhưng không bao giờ lộn ngược.
            var a = ((l.spot.angle - turn) % 360 + 360) % 360
            if (a > 90 && a < 270) a -= 180
            c.save()
            c.translate(x, y)
            c.rotate(a.toFloat())
            text.style = Paint.Style.STROKE
            text.strokeWidth = 3 * dp
            text.color = colors.halo
            text.alpha = (255 * l.alpha).toInt()
            c.drawText(l.text, 0f, 4.5f * dp, text)
            text.style = Paint.Style.FILL
            text.color = colors.text
            text.alpha = (255 * l.alpha).toInt()
            c.drawText(l.text, 0f, 4.5f * dp, text)
            c.restore()
        }
        return fading
    }

    private fun camera(c: Canvas, m: Mark, cam: Camera) = mark.dot(c, m.x, m.y, m.r, dp,
        if (cam.isSpot) CameraMark.Kind.SPOT else if (cam.sure) CameraMark.Kind.SURE else CameraMark.Kind.MAYBE, m.pinned)

    /** Cột đèn nhỏ ba màu; chỉ hiện khi nhìn gần. */
    private fun light(c: Canvas, x: Float, y: Float) {
        fill.color = Color.WHITE
        c.drawRoundRect(x - 5.5f * dp, y - 11 * dp, x + 5.5f * dp, y + 11 * dp, 4 * dp, 4 * dp, fill)
        fill.color = LIGHT_BOX
        c.drawRoundRect(x - 4.5f * dp, y - 10 * dp, x + 4.5f * dp, y + 10 * dp, 3 * dp, 3 * dp, fill)
        for ((i, color) in LIGHTS.withIndex()) {
            fill.color = color
            c.drawCircle(x, y + (i - 1) * 6 * dp, 2.4f * dp, fill)
        }
    }

    private fun pin(c: Canvas, wx: Double, wy: Double) {
        val (x, y) = screen(wx, wy)
        fill.color = PIN
        c.drawPath(Path().apply { moveTo(x, y); lineTo(x - 11 * dp, y - 20 * dp); lineTo(x + 11 * dp, y - 20 * dp); close() }, fill)
        c.drawCircle(x, y - 27 * dp, 13.5f * dp, fill)
        fill.color = Color.WHITE
        c.drawCircle(x, y - 27 * dp, 5 * dp, fill)
    }

    /** Mũi tên xanh; xám khi vị trí đã cũ (mất GPS). */
    private fun drawCar(c: Canvas) {
        val (x, y) = screen(car.x, car.y)
        c.save()
        c.translate(x, y)
        c.rotate((look.shown - turn).toFloat())
        fill.color = Color.WHITE
        c.drawCircle(0f, 0f, 17 * dp, fill)
        fill.color = if (stale) LOST else ROUTE
        c.drawPath(Path().apply {
            moveTo(0f, -13 * dp); lineTo(9.5f * dp, 10 * dp); lineTo(0f, 5 * dp); lineTo(-9.5f * dp, 10 * dp); close()
        }, fill)
        c.restore()
    }

    /** Vẽ lại nền khi sắp nhìn ra ngoài ảnh cũ hoặc mức phóng đã khác nhiều. Ảnh lấy tâm màn hình làm tâm, không phải chỗ xe. */
    private fun ensureFrame() {
        val p = painter ?: return
        if (painting) return
        val (mx, my) = world(width / 2f, height / 2f)
        val screenPx = hypot(width / 2.0, height / 2.0)
        val goal = if (auto) goalMpp() else mpp
        frame?.let { f ->
            val zoom = f.mpp * SHRINK / mpp
            val covered = hypot(f.x - mx, f.y - my) + screenPx * mpp * EARLY <= f.radiusM
            if (covered && zoom in (if (mpp == goal) 0.75..1.3 else 0.65..1.45)) return
        }
        // Đang phóng dở thì vẽ sẵn cho mức sắp tới, đỡ phải vẽ lại nhiều lần.
        val next = goal.coerceIn(mpp / 1.15, mpp * 1.35)
        val shrink = min(SHRINK, MAX_HALF / (screenPx * 1.25))
        val half = (screenPx * max(1.0, mpp / next) * 1.45 * shrink).coerceIn(128.0, MAX_HALF)
        val imageMpp = next / shrink
        // Đang chạy thì lệch tâm về phía trước để đi được xa hơn mới phải vẽ lại.
        val spare = if (following && speedMps >= MOVING_MPS) (half * imageMpp - screenPx * max(mpp, next) * EARLY).coerceAtLeast(0.0) * 0.8 else 0.0
        val r = turn * PI / 180
        val x = mx + spare * sin(r)
        val y = my - spare * cos(r)
        val side = half.toInt() * 2
        val scale = dp * shrink.toFloat()
        if (synchronous) {
            frame = p.paint(x, y, imageMpp, side, scale, colors)
            return
        }
        painting = true
        worker.execute {
            val done = runCatching { p.paint(x, y, imageMpp, side, scale, colors) }.getOrNull()
            post {
                painting = false
                if (done != null) {
                    frame = done
                    invalidate()
                }
            }
        }
    }

    // --- chạm ---

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            zoomTo(mpp / d.scaleFactor, d.focusX, d.focusY)
            return true
        }
    })

    /** Phóng quanh chỗ ngón tay; đang bám theo xe thì phóng quanh xe. */
    private fun zoomTo(to: Double, x: Float, y: Float) {
        val (wx, wy) = world(x, y)
        mpp = to.coerceIn(MIN_MPP, MAX_MPP)
        if (following) {
            if (!ownZoom) {
                ownZoom = true
                onFollowChanged()
            }
        } else {
            val (nx, ny) = world(x, y)
            cx += wx - nx
            cy += wy - ny
        }
        invalidate()
    }

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (scaler.isInProgress) return true
            if (following) {
                // Xe xóc, tay chạm trượt nhẹ thì chưa coi là kéo.
                if (e1 != null && hypot(e2.x - e1.x, e2.y - e1.y) < PULL_DP * dp) return true
                // Đổi điểm neo từ chỗ xe về giữa màn hình mà không làm bản đồ nhảy.
                val (x, y) = world(anchorX(), height / 2f)
                unfollow()
                cx = x
                cy = y
            }
            val r = turn * PI / 180
            cx += (dx * cos(r) - dy * sin(r)) * mpp
            cy += (dx * sin(r) + dy * cos(r)) * mpp
            invalidate()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            zoomTo(mpp / 2, e.x, e.y)
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            if (scaler.isInProgress) return
            val (x, y) = world(e.x, e.y)
            onLongPress(Flat.lat(y), Flat.lon(x))
        }
    })

    private fun world(sx: Float, sy: Float): Pair<Double, Double> {
        val r = turn * PI / 180
        val dx = (sx - anchorX()).toDouble()
        val dy = (sy - anchorY()).toDouble()
        return cx + (dx * cos(r) - dy * sin(r)) * mpp to cy + (dx * sin(r) + dy * cos(r)) * mpp
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        touchedAt = now()
        scaler.onTouchEvent(e)
        gestures.onTouchEvent(e)
        return true
    }

    fun release() {
        worker.shutdown()
    }

    private companion object {
        const val CAR_AT = 0.72
        const val MOVING_MPS = 1.5
        const val PULL_DP = 25
        const val NAME_MS = 300L
        const val LINE_DOTS = 120
        const val FADE_MS = 250f
        // Mức phóng khi bám theo xe, mét mỗi dp.
        const val CLOSEST = 0.45
        const val FARTHEST = 4.0
        const val MIN_MPP = 0.1
        const val MAX_MPP = 500.0 // đủ thấy cả miền Bắc
        const val WIDE_MPP = 10.0
        const val PART = 200
        const val SHRINK = 0.7 // ảnh nền nhỏ hơn màn hình một chút cho đỡ tốn bộ nhớ
        const val MAX_HALF = 1500.0
        const val EARLY = 1.08 // còn từng này phần thì vẽ ảnh nền mới, để không bao giờ lộ chỗ trống
        val ROUTE = Color.rgb(0x1A, 0x73, 0xE8)
        val ROUTE_EDGE = Color.rgb(0x0B, 0x47, 0xA1)
        val LOST = Color.rgb(0x86, 0x8F, 0x9B)
        const val CAMERA_M_PER_DP = 15.0
        const val PIN_M_PER_DP = 5.0
        const val LIGHT_M_PER_DP = 4.0
        const val SIGN_M_PER_DP = 2.0
        const val LIGHT_CLEAR_DP = 18f
        val LIGHT_BOX = Color.rgb(0x26, 0x2D, 0x38)
        val LIGHTS = intArrayOf(Color.rgb(0xF4, 0x43, 0x36), Color.rgb(0xFF, 0xC1, 0x07), Color.rgb(0x4C, 0xAF, 0x50))
        val OTHER = Color.rgb(0x9A, 0xA7, 0xB8)
        val OTHER_EDGE = Color.rgb(0x5F, 0x6B, 0x7A)
        val PIN = Color.rgb(0xD9, 0x30, 0x25)
    }
}
