package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.send.FeedDirectory
import fi.opendefence.atak.main.core.send.FeedRead
import fi.opendefence.atak.main.core.send.HistoryPage
import fi.opendefence.atak.main.core.send.ListedFeed
import fi.opendefence.atak.main.core.send.ReadOutcome

/** The next read of a round, for `:app` to send. */
sealed class FeedCall {
    /**
     * The open feed list, checked against the [known] feeds' lookalikes: the admin's setup feeds, my unit's feeds to
     * follow and Data Sync's writable ones, so a lookalike never hides one of them.
     */
    class Listing(
        val known: Set<String>,
    ) : FeedCall()

    /** Whether this device subscribes to [feed]. */
    class Check(
        val feed: ListedFeed,
    ) : FeedCall()

    /** [feed]'s history over the last [secago] seconds. */
    class History(
        val feed: ListedFeed,
        val secago: Long,
    ) : FeedCall()
}

/**
 * What the reads of a round told of my feeds, each feed by name with when its read was sent (monotonic milliseconds),
 * which orders it against a removal: the [read] ones gave a history, the [gone] ones TAK no longer has (a history read
 * answered 404 or 410, or a good list of the same server left them out).
 */
class RoundFeeds(
    val read: Map<String, Long>,
    val gone: Map<String, Long>,
)

/**
 * When [mine] is read, one read at a time: [next] names each read for `:app` to send, and [listed],
 * [checked] and [history] take how it went; [takeFeeds] gives what they told of my feeds once the rounds are over.
 *
 * - **Rounds:** a timed one [FeedPoll.POLL_MS] apart while connected ([tick]), reading the feeds read
 *   [FeedPoll.INBOX_MS] or more ago, so a read that ended late in one round is in the next, and every feed after a
 *   reconnect, ATAK's start too; one when the Inbox opens ([opened]) and when a notice names a listed feed ([noticed]). One asked
 *   for during a round runs after it, unless a read found no server or no answer: then the next timed round retries.
 * - **A round:** the open feed list when due; right after a good one, the subscription checks ([MyFeeds.checksDue]), and
 *   with no list, those of my unit's feeds to follow never checked ([MyFeeds.followChecksDue]); then the histories due.
 *   It reads [local], this phone's word on my feeds, once.
 *
 * `now` is the phone's monotonic time and `wall` epoch time, both in milliseconds. Map thread only.
 */
