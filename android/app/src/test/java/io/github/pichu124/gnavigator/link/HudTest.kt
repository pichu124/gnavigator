package io.github.pichu124.gnavigator.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Màn hình điện thoại phải hiểu các thông điệp y như đồng hồ (watch/source/Session.mc). */
class HudTest {
    private val hud = Hud()

    @Test fun showsGuidanceUntilEnd() {
        hud.apply(mapOf("k" to "g", "m" to "L", "d" to 250, "n" to "Phố A", "e" to 425, "rm" to 1500))
        assertTrue(hud.guiding)
        assertEquals("L", hud.maneuver)
        assertEquals(250, hud.stepM)
        assertEquals("Phố A", hud.road)
        hud.apply(mapOf("k" to "c", "x" to "end"))
        assertFalse(hud.guiding)
    }

    @Test fun stopClearsSpeedButNotGuidance() {
        hud.apply(mapOf("k" to "g", "m" to "S", "d" to 100, "n" to "x"))
        hud.apply(mapOf("k" to "s", "lim" to 50, "c" to 2, "o" to true, "cam" to 200, "kmh" to 57, "rn" to "Phố B"))
        assertTrue(hud.over && hud.confirmed && hud.driving)
        assertEquals(200, hud.cameraM)
        hud.apply(mapOf("k" to "c", "x" to "stop"))
        assertFalse(hud.over || hud.driving)
        assertEquals(-1, hud.cameraM)
        assertTrue(hud.guiding)
    }

    @Test fun keepsDoubtfulCameraApart() {
        hud.apply(mapOf("k" to "s", "lim" to 50, "c" to 2, "o" to false, "cam" to -1, "cu" to 300, "kmh" to 40, "rn" to "x"))
        assertEquals(listOf(-1, 300), listOf(hud.cameraM, hud.maybeCameraM))
        hud.apply(mapOf("k" to "s", "lim" to 50, "c" to 2, "o" to false, "cam" to 200, "kmh" to 40, "rn" to "x"))
        assertEquals(listOf(200, -1), listOf(hud.cameraM, hud.maybeCameraM))
        hud.apply(mapOf("k" to "c", "x" to "stop"))
        assertEquals(-1, hud.maybeCameraM)
    }

    @Test fun tellsSpotsWithFrequentFinesFromCameras() {
        hud.apply(mapOf("k" to "s", "lim" to 50, "c" to 2, "o" to false, "cam" to -1, "cu" to 300, "cs" to true, "kmh" to 40, "rn" to "x"))
        assertTrue(hud.isSpot)
        hud.apply(mapOf("k" to "s", "lim" to 50, "c" to 2, "o" to false, "cam" to -1, "cu" to 300, "kmh" to 40, "rn" to "x"))
        assertFalse(hud.isSpot)
    }

    @Test fun survivesMissingOrWrongFields() {
        hud.apply(emptyMap()); hud.apply(mapOf("k" to "zz")); hud.apply(mapOf("k" to "g", "m" to 5, "d" to "x"))
        assertEquals(-1, hud.stepM)
        assertEquals("?", hud.maneuver)
        hud.apply(mapOf("k" to "s", "cam" to "x"))
        assertEquals(-1, hud.cameraM)
    }

    @Test fun roundaboutExitDoesNotStickToTheNextStep() {
        hud.apply(mapOf("k" to "g", "m" to "O", "d" to 250, "n" to "Phố A", "ra" to -90))
        assertEquals(-90, hud.outDeg)
        hud.apply(mapOf("k" to "g", "m" to "O", "d" to 250, "n" to "Phố B"))
        assertEquals(null, hud.outDeg)
    }
}
