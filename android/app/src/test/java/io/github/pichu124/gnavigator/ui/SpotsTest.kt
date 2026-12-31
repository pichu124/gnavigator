package io.github.pichu124.gnavigator.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs

class SpotsTest {
    private val r = Random(5)
    private val lat = DoubleArray(3_000) { 20.9 + r.nextDouble() * 0.2 }
    private val lon = DoubleArray(3_000) { 105.7 + r.nextDouble() * 0.2 }
    private val spots = Spots(lat.size, { lat[it] }, { lon[it] })

    @Test fun findsExactlyTheOnesInReach() {
        val cx = Flat.x(105.8)
        val cy = Flat.y(21.0)
        val want = lat.indices.filter { abs(Flat.x(lon[it]) - cx) < 800 && abs(Flat.y(lat[it]) - cy) < 800 }
        val got = ArrayList<Int>()
        spots.near(cx, cy, 800.0) { got.add(it) }
        assertTrue(want.isNotEmpty())
        assertEquals(want, got)
        assertEquals(want.first(), spots.first(cx, cy, 800.0))
        assertEquals(-1, spots.first(0.0 + 1e7, cy, 800.0))
    }
}
