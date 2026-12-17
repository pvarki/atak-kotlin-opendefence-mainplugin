package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.FeedHistory
import fi.opendefence.atak.main.core.send.HistoryPage
import fi.opendefence.atak.main.core.send.HistoryRow
import fi.opendefence.atak.main.core.send.madeBy

/**
 * One of my feeds' server history in memory: its [rows], newest first, as of the last good read
 * at [asOf], and those not yet read, [unread]. The rows hold every change [from] a time on: as far back as its reads
 * asked, 7 days at most ([reaches]), or later where a cap left older changes out ([capped], "Since 1842"). Its [files]
 * are the server times of its files' changes since then, newest first, at most [FeedHistory.MAX_ROWS]: never unread.
 * Times are epoch milliseconds. Never written down, and live notices never enter it. Counts only in [toString].
 */
data class FeedTimeline(
    val rows: List<HistoryRow>,
    val unread: Set<HistoryRow>,
    val asOf: Long,
    val from: Long,
    val files: List<Long> = emptyList(),
    /** Whether a cap left changes before [from] out: TAK had more than a read takes, or more than ODMain keeps. */
    val capped: Boolean = false,
) {
    /** Whether [rows] and [files] hold every change of the [back] milliseconds before [asOf]. */
    fun reaches(back: Long): Boolean = from <= asOf - back

    /** Its newest change, an item's or a file's, if it is from [since] on: one newer than a sheet showed arrived since. */
    fun newest(since: Long = Long.MIN_VALUE): Long? {
        val newest = listOfNotNull(rows.firstOrNull()?.serverTime, files.firstOrNull()).maxOrNull()
        return newest?.takeIf { it >= since }
    }

    /**
     * How far a sheet built on it shows its changes, [upTo]: to its newest, or with none, to just before [from], so the
     * older ones a later read brings in show, and none that arrives after.
     */
    val shown: Long get() = newest() ?: (from - 1)

    /** It as a sheet that showed it up to [time] still shows it: the changes after that, which arrived since, left out. */
    fun upTo(time: Long): FeedTimeline =
        copy(
            rows = rows.filter { it.serverTime <= time },
            unread = unread.filterTo(HashSet()) { it.serverTime <= time },
            files = files.filter { it <= time },
        )

    override fun toString(): String = "FeedTimeline(${rows.size} rows, ${unread.size} unread)"

    /** The creator uid of [uid]'s earliest add in [rows], the writer's word; null when none is read or it names none. */
    fun firstAdder(uid: String): String? = rows.lastOrNull { it.change.uid == uid && it.change.kind == ContentKind.ADDED }?.change?.creator

    companion object {
        /**
         * How far back a first read's changes since ODMain last ran arrive unread: a day, as the Inbox shows, though
         * the timeline holds 7 days.
         */
        const val UNREAD_MS = 24 * 60 * 60_000L

        /**
         * [old], if any, with [page] read at [now] over the last [secago] seconds: their rows, each [HistoryRow.key]
         * once as the newest read gave it, at most [FeedHistory.MAX_ROWS], the newest, none older than 7 days; their
         * files' changes, each time as often as the read that gave it most often, so a read again adds none, at most
         * [FeedHistory.MAX_ROWS] too. A page that [joins] [old], reaching back to its read, and holds all TAK had: they
         * hold every change back to the older of the two, a cap that cut [old] still there where [old] reaches further.
         * Else, as after a gap, they hold every change only back to the page's reach. Over either cap, or when TAK had
         * more than the page took ([HistoryPage.notRead]), it holds every change only back to the oldest kept, older
         * changes go, and it is [capped].
         *
         * A feed's first read arrives read, so it floods nothing, but for rows newer than [since], of the last
         * [UNREAD_MS] at most. A later row arrives unread unless its key was there or it is older than [old] reached,
         * so a read further back floods nothing either. Never unread: a removal, a row this device ([self]) made, or
         * one whose item a live notice already put in the Inbox ([noticed] uids). [since] is [SeenLog.savedAt] for the
         * feeds the first list after a start found mine, so what changed while ATAK was off arrives unread; null for a
         * feed found mine later.
         */
        fun of(
            old: FeedTimeline?,
            page: HistoryPage,
            secago: Long,
            noticed: Set<String>,
            self: String?,
            since: Long?,
            now: Long,
            joins: Boolean = true,
        ): FeedTimeline {
            val floor = now - FeedHistory.MAX_SECAGO * 1_000
            val oldest = listOfNotNull(page.rows.lastOrNull()?.serverTime, page.files.lastOrNull()).minOrNull()
            val read = if (page.notRead > 0) oldest ?: now else now - secago * 1_000
            val joined = old?.takeIf { joins && page.notRead == 0 }
            val reach = maxOf(floor, if (joined != null) minOf(joined.from, read) else read)
            val before = old?.rows.orEmpty()
            val all =
                (page.rows + before)
                    .distinctBy { it.key }
                    .filter { it.serverTime >= reach }
                    .sortedByDescending { it.serverTime }
            val had = old?.files.orEmpty().groupBy { it }
            val got = page.files.groupBy { it }
            val allFiles =
                (had.keys + got.keys)
                    .filter { it >= reach }
                    .sortedDescending()
                    .flatMap { t -> listOf(had[t].orEmpty(), got[t].orEmpty()).maxBy { it.size } }
            val keptRows = all.take(FeedHistory.MAX_ROWS)
            val keptFiles = allFiles.take(FeedHistory.MAX_ROWS)
            // Over either cap, both hold every change only back to the newer of the two oldest kept.
            val from =
                listOfNotNull(
                    keptRows.lastOrNull()?.serverTime?.takeIf { all.size > keptRows.size },
                    keptFiles.lastOrNull()?.takeIf { allFiles.size > keptFiles.size },
                ).maxOrNull() ?: reach
            val capped =
                from > reach || (page.notRead > 0 && read > floor) || (joined != null && joined.capped && reach == joined.from)
            val rows = keptRows.filter { it.serverTime >= from }
            val files = keptFiles.filter { it >= from }
            val known = before.mapTo(HashSet()) { it.key }
            val after = since?.let { maxOf(it, now - UNREAD_MS) }
            val fresh =
                page.rows.filter { r ->
                    (if (old == null) after != null && r.serverTime > after else r.key !in known && r.serverTime >= old.from) &&
                        r.change.kind != ContentKind.REMOVED && !r.change.madeBy(self) && r.change.uid !in noticed
                }
            val unread = (old?.unread.orEmpty() + fresh).mapTo(HashSet()) { it.key }
            return FeedTimeline(rows, rows.filterTo(HashSet()) { it.key in unread }, now, from, files, capped)
        }
    }
}
