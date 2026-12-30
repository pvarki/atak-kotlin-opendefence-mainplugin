package fi.opendefence.atak.main.server

import android.os.SystemClock
import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.inbox.FeedCall
import fi.opendefence.atak.main.core.inbox.FeedPoll
import fi.opendefence.atak.main.core.inbox.FeedRounds
import fi.opendefence.atak.main.core.inbox.FeedState
import fi.opendefence.atak.main.core.inbox.LocalFeeds
import fi.opendefence.atak.main.core.inbox.MyFeeds
import fi.opendefence.atak.main.core.inbox.TimelineHistory
import fi.opendefence.atak.main.core.send.FeedReach
import fi.opendefence.atak.main.core.send.FeedRead
import fi.opendefence.atak.main.core.send.FeedTags
import fi.opendefence.atak.main.core.send.ListedFeed
import fi.opendefence.atak.main.core.send.ReadOutcome
import fi.opendefence.atak.main.send.DataSyncFeeds

/**
 * Reads my feeds from the bound TAK server: [FeedRounds] names each read, which runs on
 * [ServerWork], one at a time; each next one is asked for on the map's thread. A tick every 15 s tells it whether a
 * server is connected; the Inbox opening, a catch-up copy waiting for the history ([caughtUp]) and TAK's change notices
 * ask for a round. Those reads ask for a day at most; Timelines alone ask for older history ([readOlder]), one read under
 * way at a time beside the rounds' one, each told to [onOlder] as it comes in, and read a feed not mine on a tap
 * ([readOnce]). No server listener, as in SetupSync: ATAK hands its listeners a server's stored passwords. Logs counts
 * only.
 */