class FeedRounds(
    val mine: MyFeeds,
    private val local: () -> LocalFeeds,
) {
    // Whether a server was connected at the last tick, when the last timed round began (null: due) and whether it is
    // to read every feed; the round under way, and the interval of one asked for during it.
    private var connected = false
    private var timedAt: Long? = null
    private var all = false
    private var round: Round? = null
    private var again: Long? = null

    // What the reads told of my feeds since [takeFeeds]: a round asked for during one begins as it ends, so those of
    // rounds that follow one another are told together.
    private val readAt = HashMap<String, Long>()
    private val goneAt = HashMap<String, Long>()

    // A round: its interval, this phone's word, whether the list is still to be asked, the checks left, the
    // histories left (null: not planned yet), and whether a read stopped it.
    private class Round(
        val interval: Long,
        val local: LocalFeeds,
    ) {
        var listing = true
        var checks: List<ListedFeed> = emptyList()
        var histories: List<ListedFeed>? = null
        var stopped = false
    }

    /** The tick at [now], a server [connected] or not: whether a round begins, the timed one or a reconnect's. */
    fun tick(
        connected: Boolean,
        now: Long,
    ): Boolean {
        if (connected && !this.connected) {
            mine.reconnected()
            timedAt = null
            all = true
        }
        this.connected = connected
        if (!connected || round != null || timedAt?.let { now - it in 0 until FeedPoll.POLL_MS } == true) return false
        timedAt = now
        val interval = if (all) 0 else FeedPoll.INBOX_MS
        all = false
        return begin(interval)
    }

    /** The Inbox opened: whether a round begins, reading my feeds last read [FeedPoll.INBOX_MS] or more ago. */
    fun opened(): Boolean = begin(FeedPoll.INBOX_MS)

    /** TAK's change notice from [server] at [wall] named the feed [name] ([MyFeeds.noticed]): whether a round begins. */
    fun noticed(
        server: String,
        name: String,
        wall: Long,
    ): Boolean = mine.noticed(server, name, wall) && begin(FeedPoll.POLL_MS)

    /** The next read of the round under way at [now] and [wall], or null when none is left. */
    fun next(
        now: Long,
        wall: Long,
    ): FeedCall? {
        val r = round ?: return null
        if (r.stopped) return end(now, wall, false)
        if (r.listing) {
            r.listing = false
            if (mine.listDue(now)) {
                return FeedCall.Listing(NetText.knownFeeds(r.local.setup + r.local.follow, r.local.writable.map { it.name }))
            }
            r.checks = mine.followChecksDue(r.local)
        }
        r.checks.firstOrNull()?.let {
            r.checks = r.checks.drop(1)
            return FeedCall.Check(it)
        }
        val histories = r.histories ?: mine.historyDue(r.local, r.interval, now, wall)
        histories.firstOrNull()?.let {
            r.histories = histories.drop(1)
            return FeedCall.History(it, mine.secago(it, now))
        }
        return end(now, wall, true)
    }

    /**
     * The list sent at [sentAt] and read at [now] went as [read]: right after a good one, the subscription checks; the
     * feeds its list dropped ([MyFeeds.listed]) are gone as of [sentAt].
     */
    fun listed(
        read: FeedRead<FeedDirectory>,
        now: Long,
        sentAt: Long,
    ) {
        for (name in mine.listed(read, now)) goneAt[name] = sentAt
        took(read.outcome)
        val r = round
        if (r != null && read.value != null) r.checks = mine.checksDue(r.local)
    }

    /** [feed]'s subscription check at [now] went as [read]. */
    fun checked(
        feed: ListedFeed,
        read: FeedRead<Boolean>,
        now: Long,
    ) {
        mine.checked(feed, read, now)
        took(read.outcome)
    }

    /**
     * The history read [call], sent at [sentAt] and read at [now], went as [read], with this device [self]: the rows it
     * gave. A feed it answered is read as of [sentAt], and one it answered 404 or 410 is gone as of [sentAt].
     */
    fun history(
        call: FeedCall.History,
        read: FeedRead<HistoryPage>,
        self: String?,
        now: Long,
        wall: Long,
        sentAt: Long,
    ): Int {
        took(read.outcome)
        val rows = mine.history(call.feed, read, call.secago, self, now, wall)
        if (read.value != null) readAt[call.feed.name] = sentAt
        if (read.outcome.feedGone) goneAt[call.feed.name] = sentAt
        return rows
    }

    /** What the reads told of my feeds since the last call, for the rounds that ended: forgotten here once given. */
    fun takeFeeds(): RoundFeeds {
        val feeds = RoundFeeds(HashMap(readAt), HashMap(goneAt))
        readAt.clear()
        goneAt.clear()
        return feeds
    }

    private fun begin(interval: Long): Boolean {
        if (!connected) return false
        if (round != null) {
            again = minOf(again ?: interval, interval)
            return false
        }
        round = Round(interval, local())
        return true
    }

    // The round ends, [finished] or stopped: one asked for during it begins if it finished. Its first read, if any.
    private fun end(
        now: Long,
        wall: Long,
        finished: Boolean,
    ): FeedCall? {
        round = null
        val interval = again.takeIf { finished }
        again = null
        return if (interval != null && begin(interval)) next(now, wall) else null
    }

    // No server or no answer stops the round.
    private fun took(outcome: ReadOutcome) {
        if (outcome.stopsRound) round?.stopped = true
    }
}
