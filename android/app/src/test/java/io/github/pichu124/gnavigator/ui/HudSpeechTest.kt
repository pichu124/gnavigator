package io.github.pichu124.gnavigator.ui

import io.github.pichu124.gnavigator.link.Hud
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HudSpeechTest {
    private val hud = Hud()

    @Test fun readsTurnSpeedAndCamera() {
        assertNull(HudSpeech.of(hud, false, false))
        hud.apply(mapOf("k" to "g", "m" to "R", "d" to 180, "n" to "Phố Huế, rồi rẽ trái"))
        hud.apply(mapOf("k" to "s", "lim" to 60, "kmh" to 40, "cam" to 200))
        assertEquals("Rẽ phải, sau 180 m, Phố Huế, rồi rẽ trái. Tốc độ 40. Giới hạn 60. Camera sau 200 m", HudSpeech.of(hud, false, false))
    }

    /** Số cũ không được đọc như số đang đúng. */
    @Test fun staleNumbersAreNotRead() {
        hud.apply(mapOf("k" to "g", "m" to "R", "d" to 180, "n" to "Phố Huế"))
        hud.apply(mapOf("k" to "s", "lim" to 60, "kmh" to 40, "cam" to 200))
        assertEquals("Đi lệch tuyến, đang tìm lại đường. Mất GPS", HudSpeech.of(hud, true, true))
    }

    @Test fun readsTheWholePhraseForARoundaboutNext() {
        hud.apply(mapOf("k" to "g", "m" to "R", "d" to 180, "n" to "Phố Huế, rồi vòng xuyến"))
        assertEquals("Rẽ phải, sau 180 m, Phố Huế, rồi vào vòng xuyến", HudSpeech.of(hud, false, false))
    }
}
