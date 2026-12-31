package io.github.pichu124.gnavigator.update

import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
