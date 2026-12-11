package dev.garmincoach.mobile

import dev.garmincoach.mobile.state.Lru
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LruTest {
    @Test
    fun `the least recently used entry goes first when the capacity is passed`() {
        val lru = Lru<String, Int>(2)
        lru["a"] = 1
        lru["b"] = 2
        assertEquals(1, lru["a"]) // a is now the newest
        lru["c"] = 3
        assertNull(lru["b"])
        assertEquals(1, lru["a"])
        assertEquals(3, lru["c"])
        assertEquals(2, lru.size)
    }

    @Test
    fun `setting a key again replaces its value without growing`() {
        val lru = Lru<String, Int>(2)
        lru["a"] = 1
        lru["a"] = 5
        assertEquals(5, lru["a"])
        assertEquals(1, lru.size)
    }
}
