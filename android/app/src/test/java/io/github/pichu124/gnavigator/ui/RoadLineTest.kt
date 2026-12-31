package io.github.pichu124.gnavigator.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoadLineTest {
    private val wide = { s: String -> s.length * 11f }
    private val cut = { s: String, room: Float -> s.take((room / 11).toInt() - 1) + "…" }
    private fun lines(road: String, room: Float) = RoadLine.lines(road, room, wide, cut)

    @Test fun shortNameStaysOnOneLine() {
        assertEquals(listOf("Phố Huế, rồi rẽ trái"), lines("Phố Huế, rồi rẽ trái", 273f))
        assertEquals(listOf("Phố Huế"), lines("Phố Huế", 221f))
    }

    /** Tên dài mấy thì phần báo trước cũng phải còn nguyên. */
    @Test fun nextTurnIsNeverCut() {
        for (name in listOf("Đường Nguyễn Chí Thanh", "Phố Trần Hưng Đạo", "Ngách 23 Ngõ 445 Đường Lạc Long Quân kéo dài", "Phố A, rồi B"))
            for (then in listOf("rẽ trái", "rẽ phải", "quay đầu", "vào vòng xuyến", "tới nơi")) for (room in listOf(221f, 273f)) {
                val l = lines("$name, rồi $then", room)
                assertTrue("$l", l.last().endsWith("rồi $then"))
                assertTrue("$l", l.size <= 2 && l.all { wide(it) <= room })
            }
        assertEquals(listOf("Đường Nguyễn Chí Th…", "rồi rẽ trái"), lines("Đường Nguyễn Chí Thanh, rồi rẽ trái", 221f))
    }

    @Test fun roadWithoutName() = assertEquals(listOf("Rồi rẽ trái"), lines(", rồi rẽ trái", 221f))
    @Test fun longNameAloneIsCut() = assertEquals(listOf("Ngách 23 Ngõ 445 Đư…"), lines("Ngách 23 Ngõ 445 Đường Lạc Long Quân", 221f))
}
