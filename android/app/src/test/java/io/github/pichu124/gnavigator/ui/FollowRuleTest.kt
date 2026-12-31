package io.github.pichu124.gnavigator.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowRuleTest {
    @Test fun fasterMeansSeeingFurther() {
        val city = FollowRule.aheadM(40.0, null)
        val motorway = FollowRule.aheadM(100.0, null)
        assertTrue("$city", city in 350.0..500.0)
        assertTrue("$motorway", motorway in 800.0..1000.0)
        assertEquals("đứng yên thì như đi chậm", FollowRule.aheadM(20.0, null), FollowRule.aheadM(0.0, null), 0.0)
    }

    @Test fun zoomsInTowardsTheTurnWithoutHidingIt() {
        var last = Double.MAX_VALUE
        for (m in 3000 downTo 0 step 50) {
            val ahead = FollowRule.aheadM(100.0, m)
            assertTrue("càng gần càng phóng to", ahead <= last)
            if (ahead < FollowRule.aheadM(100.0, null)) assertTrue("chỗ rẽ cách $m m phải còn trên màn hình", ahead > m)
            last = ahead
        }
        assertTrue("$last", last in 200.0..300.0)
    }

    @Test fun farTurnDoesNotMatter() = assertEquals(FollowRule.aheadM(50.0, null), FollowRule.aheadM(50.0, 5000), 0.0)

    /** Đi tới mức phóng mới một cách đều đặn, vẽ nhanh hay chậm cũng tới cùng một chỗ. */
    @Test fun approachDoesNotDependOnFrameRate() {
        var fast = 1.0
        repeat(60) { fast = FollowRule.approach(fast, 2.0, 1000.0 / 60) }
        val slow = FollowRule.approach(1.0, 2.0, 1000.0)
        assertEquals(slow, fast, 0.001)
        assertTrue("$fast", fast in 1.4..1.99)
        assertEquals("gần tới thì dừng hẳn", 2.0, FollowRule.approach(1.999, 2.0, 16.0), 0.0)
    }

    @Test fun routeLineGetsThickerWhenCloser() {
        val near = FollowRule.routeDp(0.5)
        val normal = FollowRule.routeDp(1.1)
        val far = FollowRule.routeDp(20.0)
        assertTrue("$near $normal $far", near > normal * 1.2 && normal > far && near <= 22 && far >= 8)
    }
}
