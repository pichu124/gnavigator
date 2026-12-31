package io.github.pichu124.gnavigator.update

import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PackSourceTest {
    private fun answer(status: Int, body: ByteArray = ByteArray(0)) =
        PackSource { _, _ -> PackSource.Answer(status, "\"moi\"") { body.inputStream() } }.fetch("ma", null)

    @Test fun `có bản mới thì lấy cả tệp và dấu của nó`() {
        var asked: Pair<String, String?>? = null
        val r = PackSource { t, s -> asked = t to s; PackSource.Answer(200, "\"moi\"") { byteArrayOf(1, 2).inputStream() } }.fetch("ma", "\"cu\"")
        assertEquals("ma" to "\"cu\"", asked)
        r as PackSource.Result.New
        assertArrayEquals(byteArrayOf(1, 2), r.bytes)
        assertEquals("\"moi\"", r.tag)
    }

    @Test fun `chưa có gì mới`() = assertSame(PackSource.Result.Same, answer(304))

    @Test fun `mã hỏng thì nói phải làm gì, lỗi tạm thời thì để thử lại`() {
        fun failed(status: Int) = answer(status) as PackSource.Result.Failed
        assertTrue(failed(401).tokenBad)
        assertTrue(failed(404).tokenBad)
        assertFalse(failed(403).tokenBad)
        assertFalse(failed(302).tokenBad)
        assertFalse(failed(500).tokenBad)
        val offline = PackSource { _, _ -> throw IOException() }.fetch("ma", null) as PackSource.Result.Failed
        assertFalse(offline.tokenBad)
    }

    @Test fun `tệp quá lớn thì không nhận`() = assertTrue(answer(200, ByteArray(10_000_001)) is PackSource.Result.Failed)

    @Test fun `gói hụt nhiều biển thì không tự thay`() {
        assertTrue(PackSource.shrunk(26_000, 15_000))
        assertFalse(PackSource.shrunk(26_000, 25_000))
        assertFalse(PackSource.shrunk(0, 10))
    }

    @Test fun `bị từ chối vì thiếu quyền thì phải đổi mã, vì hỏi nhiều quá thì không`() {
        fun failed(busy: Boolean) = PackSource { _, _ -> PackSource.Answer(403, null, busy) { byteArrayOf().inputStream() } }.fetch("ma", null) as PackSource.Result.Failed
        assertTrue(failed(busy = false).tokenBad)
        assertFalse(failed(busy = true).tokenBad)
    }

    @Test fun `mã chỉ gửi tới máy chủ của GitHub`() {
        val u = java.net.URL(PackSource.FILE)
        assertEquals("https" to "api.github.com", u.protocol to u.host)
    }

    @Test fun `mất mạng không tính là đã kiểm tra, nhưng không gọi dồn`() {
        val min = 60_000L
        val now = 1_000_000 * min
        fun due(answeredAgo: Long, triedAgo: Long) = PackSource.due(now, now - answeredAgo * min, now - triedAgo * min)
        assertTrue("chưa hỏi lần nào", PackSource.due(now, 0, 0))
        assertFalse("vừa hỏi xong", due(60, 60))
        assertTrue("đã nửa ngày", due(12 * 60 + 1, 12 * 60 + 1))
        assertFalse("vừa hỏng", due(24 * 60, 5))
        assertTrue("hỏng một lúc rồi", due(24 * 60, 16))
        assertTrue("đồng hồ máy bị vặn lùi", due(-60, -60))
    }

    @Test fun `dấu của gói chỉ dùng khi máy đang giữ đúng gói đó`() {
        val pack = byteArrayOf(1, 2, 3)
        val sha = PackSource.sha(pack)
        assertEquals("dau", PackSource.seen("dau", sha, pack) { true })
        assertNull("đã nạp tay gói khác", PackSource.seen("dau", sha, byteArrayOf(9)) { true })
        assertNull("tệp không còn", PackSource.seen("dau", sha, null) { true })
        assertNull("tệp đúng nhưng bản app này không đọc được", PackSource.seen("dau", sha, pack) { false })
        assertNull("bản cũ chưa ghi lại gói nào", PackSource.seen("dau", null, pack) { true })
    }
}
