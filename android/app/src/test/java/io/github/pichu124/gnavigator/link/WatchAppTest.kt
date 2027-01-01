package io.github.pichu124.gnavigator.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchAppTest {
    private var clock = 1_000_000L
    private val app = WatchApp { clock }
    private fun later(s: Int) { clock += s * 1_000L }

    @Test fun asksToOpenOncePerTrip() {
        assertFalse("chưa đi thì không gọi", app.shouldAsk())
        app.tripStarted()
        assertTrue(app.shouldAsk())
        later(5); app.tripStarted() // chọn lại nơi đến giữa chuyến
        assertFalse(app.shouldAsk())
        app.tripEnded(); later(600); app.tripStarted()
        assertTrue("chuyến mới thì gọi lại", app.shouldAsk())
    }

    @Test fun doesNotAskWhenTheWatchWasJustHeard() {
        app.heard(); later(100); app.tripStarted()
        later(30)
        assertFalse(app.shouldAsk())
        assertTrue(app.open)
        app.tripEnded(); later(600); app.tripStarted()
        assertFalse("lâu rồi không nghe gì thì không dám nói là đang mở", app.open)
        later(3); app.heard() // tự mở trước khi kịp gọi
        assertFalse(app.shouldAsk())
    }

    @Test fun watchConnectingLateInTheTripIsNotDisturbed() {
        app.tripStarted(); later(121)
        assertFalse(app.shouldAsk())
    }

    @Test fun leavingIsToldOnceAndNotWhenItComesRightBack() {
        app.heard()
        assertTrue(app.open)
        app.bye()
        assertFalse(app.open)
        later(1); app.heard()
        assertFalse("lỡ tay thoát rồi mở lại", app.leftForGood())
        app.bye(); later(3)
        assertTrue(app.leftForGood())
        assertFalse("nói một lần", app.leftForGood())
        app.tripStarted()
        assertTrue("đã thoát thì chuyến mới phải gọi mở", app.shouldAsk())
    }

    /** Android dựng lại app giữa chuyến: không gọi mở lần nữa, và nhớ đồng hồ đang mở hay không. */
    @Test fun resumedTripKeepsWhatWasKnown() {
        app.tripResumed(wasOpen = true, guided = false)
        assertTrue(app.open)
        app.tripResumed(wasOpen = false, guided = true); app.tripStarted()
        assertFalse(app.shouldAsk())
    }
}
