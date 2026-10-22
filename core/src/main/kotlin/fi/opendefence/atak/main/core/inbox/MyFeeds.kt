package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.Feed
import fi.opendefence.atak.main.core.send.FeedDirectory
import fi.opendefence.atak.main.core.send.FeedHistory
import fi.opendefence.atak.main.core.send.FeedRead
import fi.opendefence.atak.main.core.send.FeedTags
import fi.opendefence.atak.main.core.send.HistoryPage
import fi.opendefence.atak.main.core.send.HistoryRow
import fi.opendefence.atak.main.core.send.ListedFeed
import fi.opendefence.atak.main.core.send.ReadOutcome

/**
 * What a feed's timeline says above its rows, each "· as of 12:09" when a read was good: "Last 24 h"; "Since 18:42"
 * when its rows go back less far ([FeedTimeline.whole]); "History not available"; "Offline".
 */
enum class TimelineLine { LAST_24_H, SINCE, NOT_AVAILABLE, OFFLINE }

/**
 * One of my feeds as last read: its [timeline] from the last good read, if any, as of its [FeedTimeline.asOf]
 * ("History not available · as of 12:09"), and the [failure] of the last read since, if any. Counts only in [toString].
 */
data class FeedState(
    val feed: ListedFeed,
    val timeline: FeedTimeline? = null,
    val failure: ReadOutcome? = null,
) {
    override fun toString(): String = "FeedState(${timeline?.rows?.size ?: 0} rows, $failure)"

    /**
     * The line over the timeline, a TAK server [connected] or not: offline with none, as ATAK shows it; not available
     * after a failed read, or before a good one; else the last 24 h, or since when its rows go back less far.
     */
    fun line(connected: Boolean): TimelineLine =
        when {
            !connected -> TimelineLine.OFFLINE
            failure != null || timeline == null -> TimelineLine.NOT_AVAILABLE
            !timeline.whole -> TimelineLine.SINCE
            else -> TimelineLine.LAST_24_H
        }

    companion object {
        /** A feed not mine read once, on a tap, at [wall], over the last 24 h: its rows all read, and nothing kept. */
        fun once(
            feed: ListedFeed,
            read: FeedRead<HistoryPage>,
            wall: Long,
        ): FeedState =
            FeedState(
                feed,
                read.value?.let { FeedTimeline.of(null, it, FeedHistory.MAX_SECAGO, emptySet(), null, null, wall) },
                read.outcome.takeIf { read.value == null },
            )
    }
}

/**
 * What this phone itself says of my feeds: the admin's [setup] feed names, Data Sync's [writable] feeds and the feeds my
 * unit is to [follow] (the setup's `feedsFor`), whose subscription only TAK can tell when Data Sync does not write them.
 */
class LocalFeeds(
    val setup: Collection<String>,
    val writable: Collection<Feed>,
    val follow: Collection<String> = emptyList(),
)

/**
 * My feeds on the bound TAK server and what was read of them, in memory: the open feed list, whether this device
 * subscribes to each listed feed, and each of my feeds' history with its last failure. [FeedRounds] says when each is
 * read.
 *
 * - **Mine:** the listed feeds this device subscribes to, the admin's setup feeds and Data Sync's writable ones, then
 *   those a notice named in the last 24 h, the newest first; at most [FeedPoll.MAX_ROUND]. A feed no longer mine loses
 *   what was read of it, so forged notices hold at most that many timelines.
 * - **The list is due** after [FeedPoll.LIST_MS], on a reconnect, and after a read that found no server or a feed TAK
 *   no longer has.
 *
 * A notice never enters a timeline. What history shows in a feed tells the map labels, through [tags]. `now` is the
 * phone's monotonic time and `wall` epoch time, both in milliseconds. Memory only: a feed's first read arrives read, but
 * in the feeds the first list after a start finds mine, what changed since ODMain [lastRan] arrives unread
 * ([FeedTimeline.of]'s `since`). Map thread only.
 */
