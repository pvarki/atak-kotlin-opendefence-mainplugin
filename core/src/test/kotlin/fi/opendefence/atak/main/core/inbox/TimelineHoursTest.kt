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
        files: List<Long> = emptyList(),
    ) = FeedTimeline(rows.sortedByDescending { it.serverTime }, unread, noon + hour, noon + hour - TimelineHours.DAY_MS, files)

    private fun List<TimelineHour>.lines() = map { h -> h.entries.map { "${it.row.change.uid} ${it.kind} ${it.count}" } }

    // A seen log written at [savedAt], watching since [since], holding [lines], read back at [now].
    private fun seen(
        vararg lines: String,
        savedAt: Long,
        since: Long = savedAt,
        now: Long,
    ) = SeenLogText.parse((listOf("odmain-seen|1|$savedAt|$since") + lines).joinToString("\n"), now).value

    private fun List<DirectLine>.uids() = map { if (it is DirectLine.Seen) it.entry.uid else it }

    @Test
    fun `the Direct timeline is the seen log by hour, newest first, with its gaps and when it began to watch`() {
        val now = noon + 2 * hour
        val started = noon + hour + 30 * minute
        val saved = noon + 10 * minute
        val log =
            seen(
                "${noon - 10 * minute}|N|1|1|u1|a-h-G||",
                "G|${noon - 50 * minute}|${noon - 20 * minute}|O",
                "${noon + 5 * minute}|C|2|0|u2|a-h-G|T-72|CP-1",
                savedAt = saved,
                since = noon - hour,
                now = started,
            )
        log.arrived(SeenKind.NEW, "u3", "a-f-G", null, null, unread = true, now = started + minute)
        log.gap(started + 2 * minute, started + 2 * minute + 59_999, GapKind.OFFLINE)
        assertEquals(
            listOf(
                DirectLine.Hour(noon + hour),
                "u3",
                DirectLine.Gap(saved, started, GapKind.ATAK_OFF),
                DirectLine.Hour(noon),
                "u2",
                DirectLine.Hour(noon - hour),
                "u1",
                DirectLine.Gap(noon - 50 * minute, noon - 20 * minute, GapKind.OFFLINE),
                DirectLine.Before(noon - hour),
            ),
            TimelineHours.direct(log, 0, now).uids(),
            "a link lost under a minute is no gap",
        )
        assertEquals(3, TimelineHours.count(log, noon), "today: u2's two changes and u3")
        val again = SeenLogText.parse(SeenLogText.format(log, now), now + hour).value
        assertEquals(
            listOf(
                DirectLine.Hour(noon + 3 * hour),
                DirectLine.Gap(now, now + hour, GapKind.ATAK_OFF),
                DirectLine.Hour(noon + hour),
                "u3",
                DirectLine.Gap(saved, started, GapKind.ATAK_OFF),
            ),
            TimelineHours.direct(again, 0, now + hour).uids().take(5),
            "a second restart keeps the first one's gap",
        )
        assertEquals(DirectLine.Before(noon - hour), TimelineHours.direct(again, 0, now + hour).last(), "still watching since then")
    }

    @Test
    fun `a first run says it began to watch, and nothing older than 24 h shows`() {
        val now = noon + 2 * hour
        assertEquals(listOf(DirectLine.Before(noon)), TimelineHours.direct(SeenLogText.parse(null, noon).value, 0, now))
        assertEquals(
            listOf(DirectLine.Before(noon)),
            TimelineHours.direct(seen(savedAt = noon - 25 * hour, since = 0, now = noon), 0, now),
            "written over 24 h before: as a first run",
        )
        val old = SeenLog()
        old.arrived(SeenKind.NEW, "u0", null, null, null, unread = false, now = now - TimelineHours.DAY_MS - 1)
        old.gap(now - 26 * hour, now - 25 * hour, GapKind.OFFLINE)
        old.gap(now - 25 * hour, now - 23 * hour, GapKind.OFFLINE)
        assertEquals(
            listOf(DirectLine.Hour(now - 23 * hour), DirectLine.Gap(now - TimelineHours.DAY_MS, now - 23 * hour, GapKind.OFFLINE)),
            TimelineHours.direct(old, 0, now),
            "watched for over 24 h: a gap begun before them shows from their start",
        )
    }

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
    fun `an hour's files' changes are one line among its entries, at the newest, and count as changes`() {
        val files = listOf(noon + 2 * hour + minute, noon + 3 * minute, noon + 2 * minute, noon - 25 * hour)
        val t = timeline(row("u1", noon + 4 * minute), row("u2", noon + 1 * minute), files = files)
        val hours = TimelineHours.of(t, 0, noon + 3 * hour)
        assertEquals(listOf(noon + 2 * hour, noon), hours.map { it.start }, "an hour of files only, none over 24 h old")
        assertEquals(listOf(noon + 2 * hour + minute), hours[0].files)
        assertEquals(0, hours[0].filesAt)
        assertEquals(listOf(noon + 3 * minute, noon + 2 * minute), hours[1].files)
        assertEquals(1, hours[1].filesAt, "after u1, before u2")
        assertEquals(0, TimelineHour(noon, hours[1].entries, listOf(noon + 5 * minute)).filesAt, "newer than every entry: first")
        assertEquals(2, TimelineHour(noon, hours[1].entries, listOf(noon)).filesAt, "older than every entry: last")
        assertEquals(2, TimelineHour(noon, hours[1].entries).filesAt, "no files")
        assertEquals(5, TimelineHours.count(t, noon), "two items and three files since noon")
        assertEquals(noon + 2 * hour + minute, TimelineHours.last(t))
        assertEquals(noon + 4 * minute, TimelineHours.last(timeline(row("u1", noon + 4 * minute))))
        assertEquals(noon, TimelineHours.last(timeline(files = listOf(noon))))
    }

    @Test
    fun `an empty timeline has no hours`() {
        assertEquals(emptyList(), TimelineHours.of(timeline(), helsinki, noon))
        assertEquals(0, TimelineHours.count(timeline(), noon))
        assertEquals(null, TimelineHours.last(timeline()))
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
