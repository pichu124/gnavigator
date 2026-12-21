package io.github.pichu124.gnavigator.notiflog

import org.junit.Assert.assertEquals
import org.junit.Test

class ValuesTest {
    private class Opaque

    @Test
    fun keepsTextAndNumbers() {
        assertEquals("250 m", Values.simplify(StringBuilder("250 m")))
        assertEquals(3, Values.simplify(3))
        assertEquals(listOf("a", "b"), Values.simplify(arrayOf<CharSequence>("a", StringBuilder("b"))))
    }

    @Test
    fun unknownTypesBecomeClassName() {
        val s = Values.simplify(Opaque()) as String
        assertEquals(true, s.startsWith("<") && s.contains("Opaque"))
    }

    @Test
    fun nestedConverterIsUsed() {
        val nested: (Any) -> Map<String, Any?>? = { if (it is Opaque) mapOf("k" to StringBuilder("v")) else null }
        assertEquals(mapOf("k" to "v"), Values.simplify(Opaque(), nested))
    }
}
