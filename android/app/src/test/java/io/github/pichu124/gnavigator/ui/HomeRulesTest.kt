package io.github.pichu124.gnavigator.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRulesTest {
    @Test fun previewFollowsTheCarWithoutFlapping() {
        assertFalse("đứng yên, GPS trôi", HomeRules.planAgain(40.0, false, 600_000, 10.0))
        assertTrue(HomeRules.planAgain(150.0, false, 20_000, 10.0))
        assertFalse("vừa tính xong", HomeRules.planAgain(150.0, false, 3_000, 10.0))
        assertTrue("tuyến tính từ vị trí cũ thì tính lại ngay", HomeRules.planAgain(5_000.0, true, 500, 10.0))
        assertFalse("vị trí quá thô", HomeRules.planAgain(5_000.0, true, 500, 800.0))
    }

    /** Lái liền 10 phút với tuyến đang xem: không quá 4 lần tính mỗi phút. */
    @Test fun drivingWithAPreviewPlansRarely() {
        var plannedAt = 0L
        var plannedM = 0.0
        var n = 0
        for (s in 1..600) {
            val m = s * 20.0
            if (HomeRules.planAgain(m - plannedM, false, s * 1000L - plannedAt, 5.0)) { n++; plannedAt = s * 1000L; plannedM = m }
        }
        assertTrue("$n", n in 1..40)
    }

    @Test fun holdingTheMapWhileMovingIsAnAccident() {
        assertFalse(HomeRules.mayPick(busy = true, speedMps = 10.0))
        assertTrue("dừng đèn đỏ thì chọn được", HomeRules.mayPick(busy = true, speedMps = 0.0))
        assertTrue("không lái thì lúc nào cũng được", HomeRules.mayPick(busy = false, speedMps = 10.0))
    }

    @Test fun deadPermissionButtonOpensSettings() {
        assertTrue(HomeRules.notAsked(granted = false, mayAskAgain = false, tookMs = 30))
        assertFalse("vừa tự tay từ chối", HomeRules.notAsked(false, false, 3_000))
        assertFalse(HomeRules.notAsked(false, true, 30))
        assertFalse(HomeRules.notAsked(true, false, 30))
    }

    @Test fun everyReasonHasItsOwnWords() {
        val all = listOf("OUTSIDE", "ISLAND", "LOAD_FAILED", "NONE_FOUND").map(HomeRules::noRoute)
        assertEquals(4, all.toSet().size)
        assertTrue("phà" in HomeRules.noRoute("ISLAND"))
        assertFalse("miền Bắc" in HomeRules.noRoute("ISLAND"))
        assertTrue("miền Bắc" in HomeRules.noRoute(null))
    }
}
