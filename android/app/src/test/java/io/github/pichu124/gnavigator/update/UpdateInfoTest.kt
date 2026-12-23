package io.github.pichu124.gnavigator.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateInfoTest {
    private val sha = "ab".repeat(32)
    private fun text(code: String = "12", sha: String = this.sha, size: String = "12600000") =
        "versionCode=$code\nversionName=0.4.1\nsha256=$sha\nsize=$size\nnote.1=Dễ dùng hơn: có nút Nhà\nnote.2=Tự cập nhật\n"

    @Test fun `đọc đủ các mục và ghi chú tiếng Việt`() {
        val i = UpdateInfo.parse(text())!!
        assertEquals(12, i.versionCode)
        assertEquals("0.4.1", i.versionName)
        assertEquals(listOf("Dễ dùng hơn: có nút Nhà", "Tự cập nhật"), i.notes)
        assertEquals("13 MB", i.sizeText)
    }

    @Test fun `tệp hỏng thì coi như không có bản mới`() {
        assertNull(UpdateInfo.parse(""))
        assertNull(UpdateInfo.parse("<html>404</html>"))
        assertNull(UpdateInfo.parse(text(code = "x")))
        assertNull(UpdateInfo.parse(text(sha = "../../etc")))
        assertNull(UpdateInfo.parse(text(size = "0")))
        assertNull(UpdateInfo.parse(text(size = "999999999999")))
    }
}
