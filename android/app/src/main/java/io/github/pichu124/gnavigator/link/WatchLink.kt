package io.github.pichu124.gnavigator.link

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.garmin.android.connectiq.ConnectIQ
import com.garmin.android.connectiq.IQApp
import com.garmin.android.connectiq.IQDevice
import io.github.pichu124.gnavigator.DriveService
import io.github.pichu124.gnavigator.Navigator
import io.github.pichu124.gnavigator.Protocol

/**
 * Kết nối tới app gnavigator trên đồng hồ qua Connect IQ Mobile SDK (đi qua Garmin Connect).
 * Một bản duy nhất cho cả app; dịch vụ đọc thông báo và màn hình chính dùng chung.
 */
object WatchLink {
    /** Trùng id trong watch/manifest.xml. */
    const val WATCH_APP_ID = "25c7742488654f79a60fb208e7b7a0f1"

    @Volatile var sdkState = "chưa khởi động"; private set
    @Volatile var deviceName: String? = null; private set
    @Volatile var deviceState = "-"; private set
    @Volatile var watchApp = "-"; private set
    /** Lần gọi mở app đồng hồ gần nhất được trả lời thế nào. */
    @Volatile var openReply = "chưa gọi"; private set
    @Volatile var lastError: String? = null; private set
    @Volatile var lastSentAt = 0L; private set
    @Volatile var lastMessage: Map<String, Any>? = null; private set

    /**
     * App đồng hồ có trang bản đồ tự vẽ (từ 0.4.0) chưa. Bản cũ không hiểu các mảnh bản đồ, gửi sang chỉ làm chậm tốc độ.
     * Biết nhờ lời chào của đồng hồ hoặc số bản trên Connect IQ, cái nào tới trước cũng được; nhớ lại cho lần sau.
     */
    @Volatile var drawsMap = false; private set
    /** App đồng hồ có mức nhìn rộng 5 km (từ 0.5.0) không; nó tự báo trong lời chào. */
    @Volatile var drawsFar = false; private set
    /** App đồng hồ vẽ được vòng xuyến theo góc ra (`x` trong lời chào); chưa thì gửi mũi tên thường. */
    @Volatile private var drawsRing = false
    /** Kết quả trang đo của đồng hồ gửi sang, để nằm trong phần kiểm tra và báo cáo. */
    @Volatile var speedReport: String? = null; private set
    private val watchOpen = WatchApp { SystemClock.elapsedRealtime() }
    /** Đã nghe app trên đồng hồ trong chuyến này, và nó chưa báo thoát. Chỉ nối Bluetooth thì chưa tính. */
    val appOpen get() = connected && watchOpen.open
    /** App đồng hồ vừa mở, cần mảnh bản đồ nhỏ trước; DriveService lấy rồi tự tắt. */
    @Volatile private var wantsFirstMap = false
    private var firstMapAt = Long.MIN_VALUE / 2
    /** App đồng hồ báo đã thoát mà chưa quay lại. Gọi ở luồng chính. */
    var onLeft: (() -> Unit)? = null
    private var prefs: SharedPreferences? = null
    @Volatile private var askedAt = 0L

    private var ciq: ConnectIQ? = null
    private var device: IQDevice? = null
    private val app = IQApp(WATCH_APP_ID)
    @Volatile var ready = false; private set
    private var home: Context? = null
    @Volatile private var triedAt = 0L
    @Volatile private var pickedAt = 0L
    @Volatile private var silentSince = 0L
    /** Số lần đã gọi Garmin Connect từ lúc nó thôi trả lời. */
    @Volatile var tries = 0; private set

    /**
     * Garmin Connect có cài mà gọi mãi không trả lời: thường vì máy chặn nó chạy nền.
     * Thư viện không báo lỗi trong trường hợp này, nên phải tự đếm giờ và tự gọi lại.
     */
    val silent get() = !ready && silentSince != 0L && SystemClock.elapsedRealtime() - silentSince > SILENT_MS

    val connected get() = ready && deviceState == IQDevice.IQDeviceStatus.CONNECTED.name

    val relay = Relay(send = ::sendNow, now = { SystemClock.elapsedRealtime() }, keepAliveMs = KEEP_ALIVE_MS)

