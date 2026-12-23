package io.github.pichu124.gnavigator.link

import org.junit.Assert.assertEquals
import org.junit.Test

class RelayTest {
    private var clock = 0L
    private val out = mutableListOf<Map<String, Any>>()
    private val relay = Relay(send = { out.add(it) }, now = { clock }, keepAliveMs = 10_000)

    private fun msg(d: Int) = mapOf<String, Any>("k" to "g", "m" to "R", "d" to d)

    @Test fun sendsFirstMessage() {
        relay.offer(msg(300))
        assertEquals(listOf(msg(300)), out)
    }

    @Test fun skipsDuplicateUntilKeepAlive() {
        relay.offer(msg(300)); relay.onComplete(true)
        clock = 5_000
        relay.offer(msg(300))
        assertEquals(1, out.size)
        clock = 10_000
        relay.offer(msg(300))
        assertEquals(2, out.size)
    }

    @Test fun keepsOnlyLatestWhileBusy() {
        relay.offer(msg(300))
        relay.offer(msg(290))
        relay.offer(msg(280))
        assertEquals(1, out.size)
        relay.onComplete(true)
        assertEquals(listOf(msg(300), msg(280)), out)
        assertEquals(1, relay.skipped)
    }

    @Test fun resendsSameContentAfterFailure() {
        relay.offer(msg(300)); relay.onComplete(false)
        relay.offer(msg(300))
        assertEquals(2, out.size)
        assertEquals(1, relay.failed)
    }

    @Test fun resetAllowsImmediateResend() {
        relay.offer(msg(300))
        relay.reset()
        relay.offer(msg(300))
        assertEquals(2, out.size)
    }

    @Test fun reportsLastSentAndIdleTime() {
        relay.offer(msg(300)); relay.onComplete(true)
        clock = 8_000
        assertEquals(msg(300), relay.lastSentMessage())
        assertEquals(8_000L, relay.sinceLastSendMs())
    }
}
