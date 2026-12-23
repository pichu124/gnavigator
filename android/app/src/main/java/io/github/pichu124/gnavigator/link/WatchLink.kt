package io.github.pichu124.gnavigator.link

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.garmin.android.connectiq.ConnectIQ
import com.garmin.android.connectiq.IQApp
import com.garmin.android.connectiq.IQDevice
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
    @Volatile var lastError: String? = null; private set
    @Volatile var lastSentAt = 0L; private set
    @Volatile var lastMessage: Map<String, Any>? = null; private set

    private var ciq: ConnectIQ? = null
    private var device: IQDevice? = null
    private val app = IQApp(WATCH_APP_ID)
    private var ready = false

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
        if (ciq != null && !sdkState.startsWith("lỗi")) return
        val c = ConnectIQ.getInstance(context.applicationContext, ConnectIQ.IQConnectType.WIRELESS)
        ciq = c
        sdkState = "đang khởi động"
        try {
            c.initialize(context.applicationContext, false, object : ConnectIQ.ConnectIQListener {
                override fun onSdkReady() {
                    sdkState = "sẵn sàng"
                    ready = true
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
        try {
            val connected = c.connectedDevices ?: emptyList()
            val known = c.knownDevices ?: emptyList()
            val d = connected.firstOrNull() ?: known.firstOrNull()
            device?.let { old -> runCatching { c.unregisterForDeviceEvents(old) } }
            device = d
            deviceName = d?.friendlyName
            deviceState = if (d == null) "không thấy đồng hồ trong Garmin Connect" else
                runCatching { c.getDeviceStatus(d).name }.getOrDefault(d.status?.name ?: "UNKNOWN")
            if (d != null) {
                checkWatchApp(c, d)
                c.registerForDeviceEvents(d) { _, st ->
                    deviceState = st.name
                    if (st == IQDevice.IQDeviceStatus.CONNECTED) relay.reset()
                }
            }
        } catch (e: Exception) {
            lastError = "${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private fun checkWatchApp(c: ConnectIQ, d: IQDevice) {
        watchApp = "đang kiểm tra"
        try {
            c.getApplicationInfo(WATCH_APP_ID, d, object : ConnectIQ.IQApplicationInfoListener {
                override fun onApplicationInfoReceived(info: IQApp) {
                    watchApp = "đã cài (bản ${info.version()})"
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
        relay.offer(msg)
    }

    /**
     * Gửi thử một bước rẽ và một lần rung, rồi tự kết thúc sau vài giây: nếu không, bước thử sẽ được
     * nhắc lại mãi và che màn tốc độ trên đồng hồ. Dẫn đường thật đã tới thì để yên.
     */
    fun sendSample() {
        val msg = sample() + ("t" to System.currentTimeMillis().toInt())
        offer(mapOf("v" to Protocol.VERSION, "k" to "a", "p" to "R"))
        offer(msg)
        handler.postDelayed({
            if (relay.isCurrent(msg)) offer(mapOf("v" to Protocol.VERSION, "k" to "c", "x" to "end"))
        }, SAMPLE_MS)
    }

    private const val SAMPLE_MS = 10_000L

    private fun sample(): Map<String, Any> = mapOf(
        "v" to Protocol.VERSION, "k" to "g", "m" to "R", "d" to 250, "n" to "Thử kết nối",
        "e" to 7 * 60 + 30, "rm" to 1500,
    )

    private fun sendNow(msg: Map<String, Any>) {
        val c = ciq
        val d = device
        if (c == null || d == null || !ready) {
            lastError = "chưa có đồng hồ"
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