internal class FeedReader(
    private val calls: TakServerCalls,
    private val work: ServerWork,
    settings: Settings,
    tags: FeedTags,
    reach: FeedReach,
    /** When ODMain last ran here, epoch milliseconds, if known: what my feeds changed since then arrives unread. */
    lastRan: Long?,
    private val log: PluginLog,
) {
    // My feeds, with the admin's setup feeds, Data Sync's writable ones and my unit's feeds to follow, read once a round.
    private val rounds =
        FeedRounds(MyFeeds(tags, lastRan)) {
            val setup = settings.inUse()
            val writable = DataSyncFeeds.writable()
            LocalFeeds(
                setup.sendTo.feeds,
                writable,
                setup.feedsFor(settings.myUnitId()).map { it.name },
                reach.left(writable),
            )
        }

    /** My feeds and the others listed, with what was read of them: the map's thread only. */
    val mine: MyFeeds get() = rounds.mine

    /** Whether ATAK has a TAK server connected now. */
    val connected: Boolean get() = CotMapComponent.getInstance()?.isServerConnected == true

    /** Told on the map's thread after a round whose history gave rows: the map labels follow. */
    var onRead: (() -> Unit)? = null

    /** Told on the map's thread after every round: the timelines on screen follow. */
    var onRound: (() -> Unit)? = null

    /**
     * Told on the map's thread after every round: the feeds whose history came, by name, and those TAK no longer has (a
     * history read answered 404 or 410, or a good list of the same server left them out), each with when its read was
     * sent (monotonic milliseconds), which orders it against a removal.
     */
    var onHistory: ((Map<String, Long>, Map<String, Long>) -> Unit)? = null

    /**
     * Told on the map's thread as each older read comes in, whichever opening of Timelines asked for it: the Timelines
     * open then, if any, follow.
     */
    var onOlder: (() -> Unit)? = null

    private var stopped = true
    private var read = 0
    private var rows = 0
    private var failed = 0
    private var askedAt: Long? = null // when a waiting catch-up copy last asked for a round, monotonic milliseconds

    private val tick =
        object : Runnable {
            override fun run() {
                if (rounds.tick(connected, elapsed())) step()
                MapView.getMapView()?.postDelayed(this, TICK_MS)
            }
        }

    fun start() {
        stopped = false
        MapView.getMapView()?.postDelayed(tick, START_MS)
    }

    fun stop() {
        stopped = true
        MapView.getMapView()?.removeCallbacks(tick)
        onRead = null
        onRound = null
        onHistory = null
        onOlder = null
    }

    /** The Inbox opened: my feeds read a minute ago or more are read now. */
    fun inboxOpened() {
        if (!stopped && rounds.opened()) step()
    }

    /**
     * A catch-up copy waits for my feeds' history: they are read as the Inbox's opening reads them, but asked for once a
     * minute at most, so a flood of copies makes one round; those that wait on are settled at the tick.
     */
    fun caughtUp() {
        val now = elapsed()
        if (stopped || askedAt?.let { now - it in 0 until FeedPoll.INBOX_MS } == true) return
        askedAt = now
        inboxOpened()
    }

    /**
     * A listed feed not mine, read once on the user's tap, as far back as Timelines reach ([history]): [then] gets it on
     * the map's thread, all read, kept nowhere, and it tells no map label.
     */
    fun readOnce(
        feed: ListedFeed,
        history: TimelineHistory,
        then: (FeedState) -> Unit,
    ) {
        if (stopped) return
        val secago = history.seconds
        work.run({ calls.feedChanges(feed, secago) }, FeedRead(ReadOutcome.NO_ANSWER)) { read ->
            log.info("feed history: a feed not mine read once, ${read.outcome}, ${read.value?.rows?.size ?: 0} rows")
            if (!stopped) then(FeedState.once(feed, read, secago, System.currentTimeMillis()))
        }
    }

    /**
     * My feed [feed]'s older history for its lane in Timelines, as far back as [history] lets, where one is due
     * ([MyFeeds.askOlder]): read now, or once those asked for before it are in, one at a time; [onOlder] is told as each
     * comes in. Whether one was asked for.
     */
    fun readOlder(
        feed: ListedFeed,
        history: TimelineHistory,
    ): Boolean {
        if (stopped || !connected || !rounds.mine.askOlder(feed, history, System.currentTimeMillis())) return false
        older()
        return true
    }

    /** Timelines closed: the older reads they asked for and not yet sent are not sent; one under way still comes in. */
    fun dropOlder() = rounds.mine.dropOlder()

    /** TAK's change notice from [server] named [feed]: a listed feed is read early. */
    fun noticed(
        feed: String,
        server: String,
    ) {
        if (!stopped && rounds.noticed(server, feed, System.currentTimeMillis())) step()
    }

    // Sends the next older read, unless one is under way: the next once it is in.
    private fun older() {
        val call = rounds.mine.nextOlder() ?: return
        work.run({ calls.feedChanges(call.feed, call.secago) }, FeedRead(ReadOutcome.NO_ANSWER)) { read ->
            val rows = rounds.mine.older(call.feed, read, call.secago, MapView.getDeviceUid(), System.currentTimeMillis())
            log.info("feed history: an older read of ${call.secago / DAY_S} days, ${read.outcome}, $rows rows")
            if (rows > 0) onRead?.invoke()
            if (!stopped) {
                onOlder?.invoke()
                older()
            }
        }
    }

    // Sends the round's next read, or ends it.
    private fun step() {
        when (val call = rounds.next(elapsed(), System.currentTimeMillis())) {
            null -> {
                end()
            }

            is FeedCall.Listing -> {
                val sentAt = elapsed() // a feed this list leaves out was gone by this time
                work.run({ calls.readableFeeds(call.known) }, FeedRead(ReadOutcome.NO_ANSWER)) { list ->
                    rounds.listed(list, elapsed(), sentAt)
                    step()
                }
            }

            is FeedCall.Check -> {
                work.run({ calls.isSubscribed(call.feed) }, FeedRead(ReadOutcome.NO_ANSWER)) { check ->
                    rounds.checked(call.feed, check, elapsed())
                    step()
                }
            }

            is FeedCall.History -> {
                val sentAt = elapsed() // the read goes at this time or later: only a removal before it is in what it says
                work.run({ calls.feedChanges(call.feed, call.secago) }, FeedRead(ReadOutcome.NO_ANSWER)) { history ->
                    read++
                    if (history.outcome != ReadOutcome.OK) failed++
                    val self = MapView.getDeviceUid()
                    rows += rounds.history(call, history, self, elapsed(), System.currentTimeMillis(), sentAt)
                    step()
                }
            }
        }
    }

    private fun end() {
        if (read > 0) log.info("feed history: ${rounds.mine.feeds.size} of my feeds, $read read, $rows rows, $failed failed")
        if (rows > 0) onRead?.invoke()
        val feeds = rounds.takeFeeds()
        onHistory?.invoke(feeds.read, feeds.gone)
        onRound?.invoke()
        read = 0
        rows = 0
        failed = 0
    }

    private fun elapsed() = SystemClock.elapsedRealtime()

    private companion object {
        const val TICK_MS = 15_000L
        const val START_MS = 10_000L
        const val DAY_S = 86_400L
    }
}
