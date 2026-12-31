package io.github.pichu124.gnavigator.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.animation.LinearInterpolator
import io.github.pichu124.gnavigator.route.Route
import io.github.pichu124.gnavigator.safety.Camera
import io.github.pichu124.gnavigator.safety.RoadData
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Bản đồ vẽ từ dữ liệu có sẵn trong app, không cần mạng. Nền được vẽ sẵn thành ảnh ở luồng nền;
 * mỗi khung hình chỉ xoay/dời ảnh rồi vẽ tuyến, tên đường, camera và vị trí xe lên trên.
 */
class RoadMapView(context: Context) : View(context) {
    /** Bám theo xe, hướng đi luôn quay lên trên. Kéo bản đồ thì thôi bám. */
    var following = true; private set
    var onFollowChanged: () -> Unit = {}
    var onLongPress: (lat: Double, lon: Double) -> Unit = { _, _ -> }
    /** Vẽ nền ngay trong onDraw và không chạy hiệu ứng; chỉ dùng khi chụp màn hình lúc kiểm thử. */
    var synchronous = false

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

    private var hasPosition = false
    private var carX = 0.0
    private var carY = 0.0
    private var carHeading = 0.0
    private var animator: ValueAnimator? = null

    private class Part(val path: Path, val x0: Float, val y0: Float, val x1: Float, val y1: Float)

    /** Hình một tuyến, mét tính từ đầu tuyến. Tuyến dài có hàng chục nghìn điểm: cắt khúc để mỗi khung hình chỉ vẽ khúc đang thấy. */
    private inner class Line(val route: Route) {
        val x = Flat.x(route.lon[0])
        val y = Flat.y(route.lat[0])
        val parts = (0 until route.size - 1 step PART).map { a -> part((a..minOf(a + PART, route.size - 1)).toList()) }
        val wide = part(route.simplify(WIDE_MPP * 2)).path // cả tuyến đã rút gọn, để nhìn rộng

        private fun part(points: List<Int>): Part {
            val path = Path()
            val xs = points.map { (Flat.x(route.lon[it]) - x).toFloat() }
            val ys = points.map { (Flat.y(route.lat[it]) - y).toFloat() }
            for (i in points.indices) if (i == 0) path.moveTo(xs[0], ys[0]) else path.lineTo(xs[i], ys[i])
            return Part(path, xs.min(), ys.min(), xs.max(), ys.max())
        }
    }
    private var route: Line? = null
    private var others = emptyList<Line>()
    private var target: Pair<Double, Double>? = null

    private val image = Paint(Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mark = CameraMark(context)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Kit.bold(context) }
    private val matrix = Matrix()

    fun setData(d: RoadData) {
        data = d
        painter = MapPainter(d)
        frame = null
        invalidate()
    }

    fun setRoute(r: Route?) {
        if (r === route?.route) return
        route = r?.let(::reuse)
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

    /** Vị trí mới; chạy mượt tới đó trong gần một giây vì GPS chỉ báo mỗi giây một lần. */
    fun setPosition(lat: Double, lon: Double, heading: Double?) {
        val x = Flat.x(lon)
        val y = Flat.y(lat)
        val h = heading ?: carHeading
        animator?.cancel()
        val jump = hypot(x - carX, y - carY)
        if (!hasPosition || jump > 200 || synchronous) {
            hasPosition = true
            move(x, y, h)
            return
        }
        val x0 = carX
        val y0 = carY
        val h0 = carHeading
        val dh = (h - h0 + 540) % 360 - 180
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            interpolator = LinearInterpolator()
            addUpdateListener { val t = it.animatedValue as Float; move(x0 + (x - x0) * t, y0 + (y - y0) * t, h0 + dh * t) }
            start()
        }
    }

    private fun move(x: Double, y: Double, h: Double) {
        carX = x
        carY = y
        carHeading = h
        if (following) {
            cx = x
            cy = y
            turn = h
        }
        invalidate()
    }

    fun follow() {
        following = true
        if (width > 0) mpp = FOLLOW_WIDTH_M / width
        if (hasPosition) move(carX, carY, carHeading)
        onFollowChanged()
        invalidate()
    }

    /** Nhìn cả tuyến; [top] và [bottom]: phần màn hình bị che (pixel). */
    fun showRoute(top: Int, bottom: Int) {
        val r = route ?: return
        if (width == 0) return
        unfollow()
        turn = 0.0
        val all = others + r
        val xs = all.flatMap { it.route.lon.map(Flat::x) }
        val ys = all.flatMap { it.route.lat.map(Flat::y) }
        val margin = 40 * dp
        mpp = max((xs.max() - xs.min()) / (width - 2 * margin), (ys.max() - ys.min()) / (height - top - bottom - 2 * margin))
            .coerceIn(MIN_MPP, MAX_MPP)
        cx = (xs.max() + xs.min()) / 2
        cy = (ys.max() + ys.min()) / 2 + (bottom - top) / 2.0 * mpp
        invalidate()
    }

