package io.github.pichu124.gnavigator.gmaps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class GuidanceMessageTest {
    private val nb = "\u00a0"

    private fun parse(title: String, text: String, sub: String) = NavNotification.parse(
        NotificationFields(NavNotification.MAPS_PACKAGE, "navigation", true, title, text, sub)
    )!!

    @Test fun buildsTurnMessage() {
        val u = parse("250${nb}m", "Đường Thử", "11 min · 4.0${nb}km · 7:38 AM ETA")
        val msg = GuidanceMessage.build(u, Maneuver.fromIconHash("b4c26271a8972dbf"))
        assertEquals(1, msg["v"])
        assertEquals("g", msg["k"])
        assertEquals("R", msg["m"])
        assertEquals(250, msg["d"])
        assertEquals("Đường Thử", msg["n"])
        assertEquals(7 * 60 + 38, msg["e"])
        assertEquals(4000, msg["rm"])
        assertEquals(660, msg["rs"])
    }

    @Test fun usesTowardWhenNoRoadAndMinusOneWhenAtStep() {
        val u = parse("", "toward Phố Thử", "0 min · 50${nb}m · 7:40 AM ETA")
        val msg = GuidanceMessage.build(u, Maneuver.UNKNOWN)
        assertEquals("Phố Thử", msg["n"])
        assertEquals(-1, msg["d"])
        assertEquals("?", msg["m"])
    }

    @Test fun everyManeuverHasADistinctCode() {
        val codes = Maneuver.entries.map(GuidanceMessage::code)
        assertEquals(codes.size, codes.toSet().size)
        assertFalse(codes.any { it.length != 1 })
    }
}
