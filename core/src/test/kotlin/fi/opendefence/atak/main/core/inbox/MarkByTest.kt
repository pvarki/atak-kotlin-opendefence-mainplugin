package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.ContentChange
import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.HistoryRow
import fi.opendefence.atak.main.core.send.ListedFeed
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
    fun `a route known only from its feed's history is by its first adder`() {
        val route = AuthorFacts(point = false, fromFeed = true, firstAdder = "ANDROID-log", contacts = mapOf("ANDROID-log" to "LOG 3K"))
        val author = Author.of(route)
        assertEquals(Author.How.NONE, author.how)
        assertEquals(MarkBy.Named("LOG 3K"), MarkBy.of(author))
        assertEquals(MarkBy.Named("LOG 3K"), MarkBy.of(author, "BRAVO-1")) // before the seen log's sender
        assertEquals(MarkBy.Named("ALFA-2"), MarkBy.of(Author(Author.How.PUBLISHED_BY, Who("HQ"), addedBy = Who("ALFA-2"))))
        assertNull(MarkBy.of(Author(Author.How.NONE, addedBy = Who(null))))
    }

    @Test
    fun `an item this phone first added reads by you in its details, rows and card`() {
        // An area this phone added to its feed, changed since by ALFA-2; ALFA-2's route, which this phone changed
        // since.
        val me = "ANDROID-me"
        val alfa = "ANDROID-alfa"
        val contact = mapOf(alfa to "ALFA-2")::get
        val t0 = 1_800_000_000_000L

        fun change(
            uid: String,
            ago: Long,
            by: String,
            type: String,
        ) = HistoryRow(ContentChange(ContentKind.ADDED, uid, by, type, "162308OCT26-TUKIKOHTA 1K"), t0 - ago, null)
        val rows =
            listOf(
                change("area", 3, me, "u-d-f"),
                change("area", 2, alfa, "u-d-f"),
                change("route", 2, alfa, "b-m-r"),
                change("route", 1, me, "b-m-r"),
            )
        val recon = ListedFeed("tak:8089:ssl", "RECON", "00000000-0000-0000-0000-000000000001")
        val history = listOf(FeedState(recon, FeedTimeline(rows.sortedByDescending { it.serverTime }, emptySet(), t0, t0 - 60_000L)))
        val notMine = { _: String -> false }
        val card = { uid: String, self: String? -> Received.find(uid, history, null, contact, notMine, self)?.author }
        val pills = { self: String? -> Received.authors(emptyList(), history, contact, notMine, self) }
        assertEquals(Author(Author.How.YOU), card("area", me), "the card's by you")
        assertEquals(MarkBy.You, MarkBy.of(card("area", me)!!), "its details' By")
        assertEquals(MarkBy.You, MarkBy.of(pills(me)("area"), null), "its pill's and its count row's By")
        assertEquals(MarkBy.Named("ALFA-2"), MarkBy.of(card("route", me)!!), "changed here, added by another")
        assertEquals(MarkBy.Named("ALFA-2"), MarkBy.of(pills(me)("route"), null))
        for (self in listOf(null, "")) {
            assertNull(MarkBy.of(card("area", self)!!), "no device uid: no by")
            assertNull(MarkBy.of(pills(self)("area"), null))
        }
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
