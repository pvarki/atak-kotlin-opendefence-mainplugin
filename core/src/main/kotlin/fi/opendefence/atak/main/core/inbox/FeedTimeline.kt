package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.FeedHistory
import fi.opendefence.atak.main.core.send.HistoryPage
import fi.opendefence.atak.main.core.send.HistoryRow

/**
 * One of my feeds' server history in memory (owner decision D-A): its [rows], newest first, as of the last good read
 * at [asOf], and those not yet read, [unread]. The rows hold every change [from] a time on: 24 h before [asOf]
 * ([whole]), or later when TAK had more than a read takes or a read went over its cap ("Since 18:42"). Its [files]
 * are the server times of its files' changes since then, newest first, at most [FeedHistory.MAX_ROWS]: never unread.
 * Times are epoch milliseconds. Never written down, and live notices never enter it. Counts only in [toString].
 */
data class FeedTimeline(
    val rows: List<HistoryRow>,
    val unread: Set<HistoryRow>,
    val asOf: Long,
    val from: Long,
    val files: List<Long> = emptyList(),
) {
    /** Whether [rows] and [files] hold every change of the 24 h before [asOf]. */
    val whole: Boolean get() = from <= asOf - FeedHistory.MAX_SECAGO * 1_000

    override fun toString(): String = "FeedTimeline(${rows.size} rows, ${unread.size} unread)"

    /** The creator uid of [uid]'s earliest add in [rows], the writer's word; null when none is read or it names none. */
    fun firstAdder(uid: String): String? = rows.lastOrNull { it.change.uid == uid && it.change.kind == ContentKind.ADDED }?.change?.creator

    companion object {
        /**
         * [old], if any, with [page] read at [now] over the last [secago] seconds, back to [old]'s read: their rows,
         * each [HistoryRow.key] once as the newest read gave it, at most [FeedHistory.MAX_ROWS], the newest, none older
         * than 24 h; their files' changes, each time as often as the read that gave it most often, so a read again adds
         * none, at most [FeedHistory.MAX_ROWS] too. Over either cap, or when TAK had more than the page took
         * ([HistoryPage.notRead]), it holds every change only back to the oldest kept, and older changes go.
         *
         * A feed's first read arrives read, so it floods nothing, but for rows newer than [since]. A later row arrives
         * unread unless its key was there. Never unread: a removal, a row this device ([self]) made, or one whose item a
         * live notice already put in the Inbox ([noticed] uids). [since] is [SeenLog.savedAt] for the feeds the first
         * list after a start found mine, so what changed while ATAK was off arrives unread; null for a feed found mine
         * later (O4).
         */
        fun of(
            old: FeedTimeline?,
            page: HistoryPage,
            secago: Long,
            noticed: Set<String>,
            self: String?,
            since: Long?,
            now: Long,
        ): FeedTimeline {
            val oldest = listOfNotNull(page.rows.lastOrNull()?.serverTime, page.files.lastOrNull()).minOrNull()
            val read = if (page.notRead > 0) oldest ?: now else now - secago * 1_000
            val reach = maxOf(now - FeedHistory.MAX_SECAGO * 1_000, if (old != null && page.notRead == 0) old.from else read)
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
            val rows = keptRows.filter { it.serverTime >= from }
            val files = keptFiles.filter { it >= from }
            val known = before.mapTo(HashSet()) { it.key }
            val fresh =
                page.rows.filter { r ->
                    (if (old == null) since != null && r.serverTime > since else r.key !in known) &&
                        r.change.kind != ContentKind.REMOVED && r.change.creator != self && r.change.uid !in noticed
                }
            val unread = (old?.unread.orEmpty() + fresh).mapTo(HashSet()) { it.key }
            return FeedTimeline(rows, rows.filterTo(HashSet()) { it.key in unread }, now, from, files)
        }
    }
}
