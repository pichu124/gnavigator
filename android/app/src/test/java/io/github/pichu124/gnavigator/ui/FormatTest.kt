package io.github.pichu124.gnavigator.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test fun distancesLookLikeOnTheWatch() {
        assertEquals("30 m", Format.distanceText(34))
        assertEquals("990 m", Format.distanceText(994))
        assertEquals("1,0 km", Format.distanceText(995))
        assertEquals("9,7 km", Format.distanceText(9_700))
        assertEquals("10 km", Format.distanceText(9_960))
        assertEquals("27 km", Format.distanceText(26_853))
    }

    @Test fun timesAreVietnamese() {
        assertEquals("07:05", Format.clock(425))
        assertEquals("--:--", Format.clock(-1))
        assertEquals("1 phút", Format.duration(5.0))
        assertEquals("1 giờ 5 phút", Format.duration(3_900.0))
    }

    @Test fun shortDurationFitsACard() {
        assertEquals("34 phút", Format.shortDuration(34 * 60.0))
        assertEquals("1 giờ 05", Format.shortDuration(65 * 60.0))
        assertEquals("2 giờ", Format.shortDuration(120 * 60.0))
    }

    @Test fun minutesLeftCrossMidnight() {
        assertEquals(25, Format.minutesTo(625, 600))
        assertEquals(20, Format.minutesTo(10, 1430))
        assertEquals(0, Format.minutesTo(598, 600))
    }

    @Test fun roundingAtTheEdges() {
        assertEquals("9,9 km", Format.distanceText(9_949))
        assertEquals("10 km", Format.distanceText(9_950))
        assertEquals(10, Format.minutesTo(5, 1435))
        assertEquals(0, Format.minutesTo(1435, 0))
    }
}
