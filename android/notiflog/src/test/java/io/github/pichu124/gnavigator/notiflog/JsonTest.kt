package io.github.pichu124.gnavigator.notiflog

import org.junit.Assert.assertEquals
import org.junit.Test

class JsonTest {
    @Test
    fun encodesNestedValues() {
        val v = linkedMapOf(
            "type" to "posted",
            "t" to 1700000000000L,
            "ok" to true,
            "x" to null,
            "list" to listOf(1, 2.5, "a"),
        )
        assertEquals("""{"type":"posted","t":1700000000000,"ok":true,"x":null,"list":[1,2.5,"a"]}""", Json.encode(v))
    }

    @Test
    fun escapesVietnameseAndControlChars() {
        assertEquals("\"Rẽ phải vào \\\"Nguyễn Trãi\\\"\\n\\u0001\"", Json.encode("Rẽ phải vào \"Nguyễn Trãi\"\n\u0001"))
    }

    @Test
    fun nonFiniteBecomesNull() {
        assertEquals("[null,null]", Json.encode(listOf(Double.NaN, Float.POSITIVE_INFINITY)))
    }
}
