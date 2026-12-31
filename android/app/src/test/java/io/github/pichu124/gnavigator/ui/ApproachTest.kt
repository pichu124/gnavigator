package io.github.pichu124.gnavigator.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ApproachTest {
    @Test fun shrinksFromFirstWarning() {
        val a = Approach()
        assertEquals(1f, a.left(400), 0.001f)
        assertEquals(0.5f, a.left(200), 0.001f)
        assertEquals(0.525f, a.left(210), 0.001f) // GPS nhích
        assertEquals(0f, a.left(0), 0.001f)
    }

    @Test fun startsOverForTheNextCamera() {
        val a = Approach()
        a.left(400); a.left(20)
        assertEquals(1f, a.left(300), 0.001f)
        a.left(-1)
        assertEquals(1f, a.left(100), 0.001f)
    }
}
