package io.github.pichu124.gnavigator

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.github.pichu124.gnavigator.route.SavedPlaces
import io.github.pichu124.gnavigator.safety.RoadData
import io.github.pichu124.gnavigator.safety.SignPack
import io.github.pichu124.gnavigator.update.PackSource
import io.github.pichu124.gnavigator.update.PackSync
import io.github.pichu124.gnavigator.safety.Vehicle
import java.io.File
import java.io.InputStream

/** Nạp dữ liệu đường một lần (vài giây, chạy ngầm) và nhớ loại xe đang chọn. */
object Roads {
    @Volatile var data: RoadData? = null; private set
    @Volatile var state = "chưa nạp"; private set
    private var loading = false
    private val waiting = ArrayList<Pair<(RoadData) -> Unit, () -> Unit>>()
    private val main = Handler(Looper.getMainLooper())

    /** Gọi [onReady] trên luồng chính khi dữ liệu sẵn sàng, hoặc [onFail] khi không nạp được. Chỉ gọi từ luồng chính. */
    fun load(context: Context, onFail: () -> Unit = {}, onReady: (RoadData) -> Unit = {}) {
        data?.let { return onReady(it) }
        waiting.add(onReady to onFail)
        if (loading) return
        loading = true
        state = "đang nạp"
        val app = context.applicationContext
        Thread {
            val result = runCatching { RoadData.parse(app.assets.open("roads.bin").use(::readAll)) }
            // Gói hỏng thì app vẫn phải chạy như khi chưa nạp gói.
            result.getOrNull()?.let { d ->
                synchronized(packLock) {
                    val f = packFile(app)
                    if (f.exists()) runCatching { SignPack.parse(f.readBytes()) }.onSuccess { apply(d, it) }.onFailure { packBroken = true }
                }
            }
            main.post {
                loading = false
                val d = result.getOrNull()
                if (pack == null) d?.use(null) // gói có thể vừa bị gỡ trong lúc đang nạp
                data = d
                state = if (d != null) "${d.wayCount} đoạn đường, ${d.cameras.size} camera"
                else "lỗi: ${result.exceptionOrNull()}"
                val told = waiting.toList()
                waiting.clear()
                told.forEach { (ready, fail) -> if (d != null) ready(d) else fail() }
                if (packBroken) PackSync.onPackBroken(app)
            }
        }.start()
    }

    /** Gói biển báo đang dùng; null khi chưa nạp. */
    @Volatile var pack: SignPack? = null; private set
    /** Có tệp gói trong máy mà không đọc được. */
    @Volatile var packBroken = false; private set
    /** Giữ khi thay hoặc gỡ gói, để tệp trong máy và gói đang dùng luôn là một. */
    private val packLock = Any()
    @Volatile private var packRound = 0

    private fun packFile(c: Context) = File(c.filesDir, "bien-bao.gnav")

    /** Tệp gói đang giữ trong máy; null khi không có hoặc không đọc được. Đọc tệp nên gọi ở luồng nền. */
    fun packBytes(c: Context): ByteArray? = packFile(c).takeIf { it.exists() }?.let { f -> runCatching { f.readBytes() }.getOrNull() }

    private fun apply(d: RoadData, p: SignPack?) {
        d.use(p)
        pack = p
    }

    /**
     * Nạp gói và giữ một bản trong máy. [guard]: gói tự tải về, hụt biển nhiều so với gói đang dùng thì không nhận.
     * Gỡ gói, hoặc nạp tay gói khác, trong lúc gói này còn đang nạp thì gói này bị bỏ. [onDone] nhận lời báo lỗi, null khi xong.
     * Chỉ gọi từ luồng chính.
     */
    fun importPack(context: Context, open: () -> InputStream?, guard: Boolean = false, onDone: (String?) -> Unit) {
        val app = context.applicationContext
        if (!guard) packRound++
        val mine = packRound
        load(app, onFail = { onDone("chưa mở được dữ liệu đường") }) { d ->
            Thread {
                val error = runCatching {
                    val bytes = requireNotNull(open()) { "không mở được tệp" }.use { s ->
                        val out = java.io.ByteArrayOutputStream()
                        val part = ByteArray(65_536)
                        while (true) {
                            val n = s.read(part)
                            if (n < 0) break
                            out.write(part, 0, n)
                            require(out.size() <= PACK_MAX) { "tệp quá lớn, không phải gói biển báo" } // như maps.sqlite 41 MB
                        }
                        out.toByteArray()
                    }
                    val p = SignPack.parse(bytes)
                    require(!guard || !PackSource.shrunk(pack?.signs?.size ?: 0, p.signs.size)) { "chỉ có ${p.signs.size} biển, ít hơn hẳn gói đang dùng" }
                    synchronized(packLock) {
                        check(mine == packRound) { PACK_CHANGED }
                        val part = File(app.filesDir, "bien-bao.part")
                        try {
                            part.writeBytes(bytes)
                            check(part.renameTo(packFile(app))) { "không lưu được" }
                        } finally {
                            part.delete()
                        }
                        apply(d, p)
                        packBroken = false
                    }
                }.exceptionOrNull()
                main.post { onDone(error?.let { it.message ?: it.javaClass.simpleName }) }
            }.start()
        }
    }

    fun removePack(context: Context) {
        packRound++
        synchronized(packLock) {
            packFile(context).delete()
            pack = null
            packBroken = false
            data?.use(null)
        }
    }

    /** Lời báo của [importPack] khi người dùng gỡ gói hoặc nạp gói khác lúc gói này còn đang nạp. */
    internal const val PACK_CHANGED = "gói vừa được gỡ hoặc thay"
    private const val PACK_MAX = 10_000_000

    /** Như readBytes nhưng cấp đúng cỡ ngay từ đầu, khỏi tốn gấp đôi bộ nhớ với tệp vài chục MB. */
    private fun readAll(s: InputStream): ByteArray {
        val out = ByteArray(s.available())
        var n = 0
        while (n < out.size) {
            val r = s.read(out, n, out.size - n)
            if (r < 0) break
            n += r
        }
        if (n < out.size) return out.copyOf(n)
        val extra = s.readBytes() // bình thường là rỗng
        return if (extra.isEmpty()) out else out + extra
    }

    fun vehicle(context: Context): Vehicle =
        if (prefs(context).getString("vehicle", null) == Vehicle.CAR.name) Vehicle.CAR else Vehicle.MOTORCYCLE

    fun setVehicle(context: Context, v: Vehicle) = prefs(context).edit().putString("vehicle", v.name).apply()

    // Nhà, Cơ quan và nơi vừa đi: chỉ nằm trong máy (manifest tắt sao lưu lên mạng).
    private var savedPlaces: SavedPlaces? = null

    fun places(context: Context): SavedPlaces =
        savedPlaces ?: SavedPlaces.read(prefs(context).getString("places", "")!!).also { savedPlaces = it }

    fun keepPlaces(context: Context) = prefs(context).edit().putString("places", places(context).write()).apply()

    fun clearPlaces(context: Context) {
        savedPlaces = null
        prefs(context).edit().remove("places").apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
}
