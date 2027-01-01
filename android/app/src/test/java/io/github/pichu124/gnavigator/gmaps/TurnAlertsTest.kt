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

    /** Đồng hồ tự rung mốc sát, nên phải biết lần nào là báo sớm. */
    @Test fun saysWhetherItIsTheEarlyOrTheCloseOne() {
        fun t(m: String, d: Int) = alerts.onGuidance(mapOf("m" to m, "d" to d, "n" to "Phố Thử"))?.get("t")
        assertEquals(listOf(0, 1), listOf(t("R", 290), t("R", 45)))
        assertEquals(1, t("D", 30))
    }

    /** Hai ngõ không tên sát nhau, cùng rẽ trái: qua chỗ đầu thì số mét chỉ nhảy lên vài chục. */
    @Test fun secondOfTwoCloseIdenticalTurnsIsAlerted() {
        for (gap in listOf(45, 60, 90)) {
            alerts.reset()
            assertEquals("L", step("L", 30))
            assertNull(step("L", 5))
            assertEquals("cách $gap m", "L", step("L", gap))
        }
    }

    @Test fun noisyGpsWhileWaitingAtTheTurnIsSilent() {
        step("L", 200); step("L", 45)
        for (d in listOf(20, 5, 30, 0, 38, 12, 45, 20, 50, 8, 40, 3)) assertNull("$d", step("L", d))
    }

    private fun numbered(st: Int, d: Int) = alerts.onGuidance(mapOf("m" to "L", "d" to d, "n" to "đường nhỏ", "st" to st))

    /** Tuyến tự tính biết rõ từng chỗ rẽ, nên sát nhau mấy cũng báo đủ, dù số mét không hề nhảy lên. */
    @Test fun numberedStepsAreToldApartAtAnyDistance() {
        for (gap in listOf(10, 20, 40)) {
            alerts.reset()
            assertEquals(1, numbered(gap, 30)?.get("t"))
            assertNull(numbered(gap, 20))
            val second = numbered(gap + 1, gap)
            assertEquals("cách $gap m", 1, second?.get("t"))
            assertEquals("rung mang số của chỗ rẽ", gap + 1, second?.get("st"))
        }
    }

    @Test fun flippingBackToANumberedStepIsSilent() {
        numbered(1, 30); numbered(2, 30)
        assertNull(numbered(1, 20)); assertNull(numbered(2, 30))
    }

    /** Google Maps không đánh số: tự đánh, mỗi chỗ rẽ một số, GPS nhiễu không đổi số. */
    @Test fun stepsWithoutNumbersGetOne() {
        fun number(m: String, d: Int): Int { step(m, d); return alerts.number }
        val first = number("L", 200)
        assertEquals(first, number("L", 20))
        val next = number("R", 300)
        assert(next != first)
        assertEquals("nhảy về chỗ cũ", first, number("L", 15))
        val a = alerts.onGuidance(mapOf("m" to "U", "d" to 30, "n" to "Phố Thử"))
        assertEquals(alerts.number, a?.get("st"))
    }

    /** Đèn đỏ, chỗ rẽ sau cách 60 m, GPS nhiễu: Google Maps nhảy sang bước sau rồi quay lại nhiều lần. */
    @Test fun stoppedAtALightWithAnotherTurnCloseByBuzzesOnce() {
        val t = TurnAlerts()
        fun g(m: String, n: String, d: Int) = mapOf<String, Any>("k" to "g", "m" to m, "n" to n, "d" to d)
        t.onGuidance(g("R", "A", 40), 8.0)
        val number = t.number
        val extra = ArrayList<Any?>()
        repeat(6) {
            t.onGuidance(g("L", "B", 50), 0.0, stopped = true)?.let { a -> extra.add(a["p"]) }
            t.onGuidance(g("R", "A", 10), 0.0, stopped = true)?.let { a -> extra.add(a["p"]) }
            org.junit.Assert.assertEquals(number, t.number)
        }
        assertEquals(emptyList<Any?>(), extra)
        // Đang chạy mà gặp lại đúng kiểu, đúng tên thì là chỗ mới.
        t.onGuidance(g("L", "B", 20), 8.0)
        org.junit.Assert.assertNotNull(t.onGuidance(g("R", "A", 40), 8.0))
    }

    /** Hai chỗ rẽ phải không tên cách 30 m: số mét chỉ tăng vài chục, nhưng xe đã quay phải nên biết là chỗ thứ hai. */
    @Test fun afterTurningTheSameStepAgainIsTheNextTurn() {
        fun at(d: Int, h: Double) = alerts.onGuidance(mapOf("m" to "R", "d" to d, "n" to ""), 5.0, heading = h)
        at(100, 350.0); at(40, 352.0)
        val first = alerts.number
        assertNull(at(10, 355.0))
        val again = at(20, 80.0)
        assertEquals(listOf<Any?>("R", 1), listOf(again?.get("p"), again?.get("t")))
        org.junit.Assert.assertNotEquals(first, alerts.number)
        assertNull(at(10, 82.0))
    }

    /** Chưa quay, hoặc quay ngược chiều (đường cong), thì số mét tăng chỉ là nhiễu. */
    @Test fun noiseWithoutTheRightTurnIsStillTheSameStep() {
        for (h in listOf(355.0, 10.0, 280.0)) {
            alerts.reset()
            fun at(d: Int, h: Double?) = alerts.onGuidance(mapOf("m" to "R", "d" to d, "n" to ""), 5.0, heading = h)
            at(100, 350.0); at(40, 350.0); at(10, 350.0)
            assertNull("$h", at(30, h))
        }
    }

    /** Chỉ dẫn mới hiện ra lúc đứng đèn đỏ: đợi xe chạy mới rung; tới nơi thì không cần đợi. */
    @Test fun waitsUntilTheCarMovesBeforeBuzzing() {
        fun at(m: String, v: Double) = alerts.onGuidance(mapOf("m" to m, "d" to 40, "n" to "A"), v, stopped = v == 0.0)?.get("p")
        assertNull(at("L", 0.0))
        assertEquals("L", at("L", 4.0))
        assertEquals("D", at("D", 0.0))
    }

    /** Nhận ra chỗ thứ hai khi xe mới quay một phần; phần quay còn lại không được tính thành chỗ thứ ba. */
    @Test fun theRestOfTheFirstTurnIsNotAThirdTurn() {
        fun at(d: Int, h: Double) = alerts.onGuidance(mapOf("m" to "L", "d" to d, "n" to ""), 5.0, heading = h)
        at(100, 10.0); at(40, 10.0); at(0, 10.0)
        assertEquals("L", at(20, 340.0)?.get("p"))
        val second = alerts.number
        assertNull(at(10, 285.0)); assertNull(at(20, 280.0)); assertNull(at(0, 280.0))
        assertEquals(second, alerts.number)
        assertEquals("quay thêm lần nữa thì mới là chỗ thứ ba", "L", at(20, 190.0)?.get("p"))
    }
}
