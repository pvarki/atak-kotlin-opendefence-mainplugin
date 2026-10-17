package fi.opendefence.atak.main.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TallyTest {
    @Test
    fun `tells the first at once, then one count a period`() {
        val tally = Tally(periodMs = 1_000)
        assertEquals(1, tally.note("offer", 0))
        assertNull(tally.note("offer", 10))
        assertNull(tally.note("offer", 999))
        assertEquals(3, tally.note("offer", 1_000), "the two held back and this one")
        assertNull(tally.note("offer", 1_500))
        assertEquals(2, tally.note("offer", 5_000))
    }

    @Test
    fun `counts each kind on its own`() {
        val tally = Tally()
        assertEquals(1, tally.note("offer", 0))
        assertEquals(1, tally.note("ping", 1))
        assertNull(tally.note("offer", 2))
        assertNull(tally.note("ping", 3))
    }

    @Test
    fun `a burst that stops is still told, once its period is over`() {
        val tally = Tally(periodMs = 1_000)
        assertEquals(1, tally.note("offer", 0))
        (1..4).forEach { assertNull(tally.note("offer", it * 100L)) }
        assertEquals(1, tally.note("ping", 600))
        assertTrue(tally.holding)
        assertEquals(emptyMap(), tally.due(999))
        assertEquals(mapOf("offer" to 4), tally.due(1_000), "the ping holds nothing")
        assertFalse(tally.holding)
        assertEquals(emptyMap(), tally.due(5_000), "told once")
        assertEquals(1, tally.note("offer", 1_001), "the next is told at once")
    }

    @Test
    fun `drains every count held`() {
        val tally = Tally()
        tally.note("offer", 0)
        tally.note("offer", 1)
        tally.note("ping", 2)
        tally.note("ping", 3)
        tally.note("ping", 4)
        assertEquals(mapOf("offer" to 1, "ping" to 2), tally.drain())
        assertFalse(tally.holding)
        assertEquals(emptyMap(), tally.drain())
    }
}
