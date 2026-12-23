package io.github.pichu124.gnavigator.link

import org.junit.Assert.assertEquals
import org.junit.Test

class RelayTest {
    private var clock = 0L
    private val out = mutableListOf<Map<String, Any>>()
    private val relay = Relay(send = { out.add(it) }, now = { clock }, keepAliveMs = 10_000)

    private fun g(d: Int) = mapOf<String, Any>("k" to "g", "m" to "R", "d" to d)
    private fun s(lim: Int) = mapOf<String, Any>("k" to "s", "lim" to lim)
    private val turn = mapOf<String, Any>("k" to "a", "p" to "R")
    private fun cmd(x: String) = mapOf<String, Any>("k" to "c", "x" to x)

    @Test fun skipsDuplicateUntilKeepAlive() {
        relay.offer(g(300)); relay.onComplete(true)
        clock = 5_000
        relay.offer(g(300))
        assertEquals(1, out.size)
        clock = 10_000
        relay.offer(g(300))
        assertEquals(2, out.size)
    }

    @Test fun keepsOnlyLatestOfEachKindWhileBusy() {
        relay.offer(g(300)); relay.offer(g(290)); relay.offer(s(50)); relay.offer(g(280))
        assertEquals(1, out.size)
        relay.onComplete(true); relay.onComplete(true); relay.onComplete(true)
        assertEquals(listOf(g(300), g(280), s(50)), out)
        assertEquals(1, relay.skipped)
    }

    @Test fun alertGoesFirstButExpires() {
        relay.offer(g(300)); relay.offer(g(290)); relay.offer(turn)
        relay.onComplete(true)
        assertEquals(turn, out[1])
        relay.offer(turn)
        clock = 5_000
        relay.onComplete(true)
        assertEquals(g(290), out[2])
        relay.onComplete(true)
        assertEquals(3, out.size)
    }

    @Test fun repeatedAlertsAreNotDuplicates() {
        relay.offer(turn); relay.onComplete(true); relay.offer(turn)
        assertEquals(2, out.size)
    }

    @Test fun resendsSameContentAfterFailure() {
        relay.offer(g(300)); relay.onComplete(false)
        relay.offer(g(300))
        assertEquals(2, out.size)
        assertEquals(1, relay.failed)
    }

    @Test fun recoversWhenCallbackNeverComes() {
        relay.offer(g(300))
        clock = 11_000
        relay.offer(g(200))
        assertEquals(listOf(g(300), g(200)), out)
    }

    @Test fun keepAliveRepeatsStateAndStopsAfterEnd() {
        relay.offer(g(300)); relay.onComplete(true)
        clock = 9_000
        relay.keepAlive()
        assertEquals(1, out.size)
        clock = 10_000
        relay.keepAlive(); relay.onComplete(true)
        assertEquals(listOf(g(300), g(300)), out)
        relay.offer(cmd("end")); relay.onComplete(true)
        clock = 30_000
        relay.keepAlive()
        assertEquals(3, out.size)
    }

    @Test fun keepAliveStillWorksAfterFailure() {
        relay.offer(g(300)); relay.onComplete(false)
        clock = 10_000
        relay.keepAlive()
        assertEquals(2, out.size)
    }

    @Test fun endingGuidanceKeepsSpeed() {
        relay.offer(s(50)); relay.onComplete(true)
        relay.offer(g(300)); relay.onComplete(true)
        relay.offer(cmd("end")); relay.onComplete(true)
        clock = 20_000
        relay.keepAlive()
        assertEquals(s(50), out.last())
    }

    @Test fun reconnectResendsWholeState() {
        relay.offer(g(300)); relay.onComplete(true)
        relay.offer(s(50)); relay.onComplete(true)
        out.clear()
        relay.reset(); relay.onComplete(true)
        assertEquals(listOf(g(300), s(50)), out)
    }

    @Test fun endAndStopAreBothDelivered() {
        relay.offer(g(300)); relay.offer(s(50))
        relay.offer(cmd("end")); relay.offer(cmd("stop"))
        relay.onComplete(true); relay.onComplete(true); relay.onComplete(true)
        assertEquals(listOf(g(300), cmd("end"), cmd("stop")), out)
    }

    @Test fun isCurrentUntilReplacedOrEnded() {
        relay.offer(g(300))
        assertEquals(true, relay.isCurrent(g(300)))
        relay.offer(g(200))
        assertEquals(false, relay.isCurrent(g(300)))
        relay.offer(cmd("end"))
        assertEquals(false, relay.isCurrent(g(200)))
    }
}
