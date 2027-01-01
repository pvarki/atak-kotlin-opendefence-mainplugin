package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.Feed
import fi.opendefence.atak.main.core.send.FeedAccess
import fi.opendefence.atak.main.core.send.FeedDirectory
import fi.opendefence.atak.main.core.send.FeedRead
import fi.opendefence.atak.main.core.send.FeedTags
import fi.opendefence.atak.main.core.send.HistoryPage
import fi.opendefence.atak.main.core.send.HistoryRow
import fi.opendefence.atak.main.core.send.ListedFeed
import fi.opendefence.atak.main.core.send.ReadOutcome
import fi.opendefence.atak.main.core.send.madeBy

/**
 * What a feed's timeline says of its reads, each ", as of 1209" when a read was good: [WHOLE], all Timeline history
 * holds, "Last 7 days"; [RECENT], less, as the background reads hold it, since 1842, until a lane asks for more;
 * [READING] older changes; [CAPPED], "Older changes not shown", since 1842, where a cap or a failed older read left
 * them out; "History not available"; "Offline".
 */
enum class TimelineLine { WHOLE, RECENT, READING, CAPPED, NOT_AVAILABLE, OFFLINE }

/**
 * One of my feeds as last read: its [timeline] from the last good read, if any, as of its [FeedTimeline.asOf]
 * ("History not available, as of 1209"), and the [failure] of the last read since, if any; whether an older read for
 * Timelines is [reading], asked for or under way, and why the last one left older changes out, if it did ([older]).
 * Counts only in [toString].
 */
data class FeedState(
    val feed: ListedFeed,
    val timeline: FeedTimeline? = null,
    val failure: ReadOutcome? = null,
    val older: ReadOutcome? = null,
    val reading: Boolean = false,
) {
    override fun toString(): String = "FeedState(${timeline?.rows?.size ?: 0} rows, $failure)"

    /**
     * The line over the timeline, a TAK server [connected] or not, for Timelines reaching [history] back: offline with
     * none, as ATAK shows it; not available after a failed read, or before a good one; else whole where it reaches that
     * far, reading while an older read is under way, capped where a cap or the last older read left older changes out,
     * else recent.
     */
    fun line(
        connected: Boolean,
        history: TimelineHistory,
    ): TimelineLine =
        when {
            !connected -> TimelineLine.OFFLINE
            failure != null || timeline == null -> TimelineLine.NOT_AVAILABLE
            timeline.reaches(history.ms) -> TimelineLine.WHOLE
            reading -> TimelineLine.READING
            timeline.capped || older != null -> TimelineLine.CAPPED
            else -> TimelineLine.RECENT
        }

    /**
     * Whether Timelines reaching [history] back reach past what its timeline holds, so its lane may read older history
     * ([MyFeeds.askOlder]) and unfolds to, though it shows no change: never with no timeline.
     */
    fun readsBack(history: TimelineHistory): Boolean = timeline?.reaches(history.ms) == false

    companion object {
        /** A feed not mine read once, on a tap, at [wall], over the last [secago] seconds: its rows all read, and nothing kept. */
        fun once(
            feed: ListedFeed,
            read: FeedRead<HistoryPage>,
            secago: Long,
            wall: Long,
        ): FeedState =
            FeedState(
                feed,
                read.value?.let { FeedTimeline.of(null, it, secago, emptySet(), null, null, wall) },
                read.outcome.takeIf { read.value == null },
            )
    }
}

/**
 * What this phone itself says of my feeds: the admin's [setup] feed names, Data Sync's [writable] feeds and the feeds my
 * unit is to [follow] (the setup's `feedsFor`), whose subscription only TAK can tell when Data Sync does not write them.
 * [writable] is Data Sync's feed contacts. [left], those of them this device may have left ([FeedReach]), only
 * stop being a contact's reason to be mine: a feed that is mine for another reason, TAK's word that this device
 * subscribes, the setup or a notice in the last 24 h, is read all the same.
 */
