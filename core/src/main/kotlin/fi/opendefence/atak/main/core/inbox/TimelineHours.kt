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

/**
 * The [entries] of one local hour of a timeline, newest first, the hour beginning at [start], epoch milliseconds, and
 * the times of its [files]' changes, newest first: one line, "2 files changed", at the newest.
 */
data class TimelineHour(
    val start: Long,
    val entries: List<TimelineEntry>,
    val files: List<Long> = emptyList(),
) {
    /** Where the files' line goes among [entries], newest first: before the first entry older than its newest file. */
    val filesAt: Int =
        files.firstOrNull()?.let { newest -> entries.indexOfFirst { it.row.serverTime < newest }.takeIf { it >= 0 } } ?: entries.size
}

/** A line of the Direct timeline, newest first. Times are epoch milliseconds. */
sealed class DirectLine {
    /** The heading of the local hour beginning at [start]. */
    data class Hour(
        val start: Long,
    ) : DirectLine()

    /** What came directly, as the seen log holds it. */
    data class Seen(
        val entry: SeenEntry,
    ) : DirectLine()

    /** Nothing that came from [from] to [to] is here, for [kind]. */
    data class Gap(
        val from: Long,
        val to: Long,
        val kind: GapKind,
    ) : DirectLine()

    /** Nothing that came before [since] is here: this phone began to watch then. */
    data class Before(
        val since: Long,
    ) : DirectLine()
}

/**
 * A feed's timeline, or the Direct one, as its sheet shows it: newest first, under the local hours its changes fall in.
 * Times are epoch milliseconds, and `offset` is how far the phone's clock runs ahead of UTC, so the hours are the
 * phone's own.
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

    /** How many changes [timeline] holds at [since] or later, e.g. today's, its files' too. */
    fun count(
        timeline: FeedTimeline,
        since: Long,
    ): Int = timeline.rows.count { it.serverTime >= since } + timeline.files.count { it >= since }

    /** When [timeline]'s newest change was, an item's or a file's; null when it holds none. */
    fun last(timeline: FeedTimeline): Long? =
        listOfNotNull(timeline.rows.firstOrNull()?.serverTime, timeline.files.firstOrNull()).maxOrNull()

    /** How many changes the seen [log] holds at [since] or later, e.g. today's: an entry counts the changes it merged. */
    fun count(
        log: SeenLog,
        since: Long,
    ): Int = log.entries.filter { it.at >= since }.sumOf { it.count }

    /**
     * The Direct timeline (design §2.5): [log]'s entries and gaps of the 24 h before [now], newest first, under the local
     * hours they, or the gaps' ends, fall in; last, when this phone began to watch, if within those 24 h.
     */
    fun direct(
        log: SeenLog,
        offset: Long,
        now: Long,
    ): List<DirectLine> {
        val day = now - DAY_MS
        val seen =
            log.entries
                .asReversed()
                .filter { it.at >= day }
                .map { it.at to DirectLine.Seen(it) }
        val gaps =
            log.gaps
                .asReversed()
                .filter { it.to >= day }
                .map { it.to to DirectLine.Gap(maxOf(it.from, day), it.to, it.kind) }
        val lines = ArrayList<DirectLine>()
        var hour: Long? = null
        for ((at, line) in (seen + gaps).sortedByDescending { it.first }) {
            val start = start(at, HOUR_MS, offset)
            if (start != hour) lines.add(DirectLine.Hour(start))
            hour = start
            lines.add(line)
        }
        if (log.since > day) lines.add(DirectLine.Before(log.since))
        return lines
    }

    /**
     * [timeline]'s entries of the 24 h before [now] by local hour, newest first. Item by item, oldest first: an add is
     * new the first time those 24 h hold it, or after its removal, and changed after that; a removal is removed. In an
     * hour, an item's changes with nothing else of that item between them are one entry at the newest, counted. An
     * hour's files' changes are counted, and an hour with only those is there too.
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
        val files = timeline.files.filter { it >= now - DAY_MS }.groupBy { start(it, HOUR_MS, offset) }
        return (files.keys + hours.keys).sortedDescending().map { TimelineHour(it, hours[it].orEmpty(), files[it].orEmpty()) }
    }
}
