package io.github.pichu124.gnavigator.link

import io.github.pichu124.gnavigator.Protocol
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom

/**
 * Đo xem đồng hồ tự tải dữ liệu từ điện thoại có nhanh hơn nhận tin nhắn không (trang đo của app đồng hồ).
 *
 * Mở một máy chủ nhỏ chỉ nghe trên chính điện thoại này (127.0.0.1), địa chỉ có mã ngẫu nhiên, chỉ trả về các con số bịa,
 * và tự đóng khi [IDLE_MS] không ai hỏi.
 */
class SpeedTest(private val idleMs: Int = IDLE_MS) {
    private var server: ServerSocket? = null
    private var code = ""

    /** Trả lời một tin `try` của đồng hồ: `i` = 0 xin địa chỉ, từ 1 xin một khối bằng tin nhắn. */
    fun reply(i: Int): Map<String, Any> {
        val head = mapOf<String, Any>("v" to Protocol.VERSION, "k" to "t", "i" to i)
        return if (i == 0) head + ("u" to open()) else head + ("q" to BLOCK)
    }

    @Synchronized
    fun open(): String {
        val s = server?.takeIf { !it.isClosed } ?: ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).also {
            it.soTimeout = idleMs
            code = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { b -> "%02x".format(b) }
            server = it
            val path = "/$code"
            Thread({ serve(it, path) }, "speed-test").apply { isDaemon = true }.start()
        }
        return "http://127.0.0.1:${s.localPort}/$code"
    }

    @Synchronized
    fun close() {
        runCatching { server?.close() }
        server = null
    }

    private fun serve(s: ServerSocket, path: String) {
        s.use {
            // Hết giờ chờ hoặc bị đóng thì accept ném lỗi: thôi nghe.
            while (true) {
                val c = runCatching { it.accept() }.getOrNull() ?: break
                runCatching { c.use { answer(it, path) } }
            }
        }
    }

    private fun answer(c: Socket, path: String) {
        c.soTimeout = 3_000
        val input = c.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val line = StringBuilder()
        // Chỉ cần dòng đầu, nhưng phải đọc hết phần đầu: đóng khi còn chữ chưa đọc thì bên kia có thể mất câu trả lời.
        var first = ""
        var total = 0
        while (total++ < MAX_HEAD) {
            val ch = input.read()
            if (ch < 0) break
            if (ch == '\n'.code) {
                val text = line.trim().toString()
                if (text.isEmpty()) break
                if (first.isEmpty()) first = text
                line.clear()
            } else line.append(ch.toChar())
        }
        val words = first.split(' ')
        val ok = words.size >= 2 && words[0] == "GET" && words[1].substringBefore('?') == path
        val body = if (ok) """{"q":[${BLOCK.joinToString(",")}]}""" else "{}"
        c.getOutputStream().run {
            write(("HTTP/1.1 ${if (ok) "200 OK" else "404 Not Found"}\r\nContent-Type: application/json\r\n" +
                "Content-Length: ${body.length}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n$body").toByteArray())
            flush()
        }
    }

    companion object {
        const val IDLE_MS = 60_000
        private const val MAX_HEAD = 16_384
        /** Bằng một khối bản đồ thật: 120 số cỡ 30 bit. */
        val BLOCK = List(120) { 0x20000000 or ((it * 7919 and 0x1FFF) shl 13) or (it * 104729 and 0x1FFF) }
    }
}