class LocalFeeds(
    val setup: Collection<String>,
    val writable: Collection<Feed>,
    val follow: Collection<String> = emptyList(),
    val left: Collection<Feed> = emptyList(),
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
 * - **Older history**, past the background reads' day, only for Timelines ([askOlder]): one read under way at a time
 *   ([nextOlder]), the next once the last is in ([older]), so the rounds and ServerWork's other calls never wait behind
 *   more than one; those not yet sent drop as Timelines close ([dropOlder]).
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

    // By guid, as FeedPoll keeps them: the last read whatever its outcome, the last good one, and the window of the last
    // one that asked too much.
    private val lastAt = HashMap<String, Long>()
    private val goodAt = HashMap<String, Long>()
    private val capped = HashMap<String, Long>()

    // By guid, of older reads: those asked for or under way, those asked for and not yet sent, the oldest first, and the
    // one under way; the window of the last one that asked too much, and how many in a row failed; and why the last one
    // left older changes out, kept after one that stepped down.
    private val reading = HashSet<String>()
    private val olderAsked = LinkedHashMap<String, FeedCall.History>()
    private var olderSent: String? = null
    private val olderCapped = HashMap<String, Long>()
    private val olderFailed = HashMap<String, Int>()
    private val olderWhy = HashMap<String, ReadOutcome>()

    // By guid: the last subscription check, TAK's last answer to one, and when a notice last named each feed (the 16
    // newest) and those it asked to read early.
    private val checkedAt = HashMap<String, Long>()
    private val answers = HashMap<String, Boolean>()
    private val noticed = HashMap<String, Long>()
    private val early = HashSet<String>()

    // By guid: the feeds the first list after the start found mine, while still mine, until each has its first timeline.
    private var started: MutableSet<String>? = null

    /** My feeds, as [historyDue] last found them, each with what was read of it, and how its older reads stand. */
    val feeds: List<FeedState> get() = mine.map { withOlder(states[it.guid] ?: FeedState(it)) }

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

    /**
     * Whether this device [self] made every add of each item that my feeds' timelines hold an add of: by uid, true when
     * each of its adds names [self] as its creator, false when any names another device or none. An item no timeline
     * holds an add of is absent, as one added before they reach is, and so is every item while [self] is unknown. A
     * timeline reaches back a day on a first read, so its earliest add of an item can be this device's later edit of
     * another's: only every add naming it tells that it added the item.
     */
    fun ownAdds(self: String?): Map<String, Boolean> {
        val own = HashMap<String, Boolean>()
        if (self == null || !isUid(self)) return own
        for (feed in mine) {
            for (row in states[feed.guid]?.timeline?.rows.orEmpty()) {
                val change = row.change
                if (change.kind == ContentKind.ADDED) own[change.uid] = change.madeBy(self) && own[change.uid] != false
            }
        }
        return own
    }

    /** [feed]'s timeline was shown, its [rows] as they were: those are read, and none that arrived since. */
    fun read(
        feed: ListedFeed,
        rows: Collection<HistoryRow>,
    ) {
        val state = states[feed.guid] ?: return
        val timeline = state.timeline ?: return
        val keys = rows.mapTo(HashSet()) { it.key }
        states[feed.guid] = state.copy(timeline = timeline.copy(unread = timeline.unread.filterTo(HashSet()) { it.key !in keys }))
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
     * With no server, the list stays due. Returns the feeds the last good list from the same server had and this one
     * does not, on a list read whole with nothing refused and no lookalike ([FeedAccess.INVITE_ONLY]): TAK deleted them,
     * or closed them to this user. None on a first list or after a failed one.
     */
    fun listed(
        read: FeedRead<FeedDirectory>,
        now: Long,
    ): Set<String> {
        listedAt = now.takeUnless { read.outcome == ReadOutcome.NO_SERVER }
        val list = read.value ?: return emptySet()
        val before = directory?.takeIf { it.server == list.server }
        directory = list
        goodListAt = now
        val guids = list.feeds.mapTo(HashSet()) { it.guid }
        for (keys in reads() + listOf(checkedAt.keys, answers.keys, noticed.keys)) keys.retainAll(guids)
        return before?.feeds.orEmpty().mapTo(LinkedHashSet()) { it.name }.filterTo(LinkedHashSet()) {
            list.access(it) == FeedAccess.INVITE_ONLY
        }
    }

    /**
     * The subscription checks on the last good list: first those of the feeds my unit is to follow that Data Sync does
     * not write ([LocalFeeds.follow]) and TAK did not say this device is in, the longest unchecked first, at most half a
     * round ([FOLLOW_FIRST]); then those of the feeds [local] does not already make mine, those subscribed before first,
     * then the longest unchecked; at most [FeedPoll.MAX_ROUND]. So my unit's feeds never take a whole round from the
     * others, and every one of them is asked within two lists. Only a `false` answer can be trusted: TAK keeps the
     * subscription of a device that left a feed in Data Sync, so a `true` says only that TAK holds one.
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
        noticed.values.removeAll { wall - it !in 0 until NOTICED_MS }
        val named = list.feeds.filter { it.guid in noticed }.sortedByDescending { noticed[it.guid] }
        val subscribed = answers.filterValues { it }.keys
        mine =
            (
                list.mine(
                    subscribed,
                    local.setup,
                    local.writable - local.left.toSet(),
                    emptySet(),
                ) + named
            ).distinct().take(FeedPoll.MAX_ROUND)
        val guids = mine.mapTo(HashSet()) { it.guid }
        started = started?.apply { retainAll(guids) } ?: HashSet(guids)
        for (keys in reads()) keys.retainAll(guids)
        if (!FeedPoll.listFresh(goodListAt, now)) return emptyList()
        val first = FeedPoll.due(mine.filter { it.guid in early }, lastAt, FeedPoll.INBOX_MS, now)
        return (first + FeedPoll.due(mine, lastAt, interval, now)).distinct().take(FeedPoll.MAX_ROUND)
    }

    /** How far back [feed]'s history read at [now] goes, in seconds. */
    fun secago(
        feed: ListedFeed,
        now: Long,
    ): Long = FeedPoll.secago(goodAt[feed.guid], capped[feed.guid], now)

    /**
     * [feed]'s history read of [secago] seconds at [now] went as [read]: a page joins its timeline, with this device
     * ([self]) and the items a notice named never unread, and tells the map labels; a failure is kept beside the last
     * timeline. A read over its cap ends the timeline, and a page read stepped down after one that asked too much
     * ([FeedPoll.tooMuch]) starts a new one, since neither reaches back to it; a day's read, which may have been cut to a
     * day after a gap, holds every change only back to its own reach. A timeline that holds less than the day the reads
     * ask for is [FeedTimeline.capped], as only a cap makes one. The first page of a feed the first list after the start
     * found mine gives what changed since ODMain [lastRan] unread. The rows the page gave.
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
        val stepped = guid in capped // asked less than reaching back to the last timeline takes
        if (FeedPoll.isGood(read.outcome, secago)) {
            goodAt[guid] = now
            capped.remove(guid)
        } else if (FeedPoll.tooMuch(read.outcome, secago, 0)) {
            capped[guid] = secago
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
        val timeline = FeedTimeline.of(old.takeUnless { stepped }, page, secago, named, self, since, wall, secago < FeedPoll.DAY_S)
        states[guid] = FeedState(feed, timeline.takeIf { it.reaches(FeedPoll.DAY_S * 1_000) } ?: timeline.copy(capped = true))
        tags.listed(feed.name, page.rows, wall)
        return page.rows.size
    }

    /**
     * Asks for an older read of my feed [feed] for Timelines reaching [history] back, at [wall], as far back as
     * [FeedPoll.older] lets, its lane reading until [older] takes how it went: whether one was due. None is where one is
     * asked for or under way, the feed has no timeline or its last read failed, a cap cut its timeline or stepped its
     * background reads down, so a longer read would only be cut again, no choice is left, or the read would reach no
     * further back than the timeline holds.
     */
    fun askOlder(
        feed: ListedFeed,
        history: TimelineHistory,
        wall: Long,
    ): Boolean {
        val guid = feed.guid
        if (guid in reading || guid in capped) return false
        val state = states[guid]?.takeIf { it.failure == null } ?: return false
        val timeline = state.timeline?.takeUnless { it.capped } ?: return false
        val secago = FeedPoll.older(history, olderCapped[guid])?.takeIf { wall - it * 1_000 < timeline.from } ?: return false
        reading.add(guid)
        olderAsked[guid] = FeedCall.History(feed, secago)
        return true
    }

    /** The older read to send now, the one asked for first, or null while one is under way or none is asked for. */
    fun nextOlder(): FeedCall.History? {
        if (olderSent != null) return null
        val call = olderAsked.values.firstOrNull() ?: return null
        olderAsked.remove(call.feed.guid)
        olderSent = call.feed.guid
        return call
    }

    /** Timelines closed: the older reads asked for and not yet sent are dropped; one under way still comes in. */
    fun dropOlder() {
        for (guid in olderAsked.keys) reading.remove(guid)
        olderAsked.clear()
    }

    /**
     * [feed]'s older read of [secago] seconds at [wall], sent as [nextOlder] gave it, went as [read]: a page joins its
     * timeline as a history read's does, the rows older than it held arriving read, and tells the map labels; any
     * failure leaves the timeline as it was. One that asked too much ([FeedPoll.tooMuch]), over its cap or the second in
     * a row that failed ([FeedPoll.failed]), has the next ask less. Its lane says why older changes are not shown
     * ([FeedState.older]) until one reads as far as asked. The rows the page gave; none for a read not sent, or of a
     * feed no longer mine. The next may then be sent.
     */
    fun older(
        feed: ListedFeed,
        read: FeedRead<HistoryPage>,
        secago: Long,
        self: String?,
        wall: Long,
    ): Int {
        val guid = feed.guid
        if (olderSent != guid) return 0
        olderSent = null
        if (!reading.remove(guid)) return 0
        val failed = FeedPoll.failed(read.outcome, olderFailed[guid] ?: 0)
        val down = FeedPoll.tooMuch(read.outcome, secago, failed)
        if (down) olderCapped[guid] = secago
        if (failed > 0 && !down) olderFailed[guid] = failed else olderFailed.remove(guid)
        val page = read.value
        if (page == null) {
            olderWhy[guid] = read.outcome
            return 0
        }
        if (guid !in olderCapped) olderWhy.remove(guid)
        val state = states[guid] ?: FeedState(feed)
        val named = page.rows.mapNotNullTo(HashSet()) { r -> r.change.uid.takeIf { tags[it] != null } }
        states[guid] = state.copy(timeline = FeedTimeline.of(state.timeline, page, secago, named, self, null, wall))
        tags.listed(feed.name, page.rows, wall)
        return page.rows.size
    }

    // [state] with how its older reads stand.
    private fun withOlder(state: FeedState): FeedState {
        val guid = state.feed.guid
        val reads = guid in reading
        return if (reads || guid in olderWhy) state.copy(older = olderWhy[guid], reading = reads) else state
    }

    // What this keeps of each feed's reads, by guid.
    private fun reads(): List<MutableSet<String>> =
        listOf(
            states.keys,
            lastAt.keys,
            goodAt.keys,
            capped.keys,
            early,
            reading,
            olderAsked.keys,
            olderCapped.keys,
            olderFailed.keys,
            olderWhy.keys,
        )

    // The listed feeds my unit is to follow that Data Sync does not write: only TAK can tell whether this device is in
    // one. Names compare exactly, as the check of them does.
    private fun toFollow(
        list: FeedDirectory,
        local: LocalFeeds,
    ): List<ListedFeed> = list.feeds.filter { f -> f.name in local.follow && local.writable.none { it.matches(f.server, f.name) } }

    // A feed's read went [outcome]: no server, or a feed TAK no longer has, makes the list due.
    private fun relist(outcome: ReadOutcome) {
        if (outcome == ReadOutcome.NO_SERVER || outcome.feedGone) listedAt = null
    }

    private companion object {
        // The most of a list round's checks my unit's feeds to follow go first in.
        const val FOLLOW_FIRST = FeedPoll.MAX_ROUND / 2

        // How long a notice makes a feed mine: a day, whatever the window a read asks for.
        const val NOTICED_MS = 24 * 60 * 60_000L
    }
}
