package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DwellTest {
    private val dwell = Dwell()

    @Test
    fun `a row on screen for a second and a half is read, once`() {
        assertEquals(emptySet(), dwell.seen(setOf("a", "b"), 0))
        assertEquals(emptySet(), dwell.seen(setOf("a", "b"), 1_499))
        assertEquals(setOf("a", "b"), dwell.seen(setOf("a", "b"), 1_500))
        assertEquals(emptySet(), dwell.seen(setOf("a", "b"), 5_000), "each key once")
        assertEquals(setOf("a", "b"), dwell.read)
    }

    @Test
    fun `a row scrolled away starts again`() {
        dwell.seen(setOf("a"), 0)
        dwell.seen(emptySet(), 1_000)
        assertEquals(emptySet(), dwell.seen(setOf("a"), 1_600))
        assertEquals(setOf("a"), dwell.seen(setOf("a"), 3_100))
    }

    @Test
    fun `a closed sheet forgets every count`() {
        dwell.seen(setOf("a"), 0)
        dwell.seen(setOf("a"), 2_000)
        dwell.clear()
        assertTrue(dwell.read.isEmpty())
        assertTrue(dwell.seen(setOf("a"), 2_100).isEmpty())
        assertFalse(dwell.seen(setOf("a"), 3_600).isEmpty())
    }
}
