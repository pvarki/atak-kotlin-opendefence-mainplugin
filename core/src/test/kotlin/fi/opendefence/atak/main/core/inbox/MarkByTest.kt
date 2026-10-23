package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MarkByTest {
    @Test
    fun `my own mark is by you`() {
        assertEquals(MarkBy.You, MarkBy.of(Author(Author.How.YOU)))
    }

    @Test
    fun `a plain author is named`() {
        assertEquals(MarkBy.Named("ALFA-2"), MarkBy.of(Author(Author.How.BY, Who("ALFA-2"))))
    }

    @Test
    fun `an author with no name known names none`() {
        assertNull(MarkBy.of(Author(Author.How.BY, Who(null))))
        assertNull(MarkBy.of(Author(Author.How.BY)))
    }

    @Test
    fun `a last publisher is not who added it`() {
        assertNull(MarkBy.of(Author(Author.How.PUBLISHED_BY, Who("HQ"))))
        assertNull(MarkBy.of(Author(Author.How.NONE)))
    }

    @Test
    fun `a long name is cut`() {
        val by = MarkBy.of(Author(Author.How.BY, Who("A".repeat(40)))) as MarkBy.Named
        assertEquals(MarkBy.MAX_NAME, by.name.length)
        assertEquals('…', by.name.last())
    }

    @Test
    fun `an author who names no one gives way to the seen log's sender`() {
        assertEquals(MarkBy.You, MarkBy.of(Author(Author.How.YOU), "BRAVO-1"))
        assertEquals(MarkBy.Named("BRAVO-1"), MarkBy.of(Author(Author.How.PUBLISHED_BY, Who("HQ")), "BRAVO-1"))
        assertEquals(MarkBy.Named("BRAVO-1"), MarkBy.of(null, "BRAVO-1"))
        assertNull(MarkBy.of(null, null))
    }

    @Test
    fun `a direct sender is named by the seen log's callsign`() {
        assertEquals(MarkBy.Named("BRAVO-1"), MarkBy.named("BRAVO-1"))
        assertNull(MarkBy.named(null))
        assertNull(MarkBy.named("bad‮name"))
    }
}
