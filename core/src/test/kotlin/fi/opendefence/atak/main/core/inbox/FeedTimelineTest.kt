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
    private val window = FeedHistory.MAX_SECAGO * 1_000 // 7 days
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
    fun `a change naming no creator, or a device that is no uid, is never this device's`() {
        val first = FeedTimeline.of(null, page(row("u0", t - 1)), full, emptySet(), null, null, t)
        val page =
            page(row("none", t + 1, creator = null), row("odd", t + 2, creator = "bad uid"), row("mine", t + 3, creator = "ANDROID-me"))

        fun unread(self: String?) =
            FeedTimeline
                .of(first, page, full, emptySet(), self, null, t + 4)
                .unread
                .map { it.change.uid }
                .toSet()

        assertEquals(setOf("none", "odd", "mine"), unread(null), "this device unknown: nothing is its")
        assertEquals(setOf("none", "odd", "mine"), unread("bad uid"), "no uid: nothing is its")
        assertEquals(setOf("none", "odd"), unread("ANDROID-me"), "only its own uid is")
    }

    @Test
    fun `a sheet keeps to what it showed, older changes join it, and one newer is a change arrived`() {
        val built = FeedTimeline.of(null, page(row("u1", t - 60_000), files = listOf(t - 30_000)), 86_400, emptySet(), null, null, t)
        assertEquals(t - 30_000, built.newest(), "a file's change is a change too")
        assertEquals(t - 30_000, built.shown)
        val later =
            FeedTimeline.of(built, page(row("u2", t + 60_000), row("u0", t - 3 * 86_400_000L)), full, emptySet(), null, null, t + 90_000)
        assertEquals(t + 60_000, later.newest(since = built.from), "arrived since")
        val upTo = later.upTo(built.shown)
        assertEquals(listOf("u1", "u0"), upTo.rows.map { it.change.uid }, "the older one joins; the newer waits")
        assertEquals(listOf(t - 30_000), upTo.files)
        assertEquals(emptySet(), upTo.unread, "u2, unread, waits too")
        assertEquals(setOf("u2"), later.unread.map { it.change.uid }.toSet())
        assertEquals(later.from, upTo.from, "it reaches as far back as read")
        val quiet = FeedTimeline.of(null, page(), 86_400, emptySet(), null, null, t)
        assertNull(quiet.newest())
        assertEquals(quiet.from - 1, quiet.shown, "none shown: only older ones join")
        val older = FeedTimeline.of(quiet, page(row("u0", t - 3 * 86_400_000L)), full, emptySet(), null, null, t + 1)
        assertNull(older.newest(since = quiet.from), "an older read brings no change arrived")
        assertEquals(listOf("u0"), older.upTo(quiet.shown).rows.map { it.change.uid })
    }

    @Test
    fun `after a start, a feed's first read gives the rows since the log was saved unread`() {
        val p = page(row("u1", t - 2), row("u2", t), row("u3", t + 1, ContentKind.REMOVED), row("u4", t + 2))
        val after = FeedTimeline.of(null, p, full, setOf("u4"), null, t - 1, t + 3)
        assertEquals(setOf("u2"), after.unread.map { it.change.uid }.toSet())
    }

    @Test
    fun `after days off, a first read gives the last day's rows unread, not the 7 days'`() {
        val day = 24 * 60 * 60_000L
        val p = page(row("u1", t - 2 * day), row("u2", t - day + 1), row("u3", t - 1))
        val after = FeedTimeline.of(null, p, full, emptySet(), null, t - 3 * day, t)
        assertEquals(setOf("u2", "u3"), after.unread.map { it.change.uid }.toSet())
        assertEquals(3, after.rows.size, "the timeline still holds them all")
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
    fun `rows older than 7 days leave the timeline, and its unread with them`() {
        val first = FeedTimeline.of(null, page(row("u1", t)), full, emptySet(), null, null, t)
        val second = FeedTimeline.of(first, page(row("u2", t + 1)), 60, emptySet(), null, null, t + 1)
        assertEquals(1, second.unread.size)
        val later = FeedTimeline.of(second, page(), full, emptySet(), null, null, t + window + 2)
        assertEquals(emptyList(), later.rows)
        assertEquals(emptySet(), later.unread)
    }

    @Test
    fun `a timeline reaches as far back as its reads asked, and is capped only where a cap cut it`() {
        val hour = 60 * 60_000L
        val first = FeedTimeline.of(null, page(row("u1", t - hour)), full, emptySet(), null, null, t)
        assertTrue(first.reaches(window))
        assertFalse(first.capped)
        assertEquals(t - window, first.from)
        val next = FeedTimeline.of(first, page(row("u2", t + 1)), 180, emptySet(), null, null, t + 2 * 60_000)
        assertTrue(next.reaches(window), "back past the last read")
        assertEquals(listOf("u2", "u1"), next.rows.map { it.change.uid })

        val cut = FeedTimeline.of(null, page(row("u2", t - 1), row("u1", t - hour), notRead = 30), full, emptySet(), null, null, t)
        assertTrue(cut.capped, "TAK had more than one read takes")
        assertFalse(cut.reaches(window))
        assertEquals(t - hour, cut.from)
        val after = FeedTimeline.of(cut, page(row("u3", t + 1)), 120, emptySet(), null, null, t + 60_000)
        assertTrue(after.capped, "a read joining it keeps its cut")
        assertEquals(t - hour, after.from)

        val anHour = FeedTimeline.of(null, page(row("u1", t - 1)), FeedPoll.HOUR_S, emptySet(), null, null, t)
        assertEquals(t - hour, anHour.from, "an hour, after a whole read over its cap")
        val gap = FeedTimeline.of(first, page(row("u3", t + 2 * hour), notRead = 9), 3 * 3_600, emptySet(), null, null, t + 3 * hour)
        assertEquals(listOf("u3"), gap.rows.map { it.change.uid }, "the rows before the page's oldest go")
        assertEquals(t + 2 * hour, gap.from)
        assertTrue(gap.capped)

        val many = (1..FeedHistory.MAX_ROWS).map { row("n$it", t + it) }
        val full500 = FeedTimeline.of(first, page(*many.toTypedArray()), 60, emptySet(), null, null, t + 1_000)
        assertEquals(FeedHistory.MAX_ROWS, full500.rows.size)
        assertEquals(t + 1, full500.from, "the oldest row kept")
        assertTrue(full500.capped)
    }

    @Test
    fun `a day's reads join a longer read, and one after a gap holds its own day alone`() {
        val day = 24 * 60 * 60_000L
        val first = FeedTimeline.of(null, page(row("u1", t - 3 * day)), full, emptySet(), null, null, t)
        val joined = FeedTimeline.of(first, page(row("u2", t + 1)), 120, emptySet(), null, null, t + 60_000)
        assertTrue(joined.reaches(window), "a short read reaching back to the last keeps the 7 days")
        assertEquals(listOf("u2", "u1"), joined.rows.map { it.change.uid })
        val back = t + 3 * day // offline for 3 days: the day's read does not reach back to the last
        val gap = FeedTimeline.of(joined, page(row("u3", back - 1), row("u2", t + 1)), 86_400, emptySet(), null, null, back, joins = false)
        assertEquals(back - day, gap.from, "never claims the 2 days unread")
        assertEquals(listOf("u3"), gap.rows.map { it.change.uid })
        assertEquals(setOf("u3"), gap.unread.map { it.change.uid }.toSet())
        assertFalse(gap.capped, "no cap: the older history can be read")
    }

    @Test
    fun `an older read joins a day's timeline, its older rows read and a new one unread`() {
        val day = 24 * 60 * 60_000L
        val recent = FeedTimeline.of(null, page(row("u1", t - hour())), 86_400, emptySet(), null, null, t)
        assertFalse(recent.reaches(window))
        assertTrue(recent.reaches(day))
        assertFalse(recent.capped)
        val older =
            FeedTimeline.of(
                recent,
                page(row("u4", t + 30_000), row("u1", t - hour()), row("u3", t - 2 * day), row("u2", t - 6 * day)),
                full,
                emptySet(),
                null,
                null,
                t + 60_000,
            )
        assertTrue(older.reaches(window))
        assertEquals(t + 60_000 - window, older.from)
        assertEquals(listOf("u4", "u1", "u3", "u2"), older.rows.map { it.change.uid })
        assertEquals(setOf("u4"), older.unread.map { it.change.uid }.toSet(), "older than the day held: history, read")
        val capped = FeedTimeline.of(recent, page(row("u3", t - 2 * day), notRead = 40), full, emptySet(), null, null, t + 1)
        assertTrue(capped.capped, "TAK had more in 7 days than a read takes")
        assertEquals(t - 2 * day, capped.from)
        assertEquals(emptySet(), capped.unread)
        val past = FeedTimeline.of(null, page(row("u1", t - window - 1), notRead = 5), full, emptySet(), null, null, t)
        assertFalse(past.capped, "those left out lie past the 7 days")
    }

    private fun hour() = 60 * 60_000L

    @Test
    fun `files' changes join the timeline by time, a read again adding none, and never unread`() {
        val first = FeedTimeline.of(null, page(row("u1", t - 3), files = listOf(t - 1, t - 2, t - 2)), full, emptySet(), null, null, t)
        assertEquals(listOf(t - 1, t - 2, t - 2), first.files)
        assertEquals(emptySet(), first.unread)
        val again = FeedTimeline.of(first, page(files = listOf(t + 1, t - 1, t - 2)), 60, emptySet(), null, null, t + 2)
        assertEquals(listOf(t + 1, t - 1, t - 2, t - 2), again.files, "the overlap once, the same time twice kept")
        assertEquals(emptySet(), again.unread)
        val later = FeedTimeline.of(again, page(), full, emptySet(), null, null, t + window)
        assertEquals(listOf(t + 1), later.files, "older than 7 days go")
        val cut = FeedTimeline.of(null, page(row("u1", t - 1), files = listOf(t - 5), notRead = 3), full, emptySet(), null, null, t)
        assertEquals(t - 5, cut.from, "back to the page's oldest, a file's")
        assertEquals(listOf(t - 5), cut.files)
        val many = FeedTimeline.of(null, page(files = List(FeedHistory.MAX_ROWS + 1) { t - it }), full, emptySet(), null, null, t)
        assertEquals(FeedHistory.MAX_ROWS, many.files.size)
        assertEquals(t, many.files.first())
        assertEquals(t - FeedHistory.MAX_ROWS + 1, many.from, "back to the oldest file kept")
        assertTrue(many.capped)
    }

    @Test
    fun `over either cap, rows and files both go back only to the newer of the two oldest kept`() {
        val rows = (0 until FeedHistory.MAX_ROWS).map { row("u$it", t - 2 * it) }
        val first = FeedTimeline.of(null, page(*rows.toTypedArray(), files = listOf(t - 999)), full, emptySet(), null, null, t)
        assertFalse(first.capped, "each within its cap")
        assertTrue(first.reaches(window))
        val files = List(FeedHistory.MAX_ROWS) { t + 10 - it }
        val over = FeedTimeline.of(first, page(files = files), 60, emptySet(), null, null, t + 11)
        val oldestFile = t + 10 - FeedHistory.MAX_ROWS + 1
        assertEquals(oldestFile, over.from, "the files' cut is the newer")
        assertTrue(over.rows.all { it.serverTime >= oldestFile } && over.rows.isNotEmpty())
        assertEquals(files, over.files, "the file at t - 999 went with the cut")
        assertTrue(over.capped)
    }
}
