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
    ) = FeedTimeline(rows.sortedByDescending { it.serverTime }, unread, noon + hour, noon + hour - TimelineHours.DAY_MS)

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
        val hours = TimelineHours.of(t, 0, noon + hour)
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
        val hours = TimelineHours.of(t, 0, noon + hour)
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
        val entries = TimelineHours.of(t, 0, noon + hour).flatMap { it.entries }
        assertEquals(listOf(false, true, false), entries.map { it.unread })
        assertEquals(listOf(a, b, b), entries.map { it.where })
        assertEquals(3, TimelineHours.count(t, noon), "changes since noon")
    }

    @Test
    fun `an empty timeline has no hours`() {
        assertEquals(emptyList(), TimelineHours.of(timeline(), helsinki, noon))
        assertEquals(0, TimelineHours.count(timeline(), noon))
    }

    @Test
    fun `local hours and today turn at local midnight, and only the last 24 h are shown`() {
        val midnight = noon + 9 * hour // 2026-10-18T00:00 in Helsinki
        val t = timeline(row("u1", midnight - minute), row("u2", midnight + minute), row("u3", midnight - 23 * hour - minute))
        val hours = TimelineHours.of(t, helsinki, midnight + hour)
        assertEquals(listOf(midnight, midnight - hour), hours.map { it.start }, "00:00 and 23:00 local")
        assertEquals(listOf(listOf("u2 NEW 1"), listOf("u1 NEW 1")), hours.lines(), "u3 is 24 h and a minute old")
        assertEquals(midnight, TimelineHours.start(midnight + hour, TimelineHours.DAY_MS, helsinki))
        assertEquals(1, TimelineHours.count(t, midnight), "today")
    }
}
