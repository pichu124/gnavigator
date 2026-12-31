package io.github.pichu124.gnavigator.safety

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveRulesTest {
    private fun fix(y: Double, t: Long, acc: Double = 5.0) = Fix(TestRoads.lat(y), TestRoads.lon(0.0), t, 0.0, null, acc)
    private val minute = 60_000L

    @Test fun noPositionFromTheStartIsLostAfterTenSeconds() {
        val w = DriveWatch(1_000)
        assertFalse(w.tick(10_000, true))
        assertTrue(w.tick(11_000, true))
        assertTrue(w.lost)
        assertTrue("vẫn đang mất", w.tick(14_000, true))
        assertTrue("có lại", w.onFix(fix(0.0, 15_000), 15_100))
        assertFalse(w.lost)
        assertFalse("chỉ nói một lần", w.onFix(fix(0.0, 16_000), 16_100))
        assertFalse(w.tick(18_000, true))
    }

    @Test fun roughPositionsDoNotCount() {
        val w = DriveWatch(0)
        for (t in 0..9) w.onFix(fix(0.0, t * 1000L, acc = 60.0), t * 1000L)
        assertTrue(w.tick(10_000, true))
        assertFalse(w.onFix(fix(0.0, 11_000, acc = 60.0), 11_000))
        assertTrue(w.lost)
    }

    /** Máy trả dồn vị trí cũ sau một quãng ngủ thì vẫn là chưa có vị trí. */
    @Test fun lateOldPositionDoesNotKeepItAlive() {
        val w = DriveWatch(0)
        w.onFix(fix(0.0, 1_000), 1_000)
        assertTrue(w.tick(12_000, true))
        assertFalse(w.onFix(fix(0.0, 2_000), 13_000))
        assertTrue(w.lost)
    }

    @Test fun locationSwitchedOffIsKnownAtOnce() {
        val w = DriveWatch(0)
        w.onFix(fix(0.0, 1_000), 1_000)
        assertTrue(w.tick(2_000, false))
    }

    @Test fun parkedForHalfAnHourIsForgottenUnlessGuided() {
        val w = DriveWatch(0)
        for (m in 0..29) w.onFix(fix(m % 3 * 20.0, m * minute), m * minute)
        assertFalse(w.forgotten(29 * minute, false))
        assertTrue(w.forgotten(30 * minute, false))
        assertFalse("đang có người dẫn đường", w.forgotten(31 * minute, true))
        assertFalse("vừa dẫn xong thì tính lại từ đầu", w.forgotten(32 * minute, false))
        assertTrue(w.forgotten(61 * minute, false))
    }

    @Test fun slowTrafficIsNotForgotten() {
        val w = DriveWatch(0)
        for (m in 0..90) {
            w.onFix(fix(m * 15.0, m * minute), m * minute)
            assertFalse("phút $m", w.forgotten(m * minute, false))
        }
    }

    @Test fun killedTripComesBackOnlyWhenItMakesSense() {
        val now = 100 * 60 * minute
        assertEquals("đã dừng đàng hoàng", Comeback.Do.NOTHING, Comeback.decide(null, now, 1))
        assertEquals(Comeback.Do.RESUME, Comeback.decide(now - minute, now, 1))
        assertEquals("hỏng liên tục thì thôi dựng lại", Comeback.Do.TELL, Comeback.decide(now - minute, now, 3))
        assertEquals(Comeback.Do.TELL, Comeback.decide(now - 40 * minute, now, 1))
        assertEquals("chuyến hôm qua", Comeback.Do.NOTHING, Comeback.decide(now - 24 * 60 * minute, now, 1))
        assertEquals("đồng hồ bị chỉnh lùi", Comeback.Do.NOTHING, Comeback.decide(now + minute, now, 1))
    }

    @Test fun restartsAreCountedOnlyWhenClose() {
        assertEquals(1, Comeback.count(0, 0, 100 * minute))
        assertEquals(3, Comeback.count(2, 95 * minute, 100 * minute))
        assertEquals(1, Comeback.count(2, 80 * minute, 100 * minute))
    }

    @Test fun reroutingIsNotANewTrip() {
        assertFalse(NewTrip.isNew(8_000, 9_500))
        assertFalse(NewTrip.isNew(700, 5_000))
        assertFalse(NewTrip.isNew(8_000, 3_000))
        assertFalse("tới nơi rồi tìm chỗ đỗ", NewTrip.isNew(100, 400))
        assertFalse(NewTrip.isNew(null, 5_000))
        assertFalse(NewTrip.isNew(100, null))
        assertTrue("vừa tới nơi rồi đi tiếp", NewTrip.isNew(100, 6_000))
        assertTrue(NewTrip.isNew(3_000, 40_000))
    }
}
