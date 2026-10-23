package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.ContentChange
import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.HistoryRow
import kotlin.test.Test
import kotlin.test.assertEquals

class TimelineHoursTest {
    private val minute = 60_000L
    private val hour = TimelineHours.HOUR_MS
    private val noon = 1_792_238_400_000L // 2026-10-17T12:00:00Z
    private val helsinki = 3 * hour // EEST

    // A clock that never changes.
    private fun fixed(offset: Long) = LocalClock({ offset }, 0, 0)

    private fun row(
        uid: String,
        at: Long,
        kind: ContentKind = ContentKind.ADDED,
        by: String = "ANDROID-b",
        where: Point? = null,
    ) = HistoryRow(ContentChange(kind, uid, by, "a-h-G", uid), at, where)

    private fun timeline(
        vararg rows: HistoryRow,
        unread: Set<HistoryRow> = emptySet(),
        files: List<Long> = emptyList(),
    ) = FeedTimeline(rows.sortedByDescending { it.serverTime }, unread, noon + hour, noon + hour - TimelineHours.DAY_MS, files)

    private fun List<TimelineHour>.lines() = map { h -> h.entries.map { "${it.row.change.uid} ${it.kind} ${it.count}" } }

    @Test
    fun `hours and days start on the phone's clock`() {
        assertEquals(noon, TimelineHours.start(noon + 59 * minute, hour, 0))
        assertEquals(noon - 30 * minute, TimelineHours.start(noon + 5 * minute, hour, 30 * minute), "a half-hour zone")
        assertEquals(noon - 12 * hour - helsinki, TimelineHours.start(noon, TimelineHours.DAY_MS, helsinki), "local midnight")
        assertEquals(noon - 12 * hour + 3 * hour, TimelineHours.start(noon, TimelineHours.DAY_MS, -3 * hour), "west of UTC")
    }

    @Test
    fun `an item is new once, changed after, removed, and new again when added back`() {
        val t =
            timeline(
                row("u1", noon + 1 * minute),
                row("u1", noon + 2 * minute),
                row("u1", noon + 3 * minute, ContentKind.REMOVED),
                row("u1", noon + 4 * minute),
                row("u2", noon + 5 * minute, ContentKind.REMOVED),
            )
        val hours = TimelineHours.of(t, fixed(0), noon + hour)
        assertEquals(listOf(listOf("u2 REMOVED 1", "u1 NEW 1", "u1 REMOVED 1", "u1 CHANGED 1", "u1 NEW 1")), hours.lines())
        assertEquals(noon, hours.single().start)
        assertEquals(
            "TimelineEntry(REMOVED, 1)",
            hours
                .single()
                .entries
                .first()
                .toString(),
            "no uid or place",
        )
    }

    @Test
    fun `an item's changes in an hour are one entry, unless something else of it comes between`() {
        val t =
            timeline(
                row("u1", noon - 2 * hour),
                row("u1", noon + 1 * minute, by = "ANDROID-c"),
                row("u2", noon + 2 * minute),
                row("u1", noon + 3 * minute),
                row("u1", noon + 4 * minute),
                row("u1", noon + 61 * minute),
                row("u3", noon + 62 * minute),
                row("u3", noon + 63 * minute, ContentKind.REMOVED),
                row("u3", noon + 64 * minute),
                row("u3", noon + 65 * minute),
            )
        val hours = TimelineHours.of(t, fixed(0), noon + hour)
        assertEquals(listOf(noon + hour, noon, noon - 2 * hour), hours.map { it.start }, "newest first, empty hours left out")
        assertEquals(
            listOf(
                listOf("u3 CHANGED 1", "u3 NEW 1", "u3 REMOVED 1", "u3 NEW 1", "u1 CHANGED 1"),
                listOf("u1 CHANGED 3", "u2 NEW 1"),
                listOf("u1 NEW 1"),
            ),
            hours.lines(),
        )
        assertEquals(noon + 4 * minute, hours[1].entries[0].row.serverTime, "at the newest")
    }

    @Test
    fun `an entry is unread when one of its changes is, and shows the item's newest place`() {
        val a = Point(60.17, 24.94)
        val b = Point(60.18, 24.95)
        val unread = row("u1", noon + 2 * minute, where = b)
        val t =
            timeline(
                row("u1", noon - hour, where = a),
                unread,
                row("u1", noon + 3 * minute),
                row("u2", noon + 4 * minute, ContentKind.REMOVED, where = a),
                unread = setOf(unread),
            )
        val entries = TimelineHours.of(t, fixed(0), noon + hour).flatMap { it.entries }
        assertEquals(listOf(false, true, false), entries.map { it.unread })
        assertEquals(listOf(a, b, b), entries.map { it.where })
    }

    @Test
    fun `an hour's files' changes are counted with its entries`() {
        val files = listOf(noon + 2 * hour + minute, noon + 3 * minute, noon + 2 * minute, noon - 7 * 24 * hour)
        val t = timeline(row("u1", noon + 4 * minute), row("u2", noon + 1 * minute), files = files)
        val hours = TimelineHours.of(t, fixed(0), noon + 3 * hour)
        assertEquals(listOf(noon + 2 * hour, noon), hours.map { it.start }, "an hour of files only, none over 7 days old")
        assertEquals(listOf(noon + 2 * hour + minute), hours[0].files)
        assertEquals(emptyList(), hours[0].entries)
        assertEquals(listOf(noon + 3 * minute, noon + 2 * minute), hours[1].files)
        assertEquals(listOf("u1 NEW 1", "u2 NEW 1"), hours.lines()[1])
    }

    @Test
    fun `an empty timeline has no hours`() {
        assertEquals(emptyList(), TimelineHours.of(timeline(), fixed(helsinki), noon))
    }

    @Test
    fun `local hours and today turn at local midnight, and only the last 7 days are shown`() {
        val midnight = noon + 9 * hour // 2026-10-18T00:00 in Helsinki
        val window = TimelineHours.WINDOW_MS
        val t =
            timeline(
                row("u1", midnight - minute),
                row("u2", midnight + minute),
                row("u3", midnight + hour - window - minute),
                row("u4", midnight + hour - window),
            )
        val hours = TimelineHours.of(t, fixed(helsinki), midnight + hour)
        assertEquals(listOf(midnight, midnight - hour, midnight + hour - window), hours.map { it.start }, "00:00, 23:00, a week back")
        assertEquals(listOf(listOf("u2 NEW 1"), listOf("u1 NEW 1"), listOf("u4 NEW 1")), hours.lines(), "u3 is 7 days and a minute old")
        assertEquals(midnight, TimelineHours.start(midnight + hour, TimelineHours.DAY_MS, helsinki))
    }
}
