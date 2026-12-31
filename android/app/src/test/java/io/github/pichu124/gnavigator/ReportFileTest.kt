package io.github.pichu124.gnavigator

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReportFileTest {
    @get:Rule val dir = TemporaryFolder()
    private val file get() = File(dir.root, "bao.tsv")

    @Test fun `ghi thêm và giữ các chỗ mới nhất`() {
        val f = ReportFile(file, max = 3)
        for (i in 1..5) f.add("chỗ $i")
        assertEquals(listOf("chỗ 3", "chỗ 4", "chỗ 5"), f.lines())
        assertEquals("mở lại vẫn còn", f.lines(), ReportFile(file, max = 3).lines())
        assertEquals("không để lại tệp tạm", listOf("bao.tsv"), dir.root.list()!!.toList())
        f.clear()
        assertEquals(emptyList<String>(), f.lines())
        f.add("mới")
        assertEquals(listOf("mới"), ReportFile(file, max = 3).lines())
    }

    @Test fun `ghi hỏng giữa chừng thì các chỗ cũ còn nguyên`() {
        ReportFile(file, 500).add("cũ")
        val full = ReportFile(file, 500) { f, text -> f.writeText(text.take(1)); throw IOException("hết chỗ") }
        assertThrows(IOException::class.java) { full.add("mới") }
        assertEquals(listOf("cũ"), full.lines())
        assertEquals(listOf("cũ"), ReportFile(file, 500).lines())
        assertEquals(listOf("bao.tsv"), dir.root.list()!!.toList())
    }

    @Test fun `tệp đang có mà đọc không được thì không ghi đè`() {
        file.mkdir()
        assertThrows(IOException::class.java) { ReportFile(file, 500).add("mới") }
        assertEquals(true, file.isDirectory)
        assertEquals(emptyList<String>(), ReportFile(file, 500).lines())
    }
}
