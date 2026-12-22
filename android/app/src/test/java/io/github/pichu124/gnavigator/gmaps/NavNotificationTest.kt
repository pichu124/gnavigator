package io.github.pichu124.gnavigator.gmaps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Dữ liệu lấy theo dạng bản ghi thật của bài thử 5; tên đường đã thay bằng tên giả. */
class NavNotificationTest {
    private val nb = "\u00a0"

    private fun nav(title: String?, text: String?, sub: String?, ongoing: Boolean = true, category: String? = "navigation") =
        NotificationFields(NavNotification.MAPS_PACKAGE, category, ongoing, title, text, sub)

    @Test fun parsesDestinationStep() {
        val u = NavNotification.parse(nav("700${nb}m", "Trường Thử  / Đường Thử, Phường Thử", "3 min · 700${nb}m · 4:52 PM ETA"))!!
        assertEquals(700, u.stepDistanceM)
        assertEquals("Trường Thử / Đường Thử, Phường Thử", u.stepText)
        assertEquals(180, u.remainingS)
        assertEquals(700, u.remainingM)
        assertEquals(16 * 60 + 52, u.etaMinuteOfDay)
        assertNull(u.toward)
    }

    @Test fun splitsToward() {
        val u = NavNotification.parse(nav("0${nb}m", "Đường Thử toward Ngõ 1 Đường Thử", "2 min · 700${nb}m · 4:51 PM ETA"))!!
        assertEquals(0, u.stepDistanceM)
        assertEquals("Đường Thử", u.road)
        assertEquals("Ngõ 1 Đường Thử", u.toward)
    }

    @Test fun emptyTitleMeansAtTheStep() {
        val u = NavNotification.parse(nav("", "Trường Thử", "0 min · 50${nb}m · 4:52 PM ETA"))!!
        assertNull(u.stepDistanceM)
        assertEquals(0, u.remainingS)
        assertEquals(50, u.remainingM)
    }

    @Test fun ignoresNonNavigationNotifications() {
        assertNull(NavNotification.parse(nav("Starting navigation…", null, null)))
        assertNull(NavNotification.parse(nav("Usual traffic on your route", "", null, ongoing = false, category = "navigation")))
        assertNull(NavNotification.parse(nav(null, null, "someone@example.com", ongoing = false, category = null)))
        assertNull(NavNotification.parse(nav("Did we get you there?", "Make it easier…", null, ongoing = false, category = null)))
        assertNull(NavNotification.parse(NotificationFields("other.app", "navigation", true, "700 m", "x", "3 min · 700 m · 4:52 PM ETA")))
    }

    @Test fun distances() {
        assertEquals(1200, NavNotification.distanceM("1.2${nb}km"))
        assertEquals(1200, NavNotification.distanceM("1,2 km"))
        assertEquals(15000, NavNotification.distanceM("15 km"))
        assertNull(NavNotification.distanceM("ahead"))
    }

    @Test fun durationsAndClock() {
        assertEquals(3900, NavNotification.durationS("1 hr 5 min"))
        assertEquals(3900, NavNotification.durationS("1 giờ 5 phút"))
        assertEquals(7200, NavNotification.durationS("2 hr"))
        assertEquals(5, NavNotification.clock("12:05 AM ETA"))
        assertEquals(12 * 60 + 5, NavNotification.clock("12:05 PM ETA"))
        assertEquals(16 * 60 + 52, NavNotification.clock("Đến lúc 16:52"))
        assertEquals(16 * 60 + 52, NavNotification.clock("4:52 CH"))
    }

    @Test fun kilometresRemaining() {
        val u = NavNotification.parse(nav("1.5${nb}km", "Đường Thử", "1 hr 5 min · 25${nb}km · 6:01 PM ETA"))!!
        assertEquals(1500, u.stepDistanceM)
        assertEquals(3900, u.remainingS)
        assertEquals(25000, u.remainingM)
    }

    @Test fun towardWithoutRoad() {
        val u = NavNotification.parse(nav("0${nb}m", "toward P. Phố Thử", "10 min · 4.6${nb}km · 7:36 AM ETA"))!!
        assertEquals("", u.road)
        assertEquals("P. Phố Thử", u.toward)
        assertEquals(4600, u.remainingM)
    }

    @Test fun rerouting() {
        val n = nav("", "Rerouting...", "")
        assertNull(NavNotification.parse(n))
        assertEquals(true, NavNotification.isRerouting(n))
        assertEquals(false, NavNotification.isRerouting(nav("700${nb}m", "Đường Thử", "3 min · 700${nb}m · 4:52 PM ETA")))
    }

    @Test fun maneuverFromIcon() {
        assertEquals(Maneuver.RIGHT, Maneuver.fromIconHash("b4c26271a8972dbf"))
        assertEquals(Maneuver.LEFT, Maneuver.fromIconHash("d8706296ba78780d"))
        assertEquals(Maneuver.UNKNOWN, Maneuver.fromIconHash("0000000000000000"))
        assertEquals(Maneuver.UNKNOWN, Maneuver.fromIconHash(null))
    }
}