    /**
     * Khi đứng yên, Google Maps không cập nhật thông báo; đồng hồ sẽ báo "Mất tín hiệu" sau 15 giây.
     * Vì vậy nhắc lại bước hiện tại (hoặc tốc độ) sau mỗi KEEP_ALIVE_MS im lặng.
     */
    const val KEEP_ALIVE_MS = 8_000L
    private val handler = Handler(Looper.getMainLooper())
    private val keepAlive = object : Runnable {
        override fun run() {
            relay.keepAlive()
            handler.postDelayed(this, 2_000)
        }
    }
    private var keepAliveStarted = false

    @Synchronized
    fun start(context: Context) {
        if (!keepAliveStarted) {
            keepAliveStarted = true
            handler.postDelayed(keepAlive, 2_000)
        }
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences("watch", Context.MODE_PRIVATE)
            if (prefs!!.getBoolean(DRAWS_MAP, false)) drawsMap = true
            drawsFar = prefs!!.getBoolean(DRAWS_FAR, false)
            drawsRing = prefs!!.getBoolean(DRAWS_RING, false)
            speedReport = prefs!!.getString(SPEED_REPORT, null)
        }
        home = context.applicationContext
        val now = SystemClock.elapsedRealtime()
        when {
            ready && device != null -> askWatchApp() // đồng hồ có thể vừa được cập nhật
            ready -> if (now - pickedAt >= RETRY_MS) pickDevice() // Garmin Connect vừa chạy, có thể chưa kịp nạp danh sách
            triedAt == 0L || now - triedAt >= RETRY_MS -> connect(context.applicationContext, now)
        }
    }

    /** Người dùng bấm "Tìm lại", hoặc vừa mở Garmin Connect rồi quay lại: thử ngay, không đợi tới lượt. */
    @Synchronized
    fun findAgain(context: Context) {
        if (ready) pickDevice() else {
            triedAt = 0L
            start(context)
        }
    }

    private fun connect(context: Context, now: Long) {
        ciq?.let { old -> runCatching { old.shutdown(context) } }
        triedAt = now
        tries++
        if (silentSince == 0L) silentSince = now
        val c = ConnectIQ.getInstance(context, ConnectIQ.IQConnectType.WIRELESS)
        ciq = c
        sdkState = "đang khởi động"
        try {
            c.initialize(context, false, object : ConnectIQ.ConnectIQListener {
                override fun onSdkReady() {
                    sdkState = "sẵn sàng"
                    ready = true
                    silentSince = 0L
                    tries = 0
                    pickDevice()
                }

                override fun onInitializeError(err: ConnectIQ.IQSdkErrorStatus) {
                    sdkState = "lỗi: ${err.name}"
                    ready = false
                    ciq = null
                }

                override fun onSdkShutDown() {
                    sdkState = "đã tắt"
                    ready = false
                    if (silentSince == 0L) silentSince = SystemClock.elapsedRealtime()
                }
            })
        } catch (e: Throwable) {
            sdkState = "lỗi: ${e.javaClass.simpleName}"
            lastError = e.message
            ciq = null
        }
    }

    /** Tìm lại đồng hồ (ví dụ sau khi bật Bluetooth). */
    @Synchronized
    fun pickDevice() {
        val c = ciq ?: return
        if (!ready) return
        pickedAt = SystemClock.elapsedRealtime()
        try {
            val connected = c.connectedDevices ?: emptyList()
            val known = c.knownDevices ?: emptyList()
            val d = connected.firstOrNull() ?: known.firstOrNull()
            device?.let { old ->
                runCatching { c.unregisterForDeviceEvents(old) }
                runCatching { c.unregisterForApplicationEvents(old, app) }
            }
            device = d
            deviceName = d?.friendlyName
            deviceState = if (d == null) "không thấy đồng hồ trong Garmin Connect" else
                runCatching { c.getDeviceStatus(d).name }.getOrDefault(d.status?.name ?: "UNKNOWN")
            if (d != null) {
                checkWatchApp(c, d)
                c.registerForDeviceEvents(d) { _, st ->
                    deviceState = st.name
                    if (st == IQDevice.IQDeviceStatus.CONNECTED) {
                        relay.reset()
                        askWatchApp()
                        askToOpen()
                    }
                }
                // App đồng hồ (từ 0.4.0) chào khi vừa mở: gửi lại từ đầu, vì những gì gửi lúc nó chưa mở có thể đã mất.
                c.registerForAppEvents(d, app) { _, _, data, _ -> (data?.firstOrNull() as? Map<*, *>)?.let(::onWatch) }
                askToOpen()
            }
        } catch (e: Exception) {
            lastError = "${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private fun onWatch(msg: Map<*, *>) {
        fun number(key: String) = (msg[key] as? Number)?.toInt()
        when (msg["k"]) {
            "hi" -> {
                canDrawMap()
                canDrawFar((number("l") ?: 2) >= 3)
                canDrawRing((number("x") ?: 0) >= 1)
                number("m")?.let { relay.mapHidden = it == 0 }
                relay.mapFocus = number("z")?.let(NearbyMap::layerFor)
                // Đang mở mà chào lại là vì còn thiếu bản đồ: lại cắt mảnh nhỏ thì chỉ làm chậm mảnh đủ.
                val now = SystemClock.elapsedRealtime()
                if (!watchOpen.open && now - firstMapAt >= FIRST_MAP_EVERY_MS) {
                    firstMapAt = now
                    wantsFirstMap = true
                    relay.hello()
                } else relay.resend()
            }
            "pg" -> {
                relay.mapHidden = number("m") == 0
                relay.mapFocus = number("z")?.let(NearbyMap::layerFor)
            }
            "bye" -> {
                watchOpen.bye()
                handler.postDelayed({ if (watchOpen.leftForGood()) onLeft?.invoke() }, WatchApp.LEFT_MS)
                rememberOpen()
                return
            }
            "try" -> number("i")?.let(::answerTest)
            "tr" -> (msg["x"] as? String)?.let {
                speedReport = it.take(300)
                prefs?.edit()?.putString(SPEED_REPORT, speedReport)?.apply()
            }
            else -> return
        }
        watchOpen.heard()
        rememberOpen()
    }

    /**
     * Trang đo của đồng hồ. Gửi thẳng, không qua [relay], để đo đúng một tin; vì vậy đang đi thì thôi.
     */
    private fun answerTest(i: Int) {
        val c = ciq ?: return
        val d = device ?: return
        if (!ready || Navigator.active || DriveService.running || hud.guiding) return
        handler.post {
            runCatching { c.sendMessage(d, app, HashMap(speedTest.reply(i))) { _, _, _ -> } }.onFailure { lastError = it.message }
        }
    }

    private val speedTest = SpeedTest()

    fun takeFirstMap() = wantsFirstMap.also { wantsFirstMap = false }

    /** Bắt đầu một chuyến thật: gọi app trên đồng hồ mở, một lần. Đồng hồ hiện câu hỏi, người đeo bấm mới mở. */
    fun tripStarted() {
        watchOpen.tripStarted()
        askToOpen()
    }

    /** Cảnh báo chạy tiếp sau khi máy đóng app. [guided]: đang giữa một chuyến có chỉ đường, đã gọi mở từ đầu chuyến rồi. */
    fun tripResumed(guided: Boolean) = watchOpen.tripResumed(prefs?.getBoolean(OPEN, false) == true, guided)

    fun tripEnded() = watchOpen.tripEnded()

    private fun rememberOpen() {
        prefs?.edit()?.putBoolean(OPEN, watchOpen.open)?.apply()
    }

    private fun askToOpen() {
        val c = ciq ?: return
        val d = device ?: return
        if (!connected || !watchOpen.shouldAsk()) return
        try {
            c.openApplication(d, app) { _, _, st ->
                openReply = st.name
                if (st == ConnectIQ.IQOpenApplicationStatus.APP_IS_ALREADY_RUNNING) {
                    watchOpen.heard()
                    rememberOpen()
                }
            }
        } catch (e: Exception) {
            openReply = e.javaClass.simpleName
        }
    }

    private fun canDrawRing(can: Boolean) {
        if (drawsRing == can) return
        drawsRing = can
        prefs?.edit()?.putBoolean(DRAWS_RING, can)?.apply()
    }

    private fun canDrawMap() {
        if (drawsMap) return
        drawsMap = true
        prefs?.edit()?.putBoolean(DRAWS_MAP, true)?.apply()
    }

    private fun canDrawFar(can: Boolean) {
        if (drawsFar == can) return
        drawsFar = can
        prefs?.edit()?.putBoolean(DRAWS_FAR, can)?.apply()
    }

    /** Hàm start được gọi theo từng thông báo của Google Maps, nên đừng hỏi dày. */
    private fun askWatchApp() {
        val c = ciq ?: return
        val d = device ?: return
        if (!ready || drawsMap || SystemClock.elapsedRealtime() - askedAt < ASK_EVERY_MS) return
        checkWatchApp(c, d)
    }

    private fun checkWatchApp(c: ConnectIQ, d: IQDevice) {
        askedAt = SystemClock.elapsedRealtime()
        if (watchApp == "-") watchApp = "đang kiểm tra"
        try {
            c.getApplicationInfo(WATCH_APP_ID, d, object : ConnectIQ.IQApplicationInfoListener {
                override fun onApplicationInfoReceived(info: IQApp) {
                    watchApp = "đã cài (bản ${info.version()})"
                    if (info.version() >= FIRST_WITH_MAP) canDrawMap()
                }

                override fun onApplicationNotInstalled(id: String) {
                    watchApp = "chưa cài"
                }
            })
        } catch (e: Exception) {
            watchApp = "không kiểm tra được: ${e.javaClass.simpleName}"
        }
    }

    /** Trạng thái để màn hình điện thoại hiện giống đồng hồ. */
    val hud = Hud()

    fun offer(msg: Map<String, Any>) {
        hud.apply(msg)
        relay.offer(if (drawsRing) msg else Ring.forOldWatch(msg))
    }

    /**
     * Gửi thử một bước rẽ và một lần rung, rồi tự kết thúc sau vài giây: nếu không, bước thử sẽ được
     * nhắc lại mãi và che màn tốc độ trên đồng hồ. Đang dẫn đường thật thì chỉ thử rung, vì bước thử sẽ xoá chỉ dẫn.
     * Trả về: có gửi bước rẽ thử không.
     */
    fun sendSample(): Boolean {
        val guidingForReal = Navigator.active || (hud.guiding && lastSample?.let(relay::isCurrent) != true)
        offer(mapOf("v" to Protocol.VERSION, "k" to "a", "p" to "R"))
        if (guidingForReal) return false
        val msg = sample() + ("t" to System.currentTimeMillis().toInt())
        lastSample = msg
        offer(msg)
        handler.postDelayed({
            if (relay.isCurrent(msg)) offer(mapOf("v" to Protocol.VERSION, "k" to "c", "x" to "end"))
        }, SAMPLE_MS)
        return true
    }

    private var lastSample: Map<String, Any>? = null

    private const val RETRY_MS = 15_000L
    private const val SILENT_MS = 4_000L
    private const val SAMPLE_MS = 10_000L
    private const val ASK_EVERY_MS = 10 * 60_000L
    private const val DRAWS_MAP = "draws_map"
    private const val DRAWS_FAR = "draws_far"
    private const val DRAWS_RING = "draws_ring"
    private const val OPEN = "open"
    private const val SPEED_REPORT = "speed_report"
    private const val FIRST_MAP_EVERY_MS = 60_000L
    private const val FIRST_WITH_MAP = 4 // Connect IQ đếm số lần tải lên: 0.3.0 là bản 3

    private fun sample(): Map<String, Any> = mapOf(
        "v" to Protocol.VERSION, "k" to "g", "m" to "R", "d" to 250, "n" to "Thử kết nối",
        "e" to 7 * 60 + 30, "rm" to 1500,
    )

    private fun sendNow(msg: Map<String, Any>) {
        val c = ciq
        val d = device
        if (c == null || d == null || !ready) {
            lastError = "chưa có đồng hồ"
            home?.let { handler.post { start(it) } }
            relay.onComplete(false)
            return
        }
        lastMessage = msg
        lastSentAt = System.currentTimeMillis()
        try {
            c.sendMessage(d, app, HashMap(msg)) { _, _, st ->
                val ok = st == ConnectIQ.IQMessageStatus.SUCCESS
                lastError = if (ok) null else st.name
                relay.onComplete(ok)
            }
        } catch (e: Exception) {
            lastError = "${e.javaClass.simpleName}: ${e.message}"
            relay.onComplete(false)
        }
    }
}
