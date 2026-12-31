package io.github.pichu124.gnavigator.ui

import io.github.pichu124.gnavigator.ui.LabelLayout.Spot
import org.junit.Assert.assertEquals
import org.junit.Test

class LabelLayoutTest {
    private val layout = LabelLayout(pad = 4f, apart = 300f)
    private fun put(text: String, vararg spots: Spot) = layout.place(text, 100f, 12f, spots.toList())

    @Test fun secondNameOnTheSamePlaceIsDropped() {
        assertEquals(0, put("Phố Tràng Thi", Spot(200f, 200f, 0f)))
        assertEquals(-1, put("Phố Quang Trung", Spot(210f, 205f, 90f)))
    }

    @Test fun nameMovesToItsNextFreePlace() {
        put("Phố Tràng Thi", Spot(200f, 200f, 0f))
        assertEquals(1, put("Phố Quang Trung", Spot(210f, 205f, 90f), Spot(210f, 320f, 90f)))
    }

    @Test fun nameMovesAwayFromACameraMark() {
        layout.block(200f, 200f, 12f)
        assertEquals(1, put("Phố Tràng Thi", Spot(160f, 203f, 0f), Spot(300f, 200f, 0f)))
    }

    /** Hai phố chéo song song: khung vuông bao ngoài đè nhau nhưng chữ thì không. */
    @Test fun slantedNamesSideBySideBothFit() {
        assertEquals(0, put("Phố A", Spot(200f, 200f, 45f)))
        assertEquals(0, put("Phố B", Spot(230f, 200f, 45f)))
    }

    @Test fun sameNameIsNotRepeatedNearby() {
        put("Phố Tràng Thi", Spot(200f, 200f, 90f))
        assertEquals(-1, put("Phố Tràng Thi", Spot(200f, 380f, 90f)))
        assertEquals(0, put("Phố Tràng Thi", Spot(200f, 600f, 90f)))
    }

    @Test fun nameIsNotHalfHiddenBehindAPanel() {
        layout.cover(0f, 100f, 90f, 300f)
        assertEquals(1, put("Phố Tràng Thi", Spot(120f, 200f, 0f), Spot(160f, 200f, 0f)))
        assertEquals("ô rộng, tên nằm lọt hẳn bên trong", -1, put("Phố Quang Trung", Spot(45f, 200f, 90f)))
    }

    @Test fun onlyRoadsOnTheRouteMayWriteOverIt() {
        for (y in 0..600 step 10) layout.line(200f, y.toFloat(), 6f)
        assertEquals(1, put("Ngõ Tràng Tiền", Spot(200f, 200f, 0f), Spot(300f, 200f, 0f)))
        assertEquals(0, layout.place("Phố Tràng Tiền", 100f, 12f, listOf(Spot(200f, 400f, 90f)), onLine = true))
    }
}
