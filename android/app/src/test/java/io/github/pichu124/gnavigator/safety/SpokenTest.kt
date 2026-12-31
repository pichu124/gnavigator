package io.github.pichu124.gnavigator.safety

import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenTest {
    private val north = TestWay("Đường Bắc", 0, 50, 2, 0.0 to 0.0, 0.0 to 3000.0)
    private val said = mutableListOf<String>()

    private fun drive(cams: List<Triple<Double, Double, Int>>, kmh: Int = 36, from: Double = 100.0, to: Double = 2900.0, maybe: Boolean = true): List<String> {
        said.clear()
        val e = SafetyEngine(TestRoads.data(listOf(north), cams), Vehicle.CAR) {}
        e.speak = { said.add(it.text) }
        e.speaksMaybe = maybe
        var y = from
        var t = 0L
        while (y < to) {
            e.onFix(Fix(TestRoads.lat(y), TestRoads.lon(0.0), t, kmh / 3.6, 0.0, 5.0))
            y += kmh / 3.6
            t += 1000
        }
        return said
    }

    @Test fun saysEachCameraOnceEvenWhenNotSpeeding() =
        assertEquals(listOf("Phía trước 300 mét có camera phạt nguội."), drive(listOf(Triple(0.0, 1000.0, 0))))

    @Test fun camerasAtOneCrossingAreSaidOnce() =
        assertEquals(2, drive(listOf(Triple(0.0, 1000.0, 0), Triple(5.0, 1040.0, 0), Triple(0.0, 2000.0, 0))).size)

    @Test fun speedingAddsTheLimit() =
        assertEquals(listOf("Phía trước 300 mét có camera phạt nguội. Bạn đang chạy quá tốc độ, giới hạn 50."), drive(listOf(Triple(0.0, 1000.0, 0)), kmh = 70))

    @Test fun kindsSoundDifferent() {
        assertEquals(listOf("Phía trước 300 mét có camera đo tốc độ."), drive(listOf(Triple(0.0, 1000.0, 1))))
        assertEquals(listOf("Phía trước 500 mét là chỗ hay phạt tốc độ."), drive(listOf(Triple(0.0, 1000.0, 11))))
        assertEquals(listOf("Phía trước 300 mét có thể có camera phạt nguội."), drive(listOf(Triple(0.0, 1000.0, 2))))
    }

    @Test fun doubtfulOnesCanBeSilenced() =
        assertEquals(emptyList<String>(), drive(listOf(Triple(0.0, 1000.0, 2)), maybe = false))

    @Test fun standingStillSaysNothing() =
        assertEquals(emptyList<String>(), drive(listOf(Triple(0.0, 300.0, 0)), kmh = 3, from = 100.0, to = 110.0))

    /** Có thể đang ở đường 60 hoặc 80: chỉ báo khi quá 80, và đừng nói con số chưa chắc. */
    @Test fun unsureLimitIsNotReadOut() {
        val above = TestWay("Trên cao", 2, 80, 2, 0.0 to 0.0, 0.0 to 3000.0)
        val below = TestWay("Bên dưới", 0, 60, 2, 4.0 to 0.0, 4.0 to 3000.0)
        val e = SafetyEngine(TestRoads.data(listOf(above, below), listOf(Triple(2.0, 1000.0, 0))), Vehicle.CAR) {}
        e.speak = { said.add(it.text) }
        for (i in 0..20) e.onFix(Fix(TestRoads.lat(400.0 + i * 25), TestRoads.lon(2.0), i * 1000L, 25.0, 0.0, 5.0))
        assertEquals(1, said.size)
        assertEquals("Bạn đang chạy quá tốc độ.", said[0].substringAfter("phạt nguội. "))
    }
}
