package io.github.pichu124.gnavigator.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedPlacesTest {
    private fun place(name: String, lat: Double) = Place(name, lat, 105.85, 0.0, false)

    @Test fun `ghi ra rồi đọc lại giống nhau`() {
        val s = SavedPlaces(home = place("Nhà\tmới\nxây", 21.0))
        s.visited(place("Bến xe", 21.1))
        val back = SavedPlaces.read(s.write())
        assertEquals("Nhà mới xây", back.home!!.name)
        assertEquals(21.0, back.home!!.lat, 0.0)
        assertNull(back.work)
        assertEquals(listOf("Bến xe"), back.recent.map { it.name })
        assertEquals(s.write(), back.write())
    }

    @Test fun `nơi mới lên đầu, không trùng, không quá 10`() {
        val s = SavedPlaces(home = place("Nhà", 20.0))
        for (i in 1..12) s.visited(place("P$i", 21.0 + i * 0.01))
        s.visited(place("P5 lần nữa", 21.05))
        s.visited(place("Ngay cạnh nhà", 20.0001))
        assertEquals(SavedPlaces.MAX_RECENT, s.recent.size)
        assertEquals("P5 lần nữa", s.recent.first().name)
        assertEquals(1, s.recent.count { it.name.startsWith("P5") })
    }

    @Test fun `dòng hỏng thì bỏ qua`() {
        val s = SavedPlaces.read("home\tx\ty\tz\nrecent\t21.0\n\nwork\t21.0\t105.8\tCơ quan")
        assertNull(s.home)
        assertEquals("Cơ quan", s.work!!.name)
    }
}
