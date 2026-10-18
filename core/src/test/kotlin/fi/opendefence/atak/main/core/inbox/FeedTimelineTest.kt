package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.ContentChange
import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.HistoryPage
import fi.opendefence.atak.main.core.send.HistoryRow
import kotlin.test.Test
import kotlin.test.assertEquals

class FeedTimelineTest {
    private val day = 24 * 60 * 60_000L
    private val t = 1_800_000_000_000L

    private fun row(
        uid: String,
        at: Long,
        kind: ContentKind = ContentKind.ADDED,
        creator: String? = "ANDROID-cp",
    ) = HistoryRow(ContentChange(kind, uid, creator, "a-h-G", null), at)

    private fun page(vararg rows: HistoryRow) = HistoryPage(rows.toList(), 0, 0, 0, 0)

    @Test
    fun `a feed's first read arrives read, and later rows unread unless already seen, removed or mine`() {
        val first = FeedTimeline.of(null, page(row("u1", t - 2), row("u2", t - 1)), emptySet(), "ANDROID-me", null, t)
        assertEquals(listOf("u2", "u1"), first.rows.map { it.change.uid })
        assertEquals(emptySet(), first.unread)
        assertEquals(t, first.asOf)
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
                setOf("u4"),
                "ANDROID-me",
                null,
                t + 5,
            )
        assertEquals(listOf("u6", "u5", "u4", "u3", "u2", "u1"), next.rows.map { it.change.uid }, "the overlap once")
        assertEquals(setOf("u3"), next.unread.map { it.change.uid }.toSet())
        assertEquals(emptySet(), next.read(setOf("u3")).unread)
    }

    @Test
    fun `after a start, a feed's first read gives the rows since the log was saved unread`() {
        val p = page(row("u1", t - 2), row("u2", t), row("u3", t + 1, ContentKind.REMOVED), row("u4", t + 2))
        val after = FeedTimeline.of(null, p, setOf("u4"), null, t - 1, t + 3)
        assertEquals(setOf("u2"), after.unread.map { it.change.uid }.toSet())
    }

    @Test
    fun `a change read again with other details is one row, read or unread as it was`() {
        val first = FeedTimeline.of(null, page(row("u1", t)), emptySet(), null, null, t)
        val second = FeedTimeline.of(first, page(row("u2", t + 1), row("u1", t)), emptySet(), null, null, t + 2)
        assertEquals(setOf("u2"), second.unread.map { it.change.uid }.toSet())
        val purged = HistoryRow(ContentChange(ContentKind.ADDED, "u2", "ANDROID-cp", null, "renamed"), t + 1)
        val third = FeedTimeline.of(second, page(purged, row("u1", t)), emptySet(), null, null, t + 3)
        assertEquals(listOf(purged, row("u1", t)), third.rows, "the newest read's copy")
        assertEquals(setOf(purged), third.unread)
    }

    @Test
    fun `rows older than 24 h leave the timeline, and its unread with them`() {
        val first = FeedTimeline.of(null, page(row("u1", t)), emptySet(), null, null, t)
        val second = FeedTimeline.of(first, page(row("u2", t + 1)), emptySet(), null, null, t + 1)
        assertEquals(1, second.unread.size)
        val later = FeedTimeline.of(second, page(), emptySet(), null, null, t + day + 2)
        assertEquals(emptyList(), later.rows)
        assertEquals(emptySet(), later.unread)
    }
}
