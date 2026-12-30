package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.FeedHistory
import fi.opendefence.atak.main.core.send.ListedFeed
import fi.opendefence.atak.main.core.send.ReadOutcome

/**
 * When ODMain reads feeds from the bound TAK server, in the phone's monotonic milliseconds. The wiring
 * sends one read at a time on ServerWork's thread, ends a round at the first read whose outcome stops a round (no server,
 * no answer), and keeps per feed: `lastAt`, its last read whatever the outcome, so a failing feed waits its interval
 * too; `goodAt`, its last read that [isGood]; and `capped`, the window of the last read that asked [tooMuch], cleared by
 * a good one.
 *
 * - **History**, of each of my feeds: every [POLL_MS] while connected, in a round that reads those read [INBOX_MS] or
 *   more ago, and so on the Inbox opening; all of them on a reconnect, an interval of 0. At most [MAX_ROUND] a round ([due]), and only on a list at
 *   most [LISTED_MS] old ([listFresh]), so a feed TAK closed is not read on an old list for long.
 * - **The feed list**: at most every [LIST_MS] ([listDue]) and on a reconnect. **The subscription checks**: at most
 *   [MAX_ROUND] a round, right after a good list: my unit's feeds to follow that TAK did not call mine first, then the
 *   rest ([MyFeeds.checksDue]); in a round with no list, my unit's feeds to follow never checked
 *   ([MyFeeds.followChecksDue]). Only a `false` answer can be trusted ([MyFeeds.checksDue]).
 * - **The window** ([secago]): a day for a feed's first read, later back to the last good read plus [OVERLAP_S], a day
 *   at most, whose duplicates [FeedTimeline] drops. Over its cap, a read asks an hour next, and over it at an hour, it
 *   gives the gap up. So TAK never builds the same answer that is dropped again and again.
 * - **Older history** ([older]): only for Timelines, one read at a time ([MyFeeds.askOlder]), as far back as this
 *   phone's [TimelineHistory] lets. A read that asks too much steps down in the same way: over its cap, or failed
 *   [FAILED_READS] times in a row, the next asks the next shorter choice past a day, and after 3 days none. A window
 *   too big for TAK can end in no answer, TAK's empty 200 or a 5xx alike, so each counts; a read that found no server
 *   asked TAK nothing, and neither counts nor ends the run.
 */
object FeedPoll {
    const val MAX_ROUND = 16
    const val POLL_MS = 2 * 60_000L
    const val INBOX_MS = 60_000L
    const val LIST_MS = 10 * 60_000L
    const val LISTED_MS = 15 * 60_000L
    const val OVERLAP_S = 60L
    const val HOUR_S = 3_600L
    const val DAY_S = 86_400L
    const val FAILED_READS = 2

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
     * How far back a history read at [now] goes, in seconds: an hour after one that asked [tooMuch] ([capped]); else a
     * day until a good read at [goodAt], then back to it, a day at most.
     */
    fun secago(
        goodAt: Long?,
        capped: Long?,
        now: Long,
    ): Long =
        when {
            capped != null -> HOUR_S
            goodAt == null -> DAY_S
            else -> ((now - goodAt + 999) / 1_000 + OVERLAP_S).coerceIn(1, DAY_S)
        }

    /**
     * How far back an older read for Timelines goes, in seconds, as far as [history] lets: all of it; after one of
     * [capped] seconds that asked [tooMuch], the longest choice shorter than that; null where the choice left is a day
     * or less, which the background reads cover. Never past [FeedHistory.MAX_SECAGO].
     */
    fun older(
        history: TimelineHistory,
        capped: Long?,
    ): Long? =
        TimelineHistory.entries
            .map { it.seconds }
            .filter { it > DAY_S && it <= minOf(history.seconds, FeedHistory.MAX_SECAGO) && it < (capped ?: Long.MAX_VALUE) }
            .maxOrNull()

    /** Whether a read of [secago] seconds that went [outcome] is good: answered, or over its cap at an hour or less. */
    fun isGood(
        outcome: ReadOutcome,
        secago: Long,
    ): Boolean = outcome == ReadOutcome.OK || (outcome == ReadOutcome.OVER_CAP && secago <= HOUR_S)

    /**
     * Whether a read of [secago] seconds that went [outcome], the [failed]th in a row that failed ([failed]), asked too
     * much, so the next asks less ([secago], [older]): over its cap past an hour, or past a day [FAILED_READS] times
     * failed. The background reads pass 0, as they never ask past a day.
     */
    fun tooMuch(
        outcome: ReadOutcome,
        secago: Long,
        failed: Int,
    ): Boolean = (outcome == ReadOutcome.OVER_CAP && secago > HOUR_S) || (secago > DAY_S && failed >= FAILED_READS)

    /**
     * How many older reads in a row failed after one that went [outcome], [failed] before: a good one ends the run, one
     * that found no server leaves it as it was, and any other counts.
     */
    fun failed(
        outcome: ReadOutcome,
        failed: Int,
    ): Int =
        when (outcome) {
            ReadOutcome.OK -> 0
            ReadOutcome.NO_SERVER -> failed
            else -> failed + 1
        }

    /** Whether the feed list is due at [now], last read at [listedAt]. */
    fun listDue(
        listedAt: Long?,
        now: Long,
    ): Boolean = listedAt == null || now - listedAt !in 0 until LIST_MS

    /** Whether the feed list read at [listedAt] may still name the feeds whose history is read at [now]. */
    fun listFresh(
        listedAt: Long?,
        now: Long,
    ): Boolean = listedAt != null && now - listedAt in 0..LISTED_MS
}
