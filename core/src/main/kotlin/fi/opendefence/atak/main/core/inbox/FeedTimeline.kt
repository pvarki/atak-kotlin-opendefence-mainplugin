package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.FeedHistory
import fi.opendefence.atak.main.core.send.HistoryPage
import fi.opendefence.atak.main.core.send.HistoryRow

/**
 * One of my feeds' server history in memory (owner decision D-A): its [rows] of the last 24 h, newest first, as of the
 * last good read at [asOf] (epoch milliseconds, for "as of 12:09"), and those not yet read, [unread]. Never written
 * down, and live notices never enter it.
 */
data class FeedTimeline(
    val rows: List<HistoryRow>,
    val unread: Set<HistoryRow>,
    val asOf: Long,
) {
    /** This timeline with the rows of [uids] read. */
    fun read(uids: Set<String>): FeedTimeline = copy(unread = unread.filterTo(HashSet()) { it.change.uid !in uids })

    companion object {
        /**
         * [old], if any, with [page] read at [now]: their rows, each [HistoryRow.key] once as the newest read gave it,
         * newer than 24 h, at most [FeedHistory.MAX_ROWS]. A feed's first read arrives read, so it floods nothing, but
         * for rows newer than [since]. A later row arrives unread unless its key was there. Never unread: a removal, a
         * row this device ([self]) made, or one whose item a live notice already put in the Inbox ([noticed] uids).
         *
         * [since] is [SeenLog.savedAt] for the feeds the first list after a start found mine, so what changed while
         * ATAK was off arrives unread; null for a feed found mine later (O4).
         */
        fun of(
            old: FeedTimeline?,
            page: HistoryPage,
            noticed: Set<String>,
            self: String?,
            since: Long?,
            now: Long,
        ): FeedTimeline {
            val before = old?.rows.orEmpty()
            val rows =
                (page.rows + before)
                    .distinctBy { it.key }
                    .filter { it.serverTime >= now - FeedHistory.MAX_SECAGO * 1_000 }
                    .sortedByDescending { it.serverTime }
                    .take(FeedHistory.MAX_ROWS)
            val known = before.mapTo(HashSet()) { it.key }
            val fresh =
                page.rows.filter { r ->
                    (if (old == null) since != null && r.serverTime > since else r.key !in known) &&
                        r.change.kind != ContentKind.REMOVED && r.change.creator != self && r.change.uid !in noticed
                }
            val unread = (old?.unread.orEmpty() + fresh).mapTo(HashSet()) { it.key }
            return FeedTimeline(rows, rows.filterTo(HashSet()) { it.key in unread }, now)
        }
    }
}
