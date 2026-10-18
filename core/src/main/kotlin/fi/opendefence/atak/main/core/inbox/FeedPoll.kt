package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.FeedHistory
import fi.opendefence.atak.main.core.send.ListedFeed
import fi.opendefence.atak.main.core.send.ReadOutcome

/**
 * When ODMain reads feeds from the bound TAK server (owner rule O4), in the phone's monotonic milliseconds. The wiring
 * sends one read at a time on ServerWork's thread, ends a round at the first read whose outcome stops a round (no server,
 * no answer), and keeps per feed: `lastAt`, its last read whatever the outcome, so a failing feed waits its interval
 * too; `goodAt`, its last read that [isGood]; and `overCap`, set by a read over its cap at more than an hour and cleared
 * by a good one.
 *
 * - **T3**, each of my feeds' history: every [POLL_MS] while connected, in a round that reads those read [INBOX_MS] or
 *   more ago, and so on the Inbox opening; all of them on a reconnect, an interval of 0. At most [MAX_ROUND] a round ([due]), and only on a list at
 *   most [LISTED_MS] old ([listFresh]), so a feed TAK closed is not read on an old list for long.
 * - **T4**, the list: at most every [LIST_MS] ([listDue]) and on a reconnect. **T5**, the subscription checks: at most
 *   [MAX_ROUND], right after a good list.
 * - **The window** ([secago]): 24 h for a feed's first read, later back to the last good read plus [OVERLAP_S], whose
 *   duplicates [FeedTimeline] drops. Past its cap, a read asks an hour next, and past it at an hour gives the gap up
 *   (R2-server-ops §5).
 */
object FeedPoll {
    const val MAX_ROUND = 16
    const val POLL_MS = 2 * 60_000L
    const val INBOX_MS = 60_000L
    const val LIST_MS = 10 * 60_000L
    const val LISTED_MS = 15 * 60_000L
    const val OVERLAP_S = 60L
    const val HOUR_S = 3_600L

    /**
     * Of [feeds], those last read [interval] or more before [now] ([lastAt] by guid), or never: never read first, then
     * the longest ago, at most [MAX_ROUND].
     */
    fun due(
        feeds: List<ListedFeed>,
        lastAt: Map<String, Long>,
        interval: Long,
        now: Long,
    ): List<ListedFeed> =
        feeds
            .filter { f -> lastAt[f.guid].let { it == null || now - it !in 0 until interval } }
            .sortedBy { lastAt[it.guid] ?: Long.MIN_VALUE }
            .take(MAX_ROUND)

    /**
     * How far back a history read at [now] goes, in seconds: an hour while [overCap]; else 24 h until a good read at
     * [goodAt], then back to it.
     */
    fun secago(
        goodAt: Long?,
        overCap: Boolean,
        now: Long,
    ): Long =
        when {
            overCap -> HOUR_S
            goodAt == null -> FeedHistory.MAX_SECAGO
            else -> ((now - goodAt + 999) / 1_000 + OVERLAP_S).coerceIn(1, FeedHistory.MAX_SECAGO)
        }

    /** Whether a read of [secago] seconds that went [outcome] is good: answered, or over its cap at an hour or less. */
    fun isGood(
        outcome: ReadOutcome,
        secago: Long,
    ): Boolean = outcome == ReadOutcome.OK || (outcome == ReadOutcome.OVER_CAP && secago <= HOUR_S)

    /** Whether the feed list is due at [now], last read at [listedAt]. */
    fun listDue(
        listedAt: Long?,
        now: Long,
    ): Boolean = listedAt == null || now - listedAt !in 0 until LIST_MS

    /** Whether the feed list read at [listedAt] may still name the feeds T3 reads at [now]. */
    fun listFresh(
        listedAt: Long?,
        now: Long,
    ): Boolean = listedAt != null && now - listedAt in 0..LISTED_MS
}
