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
    fun `a row read and shown unread after a refill is read again, the others stay read`() {
        dwell.seen(setOf("a", "b"), 0)
        assertEquals(setOf("a", "b"), dwell.seen(setOf("a", "b"), 1_500))
        dwell.shownUnread("a", tracked = false)
        assertEquals(setOf("b"), dwell.read)
        assertEquals(emptySet(), dwell.seen(setOf("a", "b"), 1_600), "its count starts again")
        assertEquals(emptySet(), dwell.seen(setOf("a", "b"), 3_099))
        assertEquals(setOf("a"), dwell.seen(setOf("a", "b"), 3_100))
        assertEquals(setOf("a", "b"), dwell.read)
    }

    @Test
    fun `a row read and shown unread while still tracked is not read again`() {
        dwell.seen(setOf("a"), 0)
        assertEquals(setOf("a"), dwell.seen(setOf("a"), 1_500))
        dwell.shownUnread("a", tracked = true)
        assertEquals(setOf("a"), dwell.read)
        assertEquals(emptySet(), dwell.seen(setOf("a"), 1_600))
        assertEquals(emptySet(), dwell.seen(setOf("a"), 9_000), "an Undo that brings its dot back reads nothing")
    }

    @Test
    fun `a row never read is left as it is`() {
        dwell.seen(setOf("a"), 0)
        dwell.shownUnread("a", tracked = false)
        assertEquals(setOf("a"), dwell.seen(setOf("a"), 1_500), "its count went on")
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
