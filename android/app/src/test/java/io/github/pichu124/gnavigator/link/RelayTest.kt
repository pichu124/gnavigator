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

    private fun r(id: Int, i: Int) = mapOf<String, Any>("k" to "r", "id" to id, "i" to i)
    private fun finish() = repeat(20) { relay.onComplete(true) }

    @Test fun allRouteChunksAreDeliveredAfterGuidance() {
        relay.offer(s(50))
        for (i in 0..2) relay.offer(r(1, i))
        relay.offer(g(300))
        finish()
        assertEquals(listOf(s(50), g(300), r(1, 0), r(1, 1), r(1, 2)), out)
    }

    @Test fun newRouteReplacesOldChunksAndReconnectResendsOnlyNew() {
        for (i in 0..2) relay.offer(r(1, i))
        relay.offer(r(2, 0))
        finish()
        assertEquals(listOf(r(1, 0), r(2, 0)), out)
        out.clear()
        relay.reset(); finish()
        assertEquals(listOf(r(2, 0)), out)
    }

    @Test fun endForgetsRoute() {
        relay.offer(g(300)); relay.offer(r(1, 0)); finish()
        relay.offer(cmd("end")); finish()
        out.clear()
        relay.reset(); finish()
        assertEquals(emptyList<Any>(), out)
    }

    @Test fun routeStillArrivesWhenGuidanceNeverStops() {
        for (i in 0..3) relay.offer(r(1, i))
        // Mỗi lần gửi xong đã có sẵn chỉ dẫn và tốc độ mới.
        for (n in 0 until 15) {
            relay.offer(g(1000 - n)); relay.offer(s(n))
            relay.onComplete(true)
        }
        assertEquals(listOf(0, 1, 2, 3), out.filter { it["k"] == "r" }.map { it["i"] })
        assertEquals(true, out.count { it["k"] == "g" } >= 4)
    }

    @Test fun lostRouteIsSentAgainButNotForever() {
        val r = mapOf<String, Any>("k" to "r", "id" to 7, "i" to 0, "of" to 1, "q" to emptyList<Int>())
        relay.offer(g(300)); relay.onComplete(true)
        relay.offer(r); relay.onComplete(false)
        clock = 2_000
        relay.keepAlive()
        assertEquals(listOf(g(300), r, r), out)
        relay.onComplete(true)
        clock = 4_000
        relay.keepAlive()
        assertEquals("tới nơi rồi thì thôi", 3, out.size)

        relay.offer(r + ("id" to 8)); relay.onComplete(false)
        repeat(20) { clock += 2_000; relay.keepAlive(); relay.onComplete(false) }
        assertEquals(1 + 5, out.count { it["id"] == 8 })
        assertEquals("vẫn nhắc lại chỉ dẫn trong lúc tuyến gửi hỏng", 1 + 4, out.count { it == g(300) })
    }
}