class MyFeeds(
    private val tags: FeedTags,
    /** When ODMain last ran here, epoch milliseconds, as the seen log read back at start says ([SeenLog.savedAt]). */
    private val lastRan: Long? = null,
) {
    /** The last good open feed list, or null before the first: the admin's page offers its feeds. */
    var directory: FeedDirectory? = null
        private set
    private var mine: List<ListedFeed> = emptyList()
    private var listedAt: Long? = null
    private var goodListAt: Long? = null
    private val states = HashMap<String, FeedState>()

    // By guid, as FeedPoll keeps them: the last read whatever its outcome, the last good one, and over its cap at 24 h.
    private val lastAt = HashMap<String, Long>()
    private val goodAt = HashMap<String, Long>()
    private val overCap = HashSet<String>()

    // By guid: the last subscription check, TAK's last answer to one, and when a notice last named each feed (the 16
    // newest) and those it asked to read early.
    private val checkedAt = HashMap<String, Long>()
    private val answers = HashMap<String, Boolean>()
    private val noticed = HashMap<String, Long>()
    private val early = HashSet<String>()

    // By guid: the feeds the first list after the start found mine, while still mine, until each has its first timeline.
    private var started: MutableSet<String>? = null

    /** My feeds, as [historyDue] last found them, each with what was read of it. */
    val feeds: List<FeedState> get() = mine.map { states[it.guid] ?: FeedState(it) }

    /**
     * TAK's last answer, by guid, on whether this device subscribes to each listed feed: what the check of my unit's
     * feeds reads, with no read of its own.
     */
    val subscriptions: Map<String, Boolean> get() = HashMap(answers)

    /** Whether a good feed list was read: before it, there are no feeds to show. */
    val listed: Boolean get() = directory != null

    /** The listed feeds not mine: never read but on a tap, nor counted. */
    val others: List<ListedFeed>
        get() {
            val guids = mine.mapTo(HashSet()) { it.guid }
            return directory?.feeds.orEmpty().filter { it.guid !in guids }
        }

    /** Who first added [uid] to my feed named [feed], as its timeline read it ([FeedTimeline.firstAdder]). */
    fun firstAdder(
        feed: String,
        uid: String,
    ): String? =
        mine
            .firstOrNull { it.name == feed }
            ?.let { states[it.guid] }
            ?.timeline
            ?.firstAdder(uid)

    /** [feed]'s timeline was shown: its rows are read. */
    fun read(feed: ListedFeed) {
        val state = states[feed.guid] ?: return
        states[feed.guid] = state.copy(timeline = state.timeline?.copy(unread = emptySet()))
    }

    /** Marks every change of the items [uids] read, in each of my feeds: the rows it read, for [markUnread]. */
    fun markRead(uids: Set<String>): List<HistoryRow> {
        val read = ArrayList<HistoryRow>()
        for (guid in states.keys.toList()) {
            val state = states[guid] ?: continue
            val timeline = state.timeline ?: continue
            val (now, left) = timeline.unread.partition { it.change.uid in uids }
            if (now.isEmpty()) continue
            read += now
            states[guid] = state.copy(timeline = timeline.copy(unread = left.toSet()))
        }
        return read
    }

    /** Undoes a [markRead]: [rows] unread again, by their [HistoryRow.key], in each feed that still holds them. */
    fun markUnread(rows: Collection<HistoryRow>) {
        val keys = rows.mapTo(HashSet()) { it.key }
        for (guid in states.keys.toList()) {
            val state = states[guid] ?: continue
            val timeline = state.timeline ?: continue
            val back = timeline.rows.filter { it.key in keys }
            if (back.isNotEmpty()) states[guid] = state.copy(timeline = timeline.copy(unread = timeline.unread + back))
        }
    }

    /** Connected again: the list is due. */
    fun reconnected() {
        listedAt = null
    }

    /** Whether the open feed list is due at [now]. */
    fun listDue(now: Long): Boolean = FeedPoll.listDue(listedAt, now)

    /**
     * The open feed list read at [now] went as [read]: a good one replaces the last, and what it no longer lists goes.
     * With no server, the list stays due.
     */
    fun listed(
        read: FeedRead<FeedDirectory>,
        now: Long,
    ) {
        listedAt = now.takeUnless { read.outcome == ReadOutcome.NO_SERVER }
        val list = read.value ?: return
        directory = list
        goodListAt = now
        val guids = list.feeds.mapTo(HashSet()) { it.guid }
        for (keys in listOf(states.keys, lastAt.keys, goodAt.keys, overCap, checkedAt.keys, answers.keys, noticed.keys, early)) {
            keys.retainAll(guids)
        }
    }

    /**
     * The subscription checks on the last good list: first those of the feeds my unit is to follow that Data Sync does
     * not write ([LocalFeeds.follow]) and TAK did not say this device is in, the longest unchecked first, at most half a
     * round ([FOLLOW_FIRST]); then those of the feeds [local] does not already make mine, those subscribed before first,
     * then the longest unchecked; at most [FeedPoll.MAX_ROUND]. So my unit's feeds never take a whole round from the
     * others, and every one of them is asked within two lists.
     */
    fun checksDue(local: LocalFeeds): List<ListedFeed> {
        val list = directory ?: return emptyList()
        val sure = list.mine(emptySet(), local.setup, local.writable, emptySet()).toSet()
        val first =
            toFollow(list, local)
                .filter { answers[it.guid] != true }
                .sortedBy { checkedAt[it.guid] ?: Long.MIN_VALUE }
                .take(FOLLOW_FIRST)
        val firstGuids = first.mapTo(HashSet()) { it.guid }
        val rest =
            list.feeds
                .filter { it !in sure && it.guid !in firstGuids }
                .sortedBy { checkedAt[it.guid] ?: Long.MIN_VALUE }
                .sortedBy { answers[it.guid] != true }
        return (first + rest).take(FeedPoll.MAX_ROUND)
    }

    /**
     * The subscription checks a round makes with no list: those of the feeds my unit is to follow that Data Sync does
     * not write and TAK was never asked of on a list, as when a new setup or my unit brings them; at most
     * [FeedPoll.MAX_ROUND].
     */
    fun followChecksDue(local: LocalFeeds): List<ListedFeed> =
        directory
            ?.let { toFollow(it, local) }
            .orEmpty()
            .filter { it.guid !in checkedAt }
            .take(FeedPoll.MAX_ROUND)

    /** [feed]'s subscription check at [now] went as [read]: a failure keeps the last answer. */
    fun checked(
        feed: ListedFeed,
        read: FeedRead<Boolean>,
        now: Long,
    ) {
        checkedAt[feed.guid] = now
        read.value?.let { answers[feed.guid] = it }
        relist(read.outcome)
    }

    /**
     * TAK's change notice from [server] at [wall] named the feed [name]: when the list has it, it is mine for 24 h and
     * is read once its last read is [FeedPoll.INBOX_MS] old. Whether it waits for that read now and did not before.
     */
    fun noticed(
        server: String,
        name: String,
        wall: Long,
    ): Boolean {
        val feed = directory?.takeIf { it.server == server }?.feeds?.firstOrNull { it.name == name } ?: return false
        noticed[feed.guid] = wall
        if (noticed.size > FeedPoll.MAX_ROUND) noticed.remove(noticed.entries.minBy { it.value }.key)
        return early.add(feed.guid)
    }

    /**
     * Finds my feeds at [wall], with [local]'s word, then those whose history is due at [now]: those read [interval] or
     * more ago, and before them those a notice named read [FeedPoll.INBOX_MS] or more ago; at most
     * [FeedPoll.MAX_ROUND], and none on a list past [FeedPoll.LISTED_MS].
     */
    fun historyDue(
        local: LocalFeeds,
        interval: Long,
        now: Long,
        wall: Long,
    ): List<ListedFeed> {
        val list = directory ?: return emptyList()
        noticed.values.removeAll { wall - it !in 0 until FeedHistory.MAX_SECAGO * 1_000 }
        val named = list.feeds.filter { it.guid in noticed }.sortedByDescending { noticed[it.guid] }
        val subscribed = answers.filterValues { it }.keys
        mine = (list.mine(subscribed, local.setup, local.writable, emptySet()) + named).distinct().take(FeedPoll.MAX_ROUND)
        val guids = mine.mapTo(HashSet()) { it.guid }
        started = started?.apply { retainAll(guids) } ?: HashSet(guids)
        for (keys in listOf(states.keys, lastAt.keys, goodAt.keys, overCap, early)) keys.retainAll(guids)
        if (!FeedPoll.listFresh(goodListAt, now)) return emptyList()
        val first = FeedPoll.due(mine.filter { it.guid in early }, lastAt, FeedPoll.INBOX_MS, now)
        return (first + FeedPoll.due(mine, lastAt, interval, now)).distinct().take(FeedPoll.MAX_ROUND)
    }

    /** How far back [feed]'s history read at [now] goes, in seconds. */
    fun secago(
        feed: ListedFeed,
        now: Long,
    ): Long = FeedPoll.secago(goodAt[feed.guid], feed.guid in overCap, now)

    /**
     * [feed]'s history read of [secago] seconds at [now] went as [read]: a page joins its timeline, with this device
     * ([self]) and the items a notice named never unread, and tells the map labels; a failure is kept beside the last
     * timeline. A read over its cap ends the timeline, since the next read cannot reach back to it. The first page of a
     * feed the first list after the start found mine gives what changed since ODMain [lastRan] unread. The rows the page
     * gave.
     */
    fun history(
        feed: ListedFeed,
        read: FeedRead<HistoryPage>,
        secago: Long,
        self: String?,
        now: Long,
        wall: Long,
    ): Int {
        val guid = feed.guid
        lastAt[guid] = now
        early.remove(guid)
        if (FeedPoll.isGood(read.outcome, secago)) {
            goodAt[guid] = now
            overCap.remove(guid)
        } else if (read.outcome == ReadOutcome.OVER_CAP) {
            overCap.add(guid)
        }
        relist(read.outcome)
        val old = states[guid]?.timeline.takeUnless { read.outcome == ReadOutcome.OVER_CAP }
        val page = read.value
        if (page == null) {
            states[guid] = FeedState(feed, old, read.outcome)
            return 0
        }
        val named = page.rows.mapNotNullTo(HashSet()) { r -> r.change.uid.takeIf { tags[it] != null } }
        val since = lastRan.takeIf { started?.remove(guid) == true }
        states[guid] = FeedState(feed, FeedTimeline.of(old, page, secago, named, self, since, wall))
        tags.listed(feed.name, page.rows, wall)
        return page.rows.size
    }

    // The listed feeds my unit is to follow that Data Sync does not write: only TAK can tell whether this device is in
    // one. Names compare exactly, as the check of them does.
    private fun toFollow(
        list: FeedDirectory,
        local: LocalFeeds,
    ): List<ListedFeed> = list.feeds.filter { f -> f.name in local.follow && local.writable.none { it.matches(f.server, f.name) } }

    // A feed's read went [outcome]: no server, or a feed TAK no longer has, makes the list due.
    private fun relist(outcome: ReadOutcome) {
        if (outcome == ReadOutcome.NO_SERVER || outcome == ReadOutcome.NOT_FOUND || outcome == ReadOutcome.GONE) listedAt = null
    }

    private companion object {
        // The most of a list round's checks my unit's feeds to follow go first in.
        const val FOLLOW_FIRST = FeedPoll.MAX_ROUND / 2
    }
}