    fun showPoint(lat: Double, lon: Double) {
        unfollow()
        cx = Flat.x(lon)
        cy = Flat.y(lat)
        if (width > 0) mpp = 900.0 / width
        invalidate()
    }

    private fun unfollow() {
        if (!following) return
        following = false
        onFollowChanged()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (mpp == 0.0 && w > 0) mpp = FOLLOW_WIDTH_M / w
    }

    /** Khi bám theo, xe nằm hơi thấp để thấy đường phía trước. */
    private fun anchorY() = height * (if (following) 0.68f else 0.5f)

    override fun onDraw(c: Canvas) {
        c.drawColor(colors.land)
        if (mpp == 0.0) return
        val ax = width / 2f
        val ay = anchorY()
        ensureFrame(hypot(ax, max(ay, height - ay)) * mpp)
        frame?.let { f ->
            matrix.reset()
            matrix.postTranslate(-f.bitmap.width / 2f, -f.bitmap.height / 2f)
            matrix.postScale((f.mpp / mpp).toFloat(), (f.mpp / mpp).toFloat())
            matrix.postTranslate(((f.x - cx) / mpp).toFloat(), ((f.y - cy) / mpp).toFloat())
            matrix.postRotate(-turn.toFloat())
            matrix.postTranslate(ax, ay)
            c.drawBitmap(f.bitmap, matrix, image)
        }
        for (o in others) drawRoute(c, ax, ay, o, OTHER, OTHER_EDGE)
        route?.let { drawRoute(c, ax, ay, it, ROUTE, ROUTE_EDGE) }
        frame?.let { drawLabels(c, it) }
        data?.let { d ->
            if (mpp * dp <= LIGHT_M_PER_DP) for ((lat, lon) in d.lights) light(c, lat, lon, d.cameras)
            // Dấu chắc chắn vẽ sau để không bị dấu chưa chắc che.
            for (cam in d.cameras) if (!cam.sure) camera(c, cam)
            for (cam in d.cameras) if (cam.sure) camera(c, cam)
        }
        target?.let { (x, y) -> pin(c, x, y) }
        if (hasPosition) car(c)
    }

    private fun drawRoute(c: Canvas, ax: Float, ay: Float, r: Line, color: Int, edge: Int) {
        c.save()
        c.translate(ax, ay)
        c.rotate(-turn.toFloat())
        c.scale((1 / mpp).toFloat(), (1 / mpp).toFloat())
        c.translate((r.x - cx).toFloat(), (r.y - cy).toFloat())
        val reach = (hypot(width.toDouble(), height.toDouble()) + 12 * dp) * mpp
        val x = cx - r.x
        val y = cy - r.y
        val paths = if (mpp >= WIDE_MPP) listOf(r.wide)
            else r.parts.filter { it.x1 >= x - reach && it.x0 <= x + reach && it.y1 >= y - reach && it.y0 <= y + reach }.map { it.path }
        line.color = edge
        line.strokeWidth = (11 * dp * mpp).toFloat()
        for (p in paths) c.drawPath(p, line)
        line.color = color
        line.strokeWidth = (7.5 * dp * mpp).toFloat()
        for (p in paths) c.drawPath(p, line)
        c.restore()
    }

    private fun screen(x: Double, y: Double): Pair<Float, Float> {
        val r = -turn * PI / 180
        val dx = (x - cx) / mpp
        val dy = (y - cy) / mpp
        return (width / 2 + dx * cos(r) - dy * sin(r)).toFloat() to (anchorY() + dx * sin(r) + dy * cos(r)).toFloat()
    }

    private fun drawLabels(c: Canvas, f: MapFrame) {
        text.textSize = 12.5f * dp
        for (l in f.labels) {
            val (x, y) = screen(l.x, l.y)
            if (x < -60 * dp || y < -60 * dp || x > width + 60 * dp || y > height + 60 * dp) continue
            // Chữ chạy dọc theo đường nhưng không bao giờ lộn ngược.
            var a = ((l.angle - turn) % 360 + 360) % 360
            if (a > 90 && a < 270) a -= 180
            c.save()
            c.translate(x, y)
            c.rotate(a.toFloat())
            text.style = Paint.Style.STROKE
            text.strokeWidth = 3 * dp
            text.color = colors.halo
            c.drawText(l.text, 0f, 4.5f * dp, text)
            text.style = Paint.Style.FILL
            text.color = colors.text
            c.drawText(l.text, 0f, 4.5f * dp, text)
            c.restore()
        }
    }

