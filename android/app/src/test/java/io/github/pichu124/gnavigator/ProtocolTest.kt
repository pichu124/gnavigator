package io.github.pichu124.gnavigator

import org.junit.Assert.assertEquals
import org.junit.Test

class ProtocolTest {
    @Test
    fun messageKeysAreSingleCharactersAndUnique() {
        val keys = Protocol.MESSAGE_TYPES.keys
        assertEquals(9, keys.size)
        keys.forEach { assertEquals(1, it.length) }
    }
}
