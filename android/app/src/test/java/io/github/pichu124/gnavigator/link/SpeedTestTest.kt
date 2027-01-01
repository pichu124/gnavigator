package io.github.pichu124.gnavigator.link

import java.net.HttpURLConnection
import java.net.URL
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedTestTest {
    private val test = SpeedTest(idleMs = 700)

    @After fun close() = test.close()

    private fun get(url: String) = (URL(url).openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection)

    @Test fun servesOneMapBlock() {
        val url = test.reply(0)["u"] as String
        assertTrue(url.startsWith("http://127.0.0.1:"))
        repeat(5) {
            val c = get(url)
            assertEquals(200, c.responseCode)
            assertEquals("""{"q":[${SpeedTest.BLOCK.joinToString(",")}]}""", c.inputStream.reader().readText())
        }
    }

    @Test fun needsTheCode() {
        val url = test.open()
        assertEquals(404, get(url.dropLast(1)).responseCode)
        assertEquals(404, get(url.substringBeforeLast('/') + "/").responseCode)
        assertEquals(200, get("$url?a=1").responseCode)
    }

    @Test fun sameAddressWhileOpenThenANewOne() {
        val url = test.open()
        assertEquals(url, test.open())
        Thread.sleep(1_200) // không ai hỏi: tự đóng
        assertTrue(runCatching { get(url).responseCode }.isFailure)
        val again = test.open()
        assertNotEquals(url, again)
        assertEquals(200, get(again).responseCode)
    }

    @Test fun messagesCarryTheSameBlock() {
        assertEquals(SpeedTest.BLOCK, test.reply(3)["q"])
        assertEquals(3, test.reply(3)["i"])
        assertEquals(120, SpeedTest.BLOCK.size)
    }
}
