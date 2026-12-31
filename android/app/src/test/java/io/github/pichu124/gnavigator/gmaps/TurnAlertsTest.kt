package io.github.pichu124.gnavigator.gmaps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TurnAlertsTest {
    private val alerts = TurnAlerts()
    private fun step(m: String, d: Int, n: String = "Phố Thử") = alerts.onGuidance(mapOf("m" to m, "d" to d, "n" to n))?.get("p")

    @Test fun alertsBeforeAndAtTurnOnce() {
        val got = listOf(700, 310, 300, 250, 100, 50, 30, -1).map { step("R", it) }
        assertEquals(listOf(null, null, "R", null, null, "R", null, null), got)
    }

    @Test fun fasterMeansEarlier() {
        fun at(kmh: Double) = listOf(700, 550, 440, 300, 110, 90, 50).filter { d ->
            alerts.onGuidance(mapOf("m" to "R", "d" to d, "n" to "Lối ra $kmh"), kmh / 3.6) != null
        }
        assertEquals("trong phố như cũ", listOf(300, 50), at(40.0))
        assertEquals("đường lớn: 20 giây, rồi 4 giây trước chỗ rẽ", listOf(440, 90), at(80.0))
        assertEquals("cao tốc", listOf(550, 110), at(100.0))
    }

    @Test fun nextStepWithSameNameAlertsAgain() {
        step("L", 40)
        assertEquals("L", step("L", 200))
    }

    @Test fun closeStepOnlyAlertsAtTurn() {
        assertEquals("L", step("L", 30))
        assertNull(step("L", 10))
    }

    @Test fun straightIsSilentAndDestinationAlertsOnArrival() {
        assertNull(step("S", 20))
        assertNull(step("D", 200))
        assertEquals("D", step("D", 40))
    }
}
