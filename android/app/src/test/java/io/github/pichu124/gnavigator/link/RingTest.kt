package io.github.pichu124.gnavigator.link

import org.junit.Assert.assertEquals
import org.junit.Test

class RingTest {
    private fun g(ra: Int?) = mapOf<String, Any>("k" to "g", "m" to "O", "d" to 120) + (ra?.let { mapOf("ra" to it) } ?: emptyMap())

    /** Đồng hồ cũ luôn vẽ lối ra bên phải, nên ra hướng khác thì gửi mũi tên thường. */
    @Test fun oldWatchGetsAPlainArrowUnlessTheExitIsOnTheRight() {
        fun m(ra: Int?) = Ring.forOldWatch(g(ra)).let { assertEquals("trường lạ không gửi", null, it["ra"]); it["m"] }
        assertEquals(listOf("O", "O", "O"), listOf(m(null), m(90), m(30)))
        assertEquals(listOf("S", "S", "L", "L", "U", "U"), listOf(m(0), m(-14), m(-20), m(-110), m(-180), m(170)))
        val right = mapOf<String, Any>("k" to "g", "m" to "R", "d" to 5)
        assertEquals(right, Ring.forOldWatch(right))
    }

    /** Vào từ dưới, đi ngược chiều kim đồng hồ. Góc của Canvas: 0 bên phải, 90 ở dưới, quay âm là ngược chiều kim đồng hồ. */
    @Test fun litArcRunsCounterClockwiseToTheExit() {
        assertEquals(0f to -90f, Ring(90).let { it.exitDeg to it.sweepDeg })
        assertEquals(-90f to -180f, Ring(0).let { it.exitDeg to it.sweepDeg })
        assertEquals(-180f to -270f, Ring(-90).let { it.exitDeg to it.sweepDeg })
        assertEquals("không ghi góc: như hình cũ, ra bên phải", 0f, Ring(null).exitDeg)
        assertEquals("quay đầu: lối ra vẽ tách khỏi lối vào", -300f, Ring(-180).sweepDeg)
        assertEquals(-60f, Ring(180).sweepDeg)
    }
}
