package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.HistoryRow

/** What became of an item in a feed's timeline. */
enum class EntryKind { NEW, CHANGED, REMOVED }

/**
 * One line of a feed's timeline: what became of the item of [row], the newest of the [count] changes it stands for;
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

/** The [entries] of one local hour of a timeline, newest first, the hour beginning at [start], epoch milliseconds. */
data class TimelineHour(
    val start: Long,
    val entries: List<TimelineEntry>,
)

/**
 * A feed's timeline as its sheet shows it: newest first, under the local hours its changes fall in. Times are epoch
 * milliseconds, and `offset` is how far the phone's clock runs ahead of UTC, so the hours are the phone's own.
 */
object TimelineHours {
    const val HOUR_MS = 60 * 60_000L
    const val DAY_MS = 24 * HOUR_MS

    /** The start of the local [unit], an hour or a day, that holds [time]; a time before 1970 is never asked. */
    fun start(
        time: Long,
        unit: Long,
        offset: Long,
    ): Long = (time + offset) / unit * unit - offset

    /** How many changes [timeline] holds at [since] or later, e.g. today's. */
    fun count(
        timeline: FeedTimeline,
        since: Long,
    ): Int = timeline.rows.count { it.serverTime >= since }

    /**
     * [timeline]'s entries of the 24 h before [now] by local hour, newest first. Item by item, oldest first: an add is
     * new the first time those 24 h hold it, or after its removal, and changed after that; a removal is removed. In an
     * hour, an item's changes with nothing else of that item between them are one entry at the newest, counted.
     */
    fun of(
        timeline: FeedTimeline,
        offset: Long,
        now: Long,
    ): List<TimelineHour> {
        val added = HashSet<String>()
        val where = HashMap<String, Point>()
        val oldestFirst =
            timeline.rows.filter { it.serverTime >= now - DAY_MS }.asReversed().map { r ->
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
            val hour = start(r.serverTime, HOUR_MS, offset)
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
        return hours.map { (start, entries) -> TimelineHour(start, entries) }
    }
}
