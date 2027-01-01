package io.github.pichu124.gnavigator.link

import io.github.pichu124.gnavigator.Protocol
import java.util.Locale

/**
 * Chọn thông điệp nào thực sự gửi sang đồng hồ, theo từng loại (khoá `k`).
 *
 * - Bỏ thông điệp giống hệt cái cùng loại vừa gửi, trừ khi đã quá [keepAliveMs].
 * - Mỗi lúc chỉ một thông điệp đang gửi; trong lúc chờ, mỗi loại chỉ giữ cái mới nhất.
 * - Dẫn đường và tốc độ cùng chờ thì gộp thành một thông điệp `g`, để đường truyền chậm vẫn đủ lượt cho cả hai.
 * - Rung chia ba nhóm (rẽ, camera, tốc độ), mỗi nhóm một chỗ chờ để cái nọ không đè mất cái kia.
 * - Thứ tự ưu tiên: rung rẽ, rung camera, rung tốc độ, lệnh, dẫn đường, tốc độ và vị trí, camera quanh đây, hình tuyến, bản đồ quanh xe. Rung chờ quá lâu thì bỏ.
 *
 * Không phụ thuộc Android để kiểm thử được bằng JUnit.
 */
class Relay(
    private val send: (Map<String, Any>) -> Unit,
    private val now: () -> Long,
    private val keepAliveMs: Long = 10_000,
) {
    private data class Item(val msg: Map<String, Any>, val at: Long, val again: Boolean = false)

    private val current = HashMap<String, Map<String, Any>>() // trạng thái muốn đồng hồ có
    private val delivered = HashMap<String, Item>()
    private val pending = HashMap<String, Item>()
    private var inFlight: String? = null
    private var merged = false // thông điệp g đang gửi có kèm cả s
    private class Times(var n: Int = 0, var sum: Long = 0, var max: Long = 0)
    private val times = LinkedHashMap<String, Times>()
    @Volatile private var linkMs = 500L // một thông điệp mất chừng bao lâu để sang tới nơi
    private var positionAt = 0L // vị trí trong "s" hiện tại có từ lúc nào; nhắc lại thì vẫn là vị trí cũ
    private var passedOver = 0
    /** Đồng hồ đang mở trang khác, không phải bản đồ: bản đồ, tuyến, camera chỉ còn 1 trên 4 lượt thay vì 1 trên 2. */
    @Volatile var mapHidden = false
    /** Lớp bản đồ mà đồng hồ đang xem: đi trước các lớp khác. null: đồng hồ cũ, không báo mức nhìn. */
    @Volatile var mapFocus: Int? = null
    private var firstUntil = Long.MIN_VALUE // tới lúc này thì mảnh gần đi trước camera và tuyến, xem hello
    private var lastSendAt = Long.MIN_VALUE / 2
    private var lastStateAt = Long.MIN_VALUE / 2 // lần gửi g hoặc s gần nhất
    private val retries = HashMap<String, Int>()
    private var sending: Item? = null
    /** Từ lần chỉ dẫn gửi hỏng gần nhất đã có gì sang được chưa. Chưa thì đồng hồ mất kết nối, thử dồn dập không ích gì. */
    private var alive = false
    // Trả lời của thư viện không nói là cho tin nào. Bỏ một tin vì quá hạn thì trả lời muộn của nó có thể tới lúc đang gửi tin sau.
    private var owed = 0 // số tin đã bỏ mà trả lời có thể còn tới
    private var doubtAt: Long? = null // đang gửi dở mà đã có một trả lời, không rõ của tin nào
    private var doubtOk = false

    var offered = 0; private set
    var sent = 0; private set
    var skipped = 0; private set
    var failed = 0; private set

    @Synchronized
    fun offer(msg: Map<String, Any>) {
        val type = msg["k"] as String
        // "Hết dẫn đường" và "dừng chuyến" là hai lệnh khác nhau, không được đè lên nhau.
        // Tuyến và bản đồ quanh xe gửi thành nhiều khối, khối nào cũng phải tới.
        val kind = when (type) {
            "c" -> "c:${msg["x"]}"
            "r" -> "r:${msg["i"]}"
            "b" -> mapKind(msg["l"]) + msg["i"]
            "a" -> when (msg["p"]) { "K" -> CAMERA; "V" -> SPEED; else -> TURN }
            else -> type
        }
        offered++
        if (type == "c") {
            // Hết dẫn đường hoặc dừng chuyến: đừng nhắc lại trạng thái cũ. Chính lệnh này cũng là trạng thái,
            // lỡ mất thì keepAlive gửi lại, tới khi có dẫn đường hoặc tốc độ mới.
            current[kind] = msg
            retries.remove(kind)
            if (msg["x"] == "end") {
                forget("g")
                forgetAll("r:")
                if (pending[TURN]?.let { early(it.msg) } == true) pending.remove(TURN)
            } else {
                forget("s")
                forget("p")
                forgetAll("b")
            }
        } else if (type != "a") {
            // Tuyến mới, mảnh bản đồ mới có thể ít khối hơn cái cũ.
            if (type == "r" && msg["i"] == 0) forgetAll("r:")
            if (type == "b" && msg["i"] == 0) forgetAll(mapKind(msg["l"]))
            // Lệnh hết dẫn đường là thứ duy nhất xoá tuyến cũ trên đồng hồ; bỏ nó thì phải nhắc xoá bằng cách khác.
            // App điện thoại vừa chạy lại cũng vậy: đồng hồ có thể còn vẽ tuyến của lần chạy trước.
            if (type == "g") {
                current.remove("c:end")
                if ("g" !in current && "r:0" !in current) current["r:0"] = NO_ROUTE
                if (pending[TURN]?.let { early(it.msg) && !sameTurn(it.msg["p"], msg["m"]) } == true) pending.remove(TURN)
            }
            if (type == "s") {
                current.remove("c:stop")
                // App vừa khởi động lại giữa chuyến: đồng hồ có thể còn giữ chỉ dẫn cũ.
                if ("g" !in current && "c:end" !in current) current["c:end"] = END
                // Tin báo mất GPS vẫn mang chỗ cũ: tính là mới thì xe trên đồng hồ giật lùi.
                if (current[kind] != msg && msg["kmh"] != -1) positionAt = now()
            }
            if (current.put(kind, msg) != msg) retries.remove(kind)
        }
        val last = delivered[kind]
        if (type != "a" && type != "c" && last != null && last.msg == msg && now() - last.at < keepAliveMs) {
            skipped++
            pending.remove(kind)
            return
        }
        if (pending.put(kind, Item(msg, now())) != null) skipped++
        dispatchNext()
    }

    /** Gọi khi có trả lời cho lần gửi trước (thành công hay lỗi). */
    @Synchronized
    fun onComplete(ok: Boolean) {
        if (inFlight != null && owed > 0) {
            // Của tin đã bỏ hay của tin này? Đợi thêm một chút: có trả lời thứ hai thì nó mới là của tin này.
            owed--
            doubtAt = now()
            doubtOk = ok
            dispatchNext()
            return
        }
        if (inFlight == null) {
            owed = (owed - 1).coerceAtLeast(0) // tin đã bỏ, giờ mới trả lời
            return
        }
        finish(ok)
        dispatchNext()
    }

    private fun finish(ok: Boolean) {
        val kind = inFlight ?: return
        inFlight = null
        doubtAt = null
        if (ok) {
            val ms = now() - lastSendAt
            linkMs = (linkMs * 3 + ms) / 4
            val t = times.getOrPut(label(kind)) { Times() }
            t.n++
            t.sum += ms
            t.max = maxOf(t.max, ms)
            if (kind.startsWith(NEAR) && pending.keys.none { it.startsWith(NEAR) }) firstUntil = Long.MIN_VALUE
            linkWorks()
        } else {
            failed++
            lost(kind)
            // Báo rẽ chỉ phát một lần, mất là lỡ chỗ rẽ: gửi lại một lần. Giữ giờ cũ nên quá hạn thì vẫn bỏ.
            if (kind == TURN && TURN !in pending) sending?.takeIf { !it.again }?.let { pending[TURN] = it.copy(again = true) }
        }
    }

    /** Hết giờ đợi mà chỉ có một trả lời không rõ của tin nào: coi như tin này chưa chắc đã tới, để keepAlive gửi lại. Riêng rung thì thôi, kẻo rung hai lần. */
    private fun giveUpDoubt() {
        val kind = inFlight ?: return
        inFlight = null
        doubtAt = null
        lost(kind)
        if (doubtOk) linkWorks()
    }

    private fun lost(kind: String) {
        delivered.remove(kind) // lần sau gửi lại dù nội dung giống
        if (merged) delivered.remove("s")
        if (kind == "g") alive = false
    }

    private fun linkWorks() {
        alive = true
        retries.clear() // đường truyền còn sống: những cái đã bỏ cuộc được thử lại
    }

    /** Thông điệp này có đang là trạng thái được nhắc lại không. */
    @Synchronized
    fun isCurrent(msg: Map<String, Any>) = current[msg["k"]] == msg

    /**
     * Gọi định kỳ: nhắc lại trạng thái khi im lặng lâu, để đồng hồ biết điện thoại còn sống.
     * Lần gửi hỏng cũng được gửi lại ở đây (vài lần rồi thôi): nhiều thứ chỉ được phát một lần, và khi đứng yên
     * thì vị trí cũng vậy.
     */
    @Synchronized
    fun keepAlive() {
        for ((kind, msg) in current) {
            // Nhịp nhắc lại ở dưới tính cả s, mà s đi mỗi giây: g hỏng thì phải tự gửi lại, miễn là đường truyền còn chạy.
            if (kind == "g" && !alive) continue
            val n = retries[kind] ?: 0
            if (kind in delivered || kind in pending || n >= MAX_RETRIES) continue
            retries[kind] = n + 1
            pending[kind] = Item(msg, now())
        }
        dispatchNext()
        val msg = current["g"] ?: current["s"] ?: return
        if (now() - lastStateAt >= keepAliveMs) offer(msg)
    }

    /** Đồng hồ vừa kết nối lại: gửi lại toàn bộ trạng thái. */
    @Synchronized
    fun reset() {
        if (inFlight != null) owed++
        inFlight = null
        doubtAt = null
        pending.keys.retainAll { it in ALERTS } // rung không phải trạng thái, bỏ là mất; quá hạn thì tự bị loại
        resend()
    }

    /**
     * App trên đồng hồ vừa mở nên chưa có gì: gửi lại toàn bộ trạng thái, sau thông điệp đang gửi dở.
     * Cái nào đang chờ sẵn thì giữ nguyên chỗ: đồng hồ có thể chào nhiều lần, xếp hàng lại từ đầu mỗi lần thì
     * trên đường truyền chậm các khối cuối của bản đồ không bao giờ tới lượt.
     */
    @Synchronized
    fun resend() {
        delivered.clear()
        retries.clear()
        for ((kind, msg) in current) if (kind !in pending) pending[kind] = Item(msg, now())
        dispatchNext()
    }

    /** App đồng hồ vừa chào: như [resend], và mảnh gần đi trước camera, tuyến để trang bản đồ có hình sớm. */
    @Synchronized
    fun hello() {
        firstUntil = now() + FIRST_MS
        resend()
    }

    /** Lớp đang có người xem; trang bản đồ đóng thì không có. */
    fun watchedLayer() = mapFocus.takeIf { !mapHidden }

    /** Mảnh bản đồ của lớp này còn khối nào chưa sang không. */
    @Synchronized
    fun mapWaiting(layer: Int) = mapKind(layer).let { k -> inFlight?.startsWith(k) == true || pending.keys.any { it.startsWith(k) } }

    /** Riêng khối đầu của mảnh. */
    @Synchronized
    fun mapFirstWaiting(layer: Int) = (mapKind(layer) + 0).let { it == inFlight || it in pending }

    /** Thời gian gửi một thông điệp, trung bình vài lần gần đây. */
    fun linkMs() = linkMs

    @Synchronized
    fun resetTimes() = times.clear()

    /** Mỗi loại đã gửi được bao nhiêu lần, trung bình và lâu nhất mấy giây; để biết đường truyền thật nhanh chậm ra sao. */
    @Synchronized
    fun times(): String = times.entries.joinToString("; ") { (name, t) ->
        "$name ${t.n} lần, trung bình %.1f giây, lâu nhất %.1f".format(Locale.US, t.sum / 1000.0 / t.n, t.max / 1000.0)
    }

    private fun label(kind: String) = when {
        kind.startsWith("b") -> "bản đồ"
        kind == "g" -> if (merged) "chỉ đường kèm vị trí" else "chỉ đường"
        kind == "s" -> "vị trí"
        else -> "loại khác"
    }

    private fun forget(kind: String) {
        current.remove(kind)
        pending.remove(kind)
        delivered.remove(kind)
    }

    private fun forgetAll(prefix: String) =
        (current.keys + pending.keys + delivered.keys).filter { it.startsWith(prefix) }.forEach(::forget)

    private fun mapKind(layer: Any?) = "b$layer:"

    private fun dispatchNext() {
        if (inFlight != null) {
            val doubt = doubtAt
            when {
                // Có rung đang chờ thì không đợi nữa; trả lời kia vẫn có thể còn tới.
                doubt != null && hasAlert() -> { giveUpDoubt(); owed++ }
                // Đợi cho đủ: gửi tiếp khi tin này còn đang đi thì các tin chồng lên nhau, đường truyền chậm càng chậm.
                doubt != null && now() - doubt >= STUCK_MS -> { giveUpDoubt(); owed = 0 }
                // Có máy không gọi lại sau khi gửi; quá hạn thì coi như mất, để không kẹt mãi.
                doubt == null && now() - lastSendAt > STUCK_MS -> { owed++; finish(false) }
                else -> return
            }
        }
        dropOldAlerts()
        val kind = next() ?: return
        val item = pending.remove(kind)!!
        var msg = item.msg
        inFlight = kind
        sending = item
        lastSendAt = now()
        val speed = if (kind == "g") pending.remove("s") else null
        merged = speed != null
        if (kind == "g" || kind == "s") lastStateAt = lastSendAt
        delivered[kind] = Item(msg, lastSendAt)
        if (speed != null) {
            delivered["s"] = Item(speed.msg, lastSendAt)
            msg = speed.msg + msg // hai loại không trùng khoá nào ngoài v và k
        }
        // Vị trí này sẽ cũ bao nhiêu ms khi tới nơi, để đồng hồ đẩy xe tới đúng chỗ.
        if ("kmh" in msg) msg = msg + ("w" to (lastSendAt - positionAt + linkMs).coerceAtMost(MAX_AGE_MS).toInt())
        sent++
        send(msg)
    }

    private fun dropOldAlerts() = pending.entries.removeAll { it.key in ALERTS && now() - it.value.at > if (early(it.value.msg)) EARLY_TTL_MS else ALERT_TTL_MS }

    /** Báo sớm một chỗ rẽ (300 m, 20 giây): trễ chục giây vẫn có ích, khác với báo sát. */
    private fun early(alert: Map<String, Any>) = alert["t"] == 0

    /** Lần báo sớm [p] có còn đúng với chỉ dẫn [m] không. Đồng hồ cũ nhận vòng xuyến bằng mũi tên L, S, U. */
    private fun sameTurn(p: Any?, m: Any?) = p == m || (p == "O" && (m == "L" || m == "S" || m == "U"))

    private fun hasAlert(): Boolean {
        dropOldAlerts()
        return ALERTS.any { it in pending }
    }

    /**
     * Khi đang chạy, "g" và "s" đổi liên tục và có thể chiếm hết đường truyền; sau mỗi lần như vậy thì
     * nhường một lượt cho camera quanh đây, một khối hình tuyến ("r:0", "r:1"…) hoặc một khối bản đồ ("b0:0"…).
     * Đồng hồ không mở trang bản đồ thì sau ba lần mới nhường.
     */
    private fun next(): String? {
        // Cùng loại thì cái nào chờ lâu hơn đi trước: hai lớp bản đồ thay nhau, không lớp nào bị bỏ đói.
        // Lớp xa đổi rất thưa và ít khi cần gấp nên nhường hai lớp kia, nhưng không nhường mãi.
        // Khối đầu của lớp đang xem là đủ để màn hết trống nên đi trước camera. Tuyến thì chỉ gửi một lần, đang chờ thì không
        // chen trước nó, kể cả camera nếu đồng hồ đã có một danh sách.
        val watched = watchedLayer()?.let(::mapKind)
        val order = (if (now() < firstUntil) listOf(NEAR) else emptyList()) + when {
            pending.keys.none { it.startsWith("r:") } -> listOfNotNull(watched?.let { it + 0 }) + LOW
            "p" in delivered -> listOf("r:") + LOW
            else -> LOW
        }
        val low = order.firstNotNullOfOrNull { prefix ->
            pending.entries.filter { it.key.startsWith(prefix) }.minWithOrNull(compareBy({ yields(it.key, now() - it.value.at, watched) }, { it.value.at }, { it.key }))?.key
        }
        val high = ORDER.firstOrNull { it in pending }
        val yields = high == null || (low != null && passedOver >= (if (mapHidden) 3 else 1) && (high == "g" || high == "s"))
        if (low != null && yields) {
            passedOver = 0
            return low
        }
        if (low != null && (high == "g" || high == "s")) passedOver++ // rung không tính là lượt của g và s
        return high
    }

    /** Khối bản đồ này chờ thêm được không, để lớp đang xem (không biết thì hai lớp gần) đi trước. */
    private fun yields(kind: String, waitedMs: Long, watched: String?) = when {
        watched == null || !kind.startsWith("b") -> kind.startsWith(FAR) && waitedMs < FAR_WAIT_MS
        else -> !kind.startsWith(watched) && waitedMs < (if (kind.startsWith(FAR)) FAR_WAIT_MS else OTHER_WAIT_MS)
    }

    private companion object {
        const val TURN = "a:turn"
        const val CAMERA = "a:camera"
        const val SPEED = "a:speed"
        val ALERTS = listOf(TURN, CAMERA, SPEED)
        val ORDER = ALERTS + listOf("c:end", "c:stop", "g", "s")
        val LOW = listOf("p", "r:", "b")
        const val NEAR = "b0:"
        const val FIRST_MS = 30_000L
        const val FAR = "b2:"
        const val FAR_WAIT_MS = 120_000L
        const val OTHER_WAIT_MS = 40_000L
        const val ALERT_TTL_MS = 4_000L
        const val EARLY_TTL_MS = 12_000L
        const val STUCK_MS = 10_000L
        const val MAX_RETRIES = 5
        const val MAX_AGE_MS = 6_000L // đồng hồ chỉ đẩy xe tới 5 giây; đứng đèn đỏ lâu thì vị trí vẫn đúng
        val NO_ROUTE = mapOf<String, Any>("v" to Protocol.VERSION, "k" to "r", "id" to 0, "i" to 0, "of" to 1, "q" to emptyList<Int>())
        val END = mapOf<String, Any>("v" to Protocol.VERSION, "k" to "c", "x" to "end")
    }
}
