package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarkDetailsTest {
    private val at = 1_792_238_400_000L
    private val me = Point(60.17, 24.94)
    private val there = Shape(listOf(Point(60.18, 24.94)))
    private val elsewhere = Shape(listOf(Point(60.20, 24.94)))

    private fun details(
        removed: Boolean = false,
        observed: Long? = null,
        author: Author? = null,
        sender: String? = null,
        shapes: List<Shape?> = listOf(there),
        opens: Boolean = true,
    ) = MarkDetails.of(at, removed, observed, author, sender, shapes, me, opens)

    @Test
    fun `an item with a place goes there`() {
        val d = details()
        assertTrue(d.goes)
        assertEquals(Whereabouts.of(there, me), d.place)
    }

    @Test
    fun `the first valid shape is its place`() {
        assertEquals(Whereabouts.of(elsewhere, me), details(shapes = listOf(null, Shape(emptyList()), elsewhere, there)).place)
    }

    @Test
    fun `a removed item, one with no place, or one whose card does not open goes nowhere`() {
        assertFalse(details(removed = true).goes)
        assertFalse(details(shapes = listOf(null)).goes)
        assertNull(details(shapes = emptyList()).place)
        assertFalse(details(opens = false).goes)
    }

    @Test
    fun `an observation is said only where it says more than the change's time`() {
        assertNull(details().observed)
        assertNull(details(observed = at - MarkDetails.SAME_MS).observed)
        assertEquals(at - MarkDetails.SAME_MS - 1, details(observed = at - MarkDetails.SAME_MS - 1).observed)
        assertEquals(at + 2 * MarkDetails.SAME_MS, details(observed = at + 2 * MarkDetails.SAME_MS).observed)
    }

    @Test
    fun `who added it is the author, else the seen log's sender`() {
        assertEquals(MarkBy.You, details(author = Author(Author.How.YOU), sender = "BRAVO-1").by)
        assertEquals(MarkBy.Named("BRAVO-1"), details(author = Author(Author.How.NONE), sender = "BRAVO-1").by)
        assertEquals(MarkBy.Named("BRAVO-1"), details(sender = "BRAVO-1").by)
        assertNull(details().by)
    }
}
