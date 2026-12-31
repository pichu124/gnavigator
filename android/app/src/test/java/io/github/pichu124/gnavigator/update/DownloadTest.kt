package io.github.pichu124.gnavigator.update

import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DownloadTest {
    private val part = File.createTempFile("apk", null).apply { deleteOnExit() }

    private fun info(code: Int, apk: String) = "versionCode=$code\nversionName=0.$code\nsize=${apk.toByteArray().size}\nsha256=" +
        MessageDigest.getInstance("SHA-256").digest(apk.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Mỗi lần hỏi một tệp thì lấy nội dung kế tiếp, hết thì giữ cái cuối. */
    private fun server(infos: List<String>, apks: List<String>): Download {
        var i = 0
        var a = 0
        return Download({ name ->
            (if (name == Download.INFO) infos[minOf(i++, infos.size - 1)] else apks[minOf(a++, apks.size - 1)]).byteInputStream()
        }, pause = {})
    }

    @Test fun `tải bản đang có trên mạng, không theo thông tin đã nhớ`() {
        val got = server(listOf(info(29, "mới")), listOf("mới")).run(part, 27) {}
        assertEquals(29, got!!.first.versionCode)
        assertEquals("mới", part.readText())
    }

    @Test fun `bản phát hành bị thay giữa chừng thì đọc lại rồi tải lại`() {
        val got = server(listOf(info(28, "cũ cũ cũ"), info(29, "mới")), listOf("mới")).run(part, 27) {}
        assertEquals(29, got!!.first.versionCode)
    }

    @Test fun `vẫn không khớp thì báo lỗi, không nhận tệp`() {
        assertThrows(IllegalStateException::class.java) { server(listOf(info(29, "mới")), listOf("lạ!")).run(part, 27) {} }
    }

    @Test fun `đang dùng bản mới nhất thì không tải`() = assertNull(server(listOf(info(29, "mới")), listOf()).run(part, 29) {})
}
