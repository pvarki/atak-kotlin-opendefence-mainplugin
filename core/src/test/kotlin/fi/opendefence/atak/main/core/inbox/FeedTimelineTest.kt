package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.ContentChange
import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.FeedHistory
import fi.opendefence.atak.main.core.send.HistoryPage
import fi.opendefence.atak.main.core.send.HistoryRow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FeedTimelineTest {
    private val day = 24 * 60 * 60_000L
    private val full = FeedHistory.MAX_SECAGO
    private val t = 1_800_000_000_000L

    private fun row(
        uid: String,
        at: Long,
        kind: ContentKind = ContentKind.ADDED,
        creator: String? = "ANDROID-cp",
    ) = HistoryRow(ContentChange(kind, uid, creator, "a-h-G", null), at)

    private fun page(
        vararg rows: HistoryRow,
        files: List<Long> = emptyList(),
        notRead: Int = 0,
    ) = HistoryPage(rows.toList(), files, 0, 0, notRead)

    @Test
    fun `a feed's first read arrives read, and later rows unread unless already seen, removed or mine`() {
        val first = FeedTimeline.of(null, page(row("u1", t - 2), row("u2", t - 1)), full, emptySet(), "ANDROID-me", null, t)
        assertEquals(listOf("u2", "u1"), first.rows.map { it.change.uid })
        assertEquals(emptySet(), first.unread)
        assertEquals(t, first.asOf)
        assertEquals("FeedTimeline(2 rows, 0 unread)", first.toString(), "counts only")
        val next =
            FeedTimeline.of(
                first,
                page(
                    row("u2", t - 1),
                    row("u3", t + 1),
                    row("u4", t + 2),
                    row("u5", t + 3, ContentKind.REMOVED),
                    row("u6", t + 4, creator = "ANDROID-me"),
                ),
                full,
                setOf("u4"),
                "ANDROID-me",
                null,
                t + 5,
            )
        assertEquals(listOf("u6", "u5", "u4", "u3", "u2", "u1"), next.rows.map { it.change.uid }, "the overlap once")
        assertEquals(setOf("u3"), next.unread.map { it.change.uid }.toSet())
    }

    @Test
    fun `after a start, a feed's first read gives the rows since the log was saved unread`() {
        val p = page(row("u1", t - 2), row("u2", t), row("u3", t + 1, ContentKind.REMOVED), row("u4", t + 2))
        val after = FeedTimeline.of(null, p, full, setOf("u4"), null, t - 1, t + 3)
        assertEquals(setOf("u2"), after.unread.map { it.change.uid }.toSet())
    }

    @Test
    fun `a change read again with other details is one row, read or unread as it was`() {
        val first = FeedTimeline.of(null, page(row("u1", t)), full, emptySet(), null, null, t)
        val second = FeedTimeline.of(first, page(row("u2", t + 1), row("u1", t)), 60, emptySet(), null, null, t + 2)
        assertEquals(setOf("u2"), second.unread.map { it.change.uid }.toSet())
        val purged = HistoryRow(ContentChange(ContentKind.ADDED, "u2", "ANDROID-cp", null, "renamed"), t + 1)
        val third = FeedTimeline.of(second, page(purged, row("u1", t)), 60, emptySet(), null, null, t + 3)
        assertEquals(listOf(purged, row("u1", t)), third.rows, "the newest read's copy")
        assertEquals(setOf(purged), third.unread)
    }

    @Test
    fun `who first added an item is the creator of its earliest add read`() {
        val timeline =
            FeedTimeline.of(
                null,
                page(
                    row("u1", t + 3, creator = "ANDROID-c"),
                    row("u1", t + 2, ContentKind.REMOVED, "ANDROID-b"),
                    row("u2", t + 1, creator = "ANDROID-x"),
                    row("u1", t, creator = "ANDROID-a"),
                    row("u3", t - 1, ContentKind.REMOVED),
                    row("u4", t - 2, creator = null),
                ),
                full,
                emptySet(),
                null,
                null,
                t + 4,
            )
        assertEquals("ANDROID-a", timeline.firstAdder("u1"), "the earliest add, never a later one or a removal")
        assertEquals("ANDROID-x", timeline.firstAdder("u2"))
        assertNull(timeline.firstAdder("u3"), "only a removal read")
        assertNull(timeline.firstAdder("u4"), "an add that names no creator")
        assertNull(timeline.firstAdder("u5"), "nothing read")
    }

    @Test
    fun `rows older than 24 h leave the timeline, and its unread with them`() {
        val first = FeedTimeline.of(null, page(row("u1", t)), full, emptySet(), null, null, t)
        val second = FeedTimeline.of(first, page(row("u2", t + 1)), 60, emptySet(), null, null, t + 1)
        assertEquals(1, second.unread.size)
        val later = FeedTimeline.of(second, page(), full, emptySet(), null, null, t + day + 2)
        assertEquals(emptyList(), later.rows)
        assertEquals(emptySet(), later.unread)
    }

    @Test
    fun `a timeline is whole for 24 h only while TAK gave its reads all they asked for`() {
        val hour = 60 * 60_000L
        val first = FeedTimeline.of(null, page(row("u1", t - hour)), full, emptySet(), null, null, t)
        assertTrue(first.whole)
        assertEquals(t - day, first.from)
        val next = FeedTimeline.of(first, page(row("u2", t + 1)), 180, emptySet(), null, null, t + 2 * 60_000)
        assertTrue(next.whole, "back past the last read")
        assertEquals(listOf("u2", "u1"), next.rows.map { it.change.uid })

        val cut = FeedTimeline.of(null, page(row("u2", t - 1), row("u1", t - hour), notRead = 30), full, emptySet(), null, null, t)
        assertFalse(cut.whole, "TAK had more than one read takes")
        assertEquals(t - hour, cut.from)

        val anHour = FeedTimeline.of(null, page(row("u1", t - 1)), FeedPoll.HOUR_S, emptySet(), null, null, t)
        assertEquals(t - hour, anHour.from, "an hour, after a day over its cap")
        val gap = FeedTimeline.of(first, page(row("u3", t + 2 * hour), notRead = 9), 3 * 3_600, emptySet(), null, null, t + 3 * hour)
        assertEquals(listOf("u3"), gap.rows.map { it.change.uid }, "the rows before the page's oldest go")
        assertEquals(t + 2 * hour, gap.from)
        assertFalse(gap.whole)

        val many = (1..FeedHistory.MAX_ROWS).map { row("n$it", t + it) }
        val full500 = FeedTimeline.of(first, page(*many.toTypedArray()), 60, emptySet(), null, null, t + 1_000)
        assertEquals(FeedHistory.MAX_ROWS, full500.rows.size)
        assertEquals(t + 1, full500.from, "the oldest row kept")
        assertFalse(full500.whole)
    }

    @Test
    fun `files' changes join the timeline by time, a read again adding none, and never unread`() {
        val first = FeedTimeline.of(null, page(row("u1", t - 3), files = listOf(t - 1, t - 2, t - 2)), full, emptySet(), null, null, t)
        assertEquals(listOf(t - 1, t - 2, t - 2), first.files)
        assertEquals(emptySet(), first.unread)
        val again = FeedTimeline.of(first, page(files = listOf(t + 1, t - 1, t - 2)), 60, emptySet(), null, null, t + 2)
        assertEquals(listOf(t + 1, t - 1, t - 2, t - 2), again.files, "the overlap once, the same time twice kept")
        assertEquals(emptySet(), again.unread)
        val later = FeedTimeline.of(again, page(), full, emptySet(), null, null, t + day)
        assertEquals(listOf(t + 1), later.files, "older than 24 h go")
        val cut = FeedTimeline.of(null, page(row("u1", t - 1), files = listOf(t - 5), notRead = 3), full, emptySet(), null, null, t)
        assertEquals(t - 5, cut.from, "back to the page's oldest, a file's")
        assertEquals(listOf(t - 5), cut.files)
        val many = FeedTimeline.of(null, page(files = List(FeedHistory.MAX_ROWS + 1) { t - it }), full, emptySet(), null, null, t)
        assertEquals(FeedHistory.MAX_ROWS, many.files.size)
        assertEquals(t, many.files.first())
        assertEquals(t - FeedHistory.MAX_ROWS + 1, many.from, "back to the oldest file kept")
        assertFalse(many.whole)
    }

    @Test
    fun `over either cap, rows and files both go back only to the newer of the two oldest kept`() {
        val rows = (0 until FeedHistory.MAX_ROWS).map { row("u$it", t - 2 * it) }
        val first = FeedTimeline.of(null, page(*rows.toTypedArray(), files = listOf(t - 999)), full, emptySet(), null, null, t)
        assertTrue(first.whole, "each within its cap")
        val files = List(FeedHistory.MAX_ROWS) { t + 10 - it }
        val over = FeedTimeline.of(first, page(files = files), 60, emptySet(), null, null, t + 11)
        val oldestFile = t + 10 - FeedHistory.MAX_ROWS + 1
        assertEquals(oldestFile, over.from, "the files' cut is the newer")
        assertTrue(over.rows.all { it.serverTime >= oldestFile } && over.rows.isNotEmpty())
        assertEquals(files, over.files, "the file at t - 999 went with the cut")
        assertFalse(over.whole)
    }
}
