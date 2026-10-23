package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.FeedHistory
import fi.opendefence.atak.main.core.send.HistoryRow

/** What became of an item in a feed's timeline. */
enum class EntryKind { NEW, CHANGED, REMOVED }

/**
 * One entry of a feed's timeline: what became of the item of [row], the newest of the [count] changes it stands for;
 * [unread] when any of them is; and [where], the newest place the timeline gives for the item, if any. Memory only:
 * [toString] holds no uid, name or position.
 */
data class TimelineEntry(
    val kind: EntryKind,
    val row: HistoryRow,
    val count: Int,
    val unread: Boolean,
    val where: Point?,
) {
    override fun toString(): String = "TimelineEntry($kind, $count)"
}

/**
 * The [entries] of one local hour of a timeline, newest first, the hour beginning at [start], epoch milliseconds, and
 * the times of its [files]' changes, newest first: one mark, "2 files changed", at the newest.
 */
data class TimelineHour(
    val start: Long,
    val entries: List<TimelineEntry>,
    val files: List<Long> = emptyList(),
)

/**
 * A feed's timeline by the local hours its changes fall in, newest first, as its lane on the Timelines axis takes it
 * ([TimelineLanes]). Times are epoch milliseconds, and the phone's [LocalClock] makes the hours its own.
 */
object TimelineHours {
    const val HOUR_MS = 60 * 60_000L
    const val DAY_MS = 24 * HOUR_MS

    /** The most Timelines hold: as far back as a feed's history is ever read, 7 days, and Direct's seen log keeps. */
    const val WINDOW_MS = FeedHistory.MAX_SECAGO * 1_000

    /**
     * The start of the local [unit], an hour or a day, that holds [time], `offset` how far the phone's clock runs ahead
     * of UTC; a time before 1970 is never asked.
     */
    fun start(
        time: Long,
        unit: Long,
        offset: Long,
    ): Long = (time + offset) / unit * unit - offset

    /**
     * [timeline]'s entries of the [window] before [now] by local hour, newest first. Item by item, oldest first: an add
     * is new the first time that window holds it, or after its removal, and changed after that; a removal is removed. In
     * an hour, an item's changes with nothing else of that item between them are one entry at the newest, counted. An
     * hour's files' changes are counted, and an hour with only those is there too.
     */
    fun of(
        timeline: FeedTimeline,
        clock: LocalClock,
        now: Long,
        window: Long = WINDOW_MS,
    ): List<TimelineHour> {
        val added = HashSet<String>()
        val where = HashMap<String, Point>()
        val oldestFirst =
            timeline.rows.filter { it.serverTime >= now - window }.asReversed().map { r ->
                val uid = r.change.uid
                r.where?.let { where[uid] = it }
                val kind =
                    when {
                        r.change.kind == ContentKind.REMOVED -> EntryKind.REMOVED.also { added.remove(uid) }
                        added.add(uid) -> EntryKind.NEW
                        else -> EntryKind.CHANGED
                    }
                r to kind
            }
        val hours = LinkedHashMap<Long, MutableList<TimelineEntry>>()
        val merging = HashMap<Pair<Long, String>, Int>() // an hour's open "changed" entry of an item, by its index
        for ((r, kind) in oldestFirst.asReversed()) {
            val hour = clock.start(r.serverTime, HOUR_MS)
            val entries = hours.getOrPut(hour) { ArrayList() }
            val item = hour to r.change.uid
            val unread = r in timeline.unread
            val at = merging[item]
            if (kind == EntryKind.CHANGED && at != null) {
                val e = entries[at]
                entries[at] = e.copy(count = e.count + 1, unread = e.unread || unread)
            } else {
                if (kind == EntryKind.CHANGED) merging[item] = entries.size else merging.remove(item)
                entries.add(TimelineEntry(kind, r, 1, unread, where[r.change.uid]))
            }
        }
        val files = timeline.files.filter { it >= now - window }.groupBy { clock.start(it, HOUR_MS) }
        return (files.keys + hours.keys).sortedDescending().map { TimelineHour(it, hours[it].orEmpty(), files[it].orEmpty()) }
    }
}