    private fun camera(c: Canvas, cam: Camera) {
        if (mpp * dp > 15) return // nhìn rộng thì camera chỉ che mất đường
        val (x, y) = screen(Flat.x(cam.lon), Flat.y(cam.lat))
        if (x < 0 || y < 0 || x > width || y > height) return
        mark.dot(c, x, y, (if (mpp * dp > 5) 5f else 10f) * dp, dp,
            if (cam.isSpot) CameraMark.Kind.SPOT else if (cam.sure) CameraMark.Kind.SURE else CameraMark.Kind.MAYBE)
    }

    /** Cột đèn nhỏ ba màu; chỉ hiện khi nhìn gần. Ngã tư có cả camera thì đứng sang bên phải dấu camera cho khỏi bị che. */
    private fun light(c: Canvas, lat: Double, lon: Double, cameras: List<Camera>) {
        val at = screen(Flat.x(lon), Flat.y(lat))
        val y = at.second
        if (at.first < 0 || y < 0 || at.first > width || y > height) return
        val near = LIGHT_CLEAR_DP * dp * mpp / 111_320
        val cam = cameras.firstOrNull { abs(it.lat - lat) < near && abs(it.lon - lon) < near }
        val x = if (cam == null) at.first else screen(Flat.x(cam.lon), Flat.y(cam.lat)).first + LIGHT_CLEAR_DP * dp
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

    private fun car(c: Canvas) {
        val (x, y) = screen(carX, carY)
        c.save()
        c.translate(x, y)
        c.rotate((carHeading - turn).toFloat())
        fill.color = Color.WHITE
        c.drawCircle(0f, 0f, 17 * dp, fill)
        fill.color = ROUTE
        c.drawPath(Path().apply {
            moveTo(0f, -13 * dp); lineTo(9.5f * dp, 10 * dp); lineTo(0f, 5 * dp); lineTo(-9.5f * dp, 10 * dp); close()
        }, fill)
        c.restore()
    }

    /** Vẽ lại nền khi nhìn ra ngoài ảnh cũ hoặc mức phóng đã khác nhiều. */
    private fun ensureFrame(neededM: Double) {
        val p = painter ?: return
        val f = frame
        if (painting) return
        if (f != null) {
            val zoom = f.mpp * SHRINK / mpp
            val near = hypot(f.x - cx, f.y - cy) + neededM <= f.radiusM
            if (near && zoom in 0.7..1.4) return
        }
        val side = (neededM * 1.3 / mpp * SHRINK).toInt().coerceIn(256, 1500) * 2
        val x = cx
        val y = cy
        val imageMpp = mpp / SHRINK
        if (synchronous) {
            frame = p.paint(x, y, imageMpp, side, dp * SHRINK.toFloat(), colors)
            return
        }
        painting = true
        worker.execute {
            val done = runCatching { p.paint(x, y, imageMpp, side, dp * SHRINK.toFloat(), colors) }.getOrNull()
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
            mpp = (mpp / d.scaleFactor).coerceIn(MIN_MPP, MAX_MPP)
            invalidate()
            return true
        }
    })

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (scaler.isInProgress) return true
            if (following) {
                // Đổi điểm neo từ chỗ xe về giữa màn hình mà không làm bản đồ nhảy.
                val (x, y) = world(width / 2f, height / 2f)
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
            mpp = (mpp / 2).coerceIn(MIN_MPP, MAX_MPP)
            invalidate()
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
        val dx = (sx - width / 2f).toDouble()
        val dy = (sy - anchorY()).toDouble()
        return cx + (dx * cos(r) - dy * sin(r)) * mpp to cy + (dx * sin(r) + dy * cos(r)) * mpp
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaler.onTouchEvent(e)
        gestures.onTouchEvent(e)
        return true
    }

    fun release() {
        animator?.cancel()
        worker.shutdown()
    }

    private companion object {
        const val FOLLOW_WIDTH_M = 480.0
        const val MIN_MPP = 0.1
        const val MAX_MPP = 500.0 // đủ thấy cả miền Bắc
        const val WIDE_MPP = 10.0
        const val PART = 200
        const val SHRINK = 0.7 // ảnh nền nhỏ hơn màn hình một chút cho đỡ tốn bộ nhớ
        val ROUTE = Color.rgb(0x1A, 0x73, 0xE8)
        val ROUTE_EDGE = Color.rgb(0x0B, 0x47, 0xA1)
        const val LIGHT_M_PER_DP = 4.0
        const val LIGHT_CLEAR_DP = 18f
        val LIGHT_BOX = Color.rgb(0x26, 0x2D, 0x38)
        val LIGHTS = intArrayOf(Color.rgb(0xF4, 0x43, 0x36), Color.rgb(0xFF, 0xC1, 0x07), Color.rgb(0x4C, 0xAF, 0x50))
        val OTHER = Color.rgb(0x9A, 0xA7, 0xB8)
        val OTHER_EDGE = Color.rgb(0x5F, 0x6B, 0x7A)
        val PIN = Color.rgb(0xD9, 0x30, 0x25)
    }
}
