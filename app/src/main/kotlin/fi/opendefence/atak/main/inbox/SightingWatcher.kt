package fi.opendefence.atak.main.inbox

import android.os.SystemClock
import com.atakmap.android.contact.Contacts
import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.maps.MapEvent
import com.atakmap.android.maps.MapEventDispatcher
import com.atakmap.android.maps.MapGroup
import com.atakmap.android.maps.MapItem
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.PointMapItem
import com.atakmap.android.maps.Polyline
import com.atakmap.coremap.maps.time.CoordinatedTime
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.Timings
import fi.opendefence.atak.main.core.inbox.AlertRouting
import fi.opendefence.atak.main.core.inbox.Author
import fi.opendefence.atak.main.core.inbox.Change
import fi.opendefence.atak.main.core.inbox.Connection
import fi.opendefence.atak.main.core.inbox.FeedInbox
import fi.opendefence.atak.main.core.inbox.FeedState
import fi.opendefence.atak.main.core.inbox.FirstCopies
import fi.opendefence.atak.main.core.inbox.Fix
import fi.opendefence.atak.main.core.inbox.Friendly
import fi.opendefence.atak.main.core.inbox.GapKind
import fi.opendefence.atak.main.core.inbox.Ground
import fi.opendefence.atak.main.core.inbox.Inbox
import fi.opendefence.atak.main.core.inbox.Incoming
import fi.opendefence.atak.main.core.inbox.Level
import fi.opendefence.atak.main.core.inbox.MadeSet
import fi.opendefence.atak.main.core.inbox.MineNotice
import fi.opendefence.atak.main.core.inbox.MyFeeds
import fi.opendefence.atak.main.core.inbox.NotMarks
import fi.opendefence.atak.main.core.inbox.Origin
import fi.opendefence.atak.main.core.inbox.OwnPosts
import fi.opendefence.atak.main.core.inbox.OwnSends
import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.inbox.Post
import fi.opendefence.atak.main.core.inbox.PostClear
import fi.opendefence.atak.main.core.inbox.ReadSet
import fi.opendefence.atak.main.core.inbox.Received
import fi.opendefence.atak.main.core.inbox.ReceivedRow
import fi.opendefence.atak.main.core.inbox.SentSet
import fi.opendefence.atak.main.core.inbox.Shape
import fi.opendefence.atak.main.core.inbox.Sighting
import fi.opendefence.atak.main.core.inbox.Situation
import fi.opendefence.atak.main.core.inbox.UnreadSet
import fi.opendefence.atak.main.core.item.ImportFrom
import fi.opendefence.atak.main.core.item.MetaKeys
import fi.opendefence.atak.main.core.item.Observation
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.relevance.LabelStatus
import fi.opendefence.atak.main.core.relevance.lifetimeMs
import fi.opendefence.atak.main.core.send.Carriers
import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.FeedChange
import fi.opendefence.atak.main.core.send.FeedTags
import fi.opendefence.atak.main.core.send.HistoryRow
import fi.opendefence.atak.main.core.send.OwnLines
import fi.opendefence.atak.main.core.send.OwnRequests
import fi.opendefence.atak.main.core.send.madeBy
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.toCanonical
import fi.opendefence.atak.main.marker.authorFacts
import com.atakmap.android.maps.Shape as MapShape

/**
 * Feeds the Inbox from ATAK's map. Map events make an update immediate; one tick every [TICK_MS] is the source of
 * truth: it reads the map again, my position, my unit's ground, ageing and the connection. ATAK's import event tells a
 * copy from the network apart from a change made on this device, so a mark I sent and then edit here never reads as
 * someone else's report. A mark someone else placed ([Incoming]) that came from the network is Received: through its
 * feed, or directly ([FeedInbox]), as is what only my feeds' history holds of one ([Received]); a device's position
 * never is, and once ATAK's contacts name the device, its next positions stop on the event thread. What came directly
 * survives a restart in the seen log ([SeenStore]), with the spans no TAK server was connected, and Received's unread
 * rows from a feed in the unread set ([UnreadSet]), for the bound server: a row comes back, quietly, as ATAK puts its
 * mark back, so a copy from the network after that counts as any other; else once a read of the map finds its mark or a
 * copy of it comes.
 * Everything runs on the map's thread, and an event from another thread is handed there. It only reads: nothing is
 * sent, and the log carries counts, never uids, names or positions.
 */
internal class SightingWatcher(
    private val settings: Settings,
    private val log: PluginLog,
    /** The logged timings ([Timings]): told of the first copy of each ODMain mark someone else sent. */
    private val timings: Timings,
    /**
     * What TAK's change notices last said about each item: which feed it came through, a display hint. The watcher adds
     * what Data Sync's catch-up fetched, for the map labels.
     */
    val tags: FeedTags,
    /** My feeds' history: what it holds of others' marks is Received too, read as Received's rows are. */
    val history: MyFeeds,
    /** What came directly, kept across restarts: it is written at the tick and at stop. */
    private val store: SeenStore,
    /** The bound TAK server's connect string, or null: Received's unread rows kept over a restart are that server's. */
    private val server: () -> String?,
    /** Whether a uid is one of my marks: never a row from a feed. */
    private val mine: (String) -> Boolean,
    /** The fire requests this device made: their rows under Sent. */
    private val asks: OwnRequests,
    /** The words a Sent row shows in place of its state word ([OwnLines]), in the language the Inbox is shown in. */
    private val lines: () -> OwnLines,
) {
    /** What the Inbox's views hear. */
    interface Listener {
        /** The rows, the badge or the status changed. */
        fun changed()

        /** The report or post [key] offers an alert of [level]. */
        fun raised(
            key: String,
            level: Level,
        )
    }

    private val read: ReadSet
    private val sent: SentSet
    private val made: MadeSet
    private val own: OwnSends
    private var savedRead: String
    private var savedUnread = ""

    /** The Inbox itself; only this watcher and the views on the map's thread touch it. */
    val inbox: Inbox

    // Received's unread rows from a feed, as the file read back at start left them, for the bound server.
    private val unreadBack = UnreadSet.parse(settings.inboxUnread(), server(), System.currentTimeMillis())

    /** What others sent, beside the bands: Received, through a feed or directly, the catch-up fold and FOR YOU's notices. */
    val feeds = FeedInbox(store.seen, unreadBack.value)

    // The marks the seen log or the unread set read back says were rows: each live one's row comes back as ATAK puts
    // its saved mark back, before a copy from the network can change it; else once a read of the map finds it, or a
    // copy comes.
    private val restoring = store.seen.entries.mapTo(HashSet(unreadBack.value.uids)) { it.uid }

    // The same uids for the event thread, which lets ATAK's put-back of each through: a copy, never changed.
    private val logged: Set<String> = HashSet(restoring)

    /** Whether a TAK server is connected, as of the last tick. */
    val connection = Connection()

    /** My unit's area and my sub-units' ground, as of the last tick. */
    var ground: Ground = Ground.NONE
        private set

    var listener: Listener? = null

    /** When this watcher began, epoch milliseconds: what came before it is not Received's, but for my feeds' history. */
    val since = System.currentTimeMillis()

    /** Data Sync's catch-up fetched an item: its map label now says it is in a feed. */
    var onCaughtUp: (() -> Unit)? = null

    /** A catch-up copy began to wait for my feeds' history to show who added it: an early round reads it. */
    var onWaiting: (() -> Unit)? = null

    // The uids the Inbox holds, for the event thread: a copy, replaced whole.
    @Volatile private var known: Set<String> = emptySet()

    // The devices found among the uids that came, for the event thread.
    private val notMarks = NotMarks()

    // The carriers found on the map ([isCarrier]), for my feeds' history, which has no metadata to tell them by.
    private val carriers = NotMarks()

    // The posts of this device's own requests as the Inbox holds them.
    private val ownPosts: OwnPosts

    // The alerts of first copies ATAK added before their import said how they came.
    private val firsts = FirstCopies()
    private var stopped = true
    private var refused = 0
    private var dropped = 0
    private var orphans = 0
    private var overflowed = 0
    private var leftOut = 0
    private var waitedOut = 0

    init {
        val readText = settings.inboxRead()
        val parsedRead = ReadSet.parse(readText)
        val parsedSent = SentSet.parse(settings.inboxSent())
        val parsedMade = MadeSet.parse(settings.inboxMade())
        if (parsedRead.skipped + parsedSent.skipped + parsedMade.skipped + unreadBack.skipped > 0) {
            log.audit(
                "inbox skipped ${parsedRead.skipped} read, ${parsedSent.skipped} sent, ${parsedMade.skipped} made " +
                    "and ${unreadBack.skipped} unread lines it had kept",
            )
        }
        read = parsedRead.value
        sent = parsedSent.value
        made = parsedMade.value
        savedRead = readText.orEmpty()
        own = OwnSends(sent, made, mine)
        inbox = Inbox(read)
        ownPosts = OwnPosts(inbox)
    }

    private val events =
        object : MapEventDispatcher.MapEventDispatchListener {
            override fun onMapEvent(event: MapEvent) {
                val item = event.item ?: return
                val uid = item.uid ?: return
                val from = event.extras?.getString(ImportFrom.KEY)
                if (event.type == MapEvent.ITEM_PERSIST) {
                    // ATAK saved a change, as its details do on close, a rename too: Received's row only, never the bands.
                    // ATAK saves a copy from the network with its import's from, which stops it here.
                    if (uid !in known || !ImportFrom.isLocalSave(from, uid)) return
                    MapView.getMapView()?.post(
                        object : Runnable {
                            override fun run() = changedHere(item, System.currentTimeMillis())
                        },
                    )
                    return
                }
                val removed = event.type == MapEvent.ITEM_REMOVED
                val catchUp = event.type == MapEvent.ITEM_IMPORTED && ImportFrom.isCatchUp(from, uid)
                val imported = event.type == MapEvent.ITEM_IMPORTED && ImportFrom.isNetwork(from, uid)
                val restored = event.type == MapEvent.ITEM_IMPORTED && ImportFrom.isRestore(from, uid)
                val added = event.type == MapEvent.ITEM_ADDED || event.type == MapEvent.ITEM_REFRESH
                // A flood of positions stops here, before anything is copied: only enemy candidates, items held, ATAK's
                // put-back of a mark the seen log holds, what Data Sync fetched after offline time, and marks from the
                // network not found to be a device's go on.
                val held = uid in known
                val back = restored && uid in logged
                val how = item.getMetaString(MetaKeys.HOW, null)
                if (!Incoming.passes(item.type.orEmpty(), how, held, back, removed, catchUp, imported, uid in notMarks)) return
                MapView.getMapView()?.post(
                    object : Runnable {
                        override fun run() = if (removed) gone(uid) else seen(item, imported, catchUp, restored, added)
                    },
                )
            }
        }

    // Lets go the first copies no import followed in time ([FirstCopies]): each raised as a live arrival.
    private val release =
        object : Runnable {
            override fun run() {
                if (stopped) return
                val due = firsts.due(SystemClock.elapsedRealtime())
                if (due.isNotEmpty() && after(due.associateWith { Change.RAISED })) listener?.changed()
            }
        }

    private val tick =
        object : Runnable {
            override fun run() {
                update(fromMap = false)
                MapView.getMapView()?.postDelayed(this, TICK_MS)
            }
        }

    // Notes the new items made here that no import followed in time ([OwnSends.made]), so they stay mine after a restart.
    private val madeHere =
        object : Runnable {
            override fun run() {
                if (stopped || !own.made(SystemClock.elapsedRealtime(), System.currentTimeMillis())) return
                settings.setInboxMade(made.format())
            }
        }

    /** Listens, then builds the Inbox from the map once: nothing ATAK puts back meanwhile falls between the two. */
    fun start() {
        stopped = false
        val dispatcher = MapView.getMapView()?.mapEventDispatcher
        EVENTS.forEach { dispatcher?.addMapEventListener(it, events) }
        update(fromMap = true)
        MapView.getMapView()?.postDelayed(tick, TICK_MS)
    }

    fun stop() {
        stopped = true
        MapView.getMapView()?.removeCallbacks(tick)
        MapView.getMapView()?.removeCallbacks(release)
        val dispatcher = MapView.getMapView()?.mapEventDispatcher
        EVENTS.forEach { dispatcher?.removeMapEventListener(it, events) }
        MapView.getMapView()?.removeCallbacks(madeHere)
        saveRead()
        val now = System.currentTimeMillis()
        connection.offlineFor(SystemClock.elapsedRealtime())?.let { feeds.seen.gap(now - it, now, GapKind.OFFLINE) }
        store.stop()
    }

    /** A round of my feeds' history ended: the catch-up copies waiting for it are settled now, not at the next tick. */
    fun historyRead() {
        if (!stopped && settle(System.currentTimeMillis())) listener?.changed()
    }

    /**
     * The rows of this device's own fire requests ([OwnRequests]) under Sent changed, or one lapsed: each is posted in
     * the Inbox ODMain's own way, and one that left is cleared. The request [fresh] was just made and is read; the one
     * [answered] just came an answer, so it is unread once more.
     */
    fun asksChanged(
        fresh: String? = null,
        answered: String? = null,
    ) {
        if (stopped) return
        val now = System.currentTimeMillis()
        val rows = asks.rows(now)
        if (ownPosts.sync(rows, lines(), now, fresh, answered)) listener?.changed()
    }

    /**
     * A source's post [p], its nonce already checked: held in the Inbox, an urgent one that needs me alerting as a close
     * enemy does. The log never carries a title, a line or an id.
     */
    fun posted(p: Post) {
        if (stopped) return
        val change = inbox.post(p, System.currentTimeMillis())
        if (change == Change.IGNORED) return
        after(mapOf(p.key to change))
        listener?.changed()
    }

    /** A source's clear [c], its nonce already checked: the row leaves the Inbox and the badge. */
    fun cleared(c: PostClear) {
        if (stopped) return
        if (inbox.clear(c.source, c.id) == Change.REMOVED) listener?.changed()
    }

    /** This device placed the mark [uid]: its echo on the map is mine, and never an alert. */
    fun sent(uid: String) {
        own.sent(uid, System.currentTimeMillis(), SystemClock.elapsedRealtime())
        settings.setInboxSent(sent.format())
    }

    /** Whether this device sent or made [uid], as the saved sets say: with my marks, what makes a mark mine. */
    fun sentHere(uid: String): Boolean = uid in sent || uid in made

    /** Marks [keys] read, tapped or long enough on screen, wherever they are listed, and saves the read set. */
    fun markRead(keys: Collection<String>) {
        val feed = feeds.markRead(keys)
        val told = history.markRead(keys.toSet()).isNotEmpty()
        if (!inbox.markRead(keys) && !feed && !told) return
        saveRead()
        listener?.changed()
    }

    /**
     * Received, newest first: what others sent, through a feed or directly, and what only my feeds'
     * history holds of others' marks of the last day; measured from my fix, its units those [orbat] has.
     */
    fun received(orbat: Orbat): List<ReceivedRow> =
        Received.rows(
            feeds.rows(emptySet()) + feeds.caughtUp(),
            history.feeds,
            tags,
            fix()?.point,
            { orbat.unit(it) != null },
            ::contact,
            ::mineOrSent,
            MapView.getDeviceUid(),
            System.currentTimeMillis(),
            feeds.waiting(),
            ::carrier,
        )

    /**
     * The row of [uid] as my feeds' history, as it stands now, and the timeline [from] which its card opened, a feed not
     * mine, hold it, for its card when no list has it ([Received.find]); null when none holds it.
     */
    fun held(
        uid: String,
        from: FeedState?,
    ): ReceivedRow? {
        val feeds = (history.feeds + listOfNotNull(from)).distinctBy { it.feed.guid }
        return Received.find(uid, feeds, fix()?.point, ::contact, ::mineOrSent, MapView.getDeviceUid(), ::carrier)
    }

    /**
     * Who added the item [uid], as the Inbox gives it: its row of [received]'s author, else what my feeds' history, or
     * the timeline [from] it is on, says ([held]); none where neither knows it.
     */
    fun author(
        uid: String,
        from: FeedState?,
        received: List<ReceivedRow>,
    ): Author? = received.firstOrNull { it.key == uid }?.author ?: held(uid, from)?.author

    /**
     * Who added each item, as [author] gives it, to look up many at once: its row of [received]'s author, else what my
     * feeds' history and the timelines [states] hold ([Received.authors]).
     */
    fun authors(
        received: List<ReceivedRow>,
        states: List<FeedState>,
    ): (String) -> Author? {
        val feeds = (history.feeds + states).distinctBy { it.feed.guid }
        return Received.authors(received, feeds, ::contact, ::mineOrSent, MapView.getDeviceUid())
    }

    /** The item [uid]'s shape on the map now, as the Inbox reads it, untrusted; none when it is not there. */
    fun shape(uid: String): Shape? =
        MapView
            .getMapView()
            ?.rootGroup
            ?.deepFindUID(uid)
            ?.let { item -> points(item)?.let { Shape(it, closed(item)) } }

    /**
     * Whether the item [uid] carries a fire request or an answer, or is a card a family plugin hides: by its uid, or
     * found so on this map since ODMain started. My feeds' history lists it nowhere, whatever its type.
     */
    fun carrier(uid: String): Boolean = uid in carriers || Carriers.isCarrierUid(uid)

    // ATAK's contact name for the device [uid], raw: the resolver and `:app` pass it through NetText.
    private fun contact(uid: String): String? = Contacts.getInstance()?.getContactByUuid(uid)?.name

    // Whether [uid] is one of my marks, or this device sent it.
    private fun mineOrSent(uid: String): Boolean = mine(uid) || sentHere(uid)

    /**
     * Received's rows [keys] read at once, by its [✓ n] ([Received.toMark]): what came and my feeds' history of it.
     * What it read, for [unreadReceived]: the keys still unread, and my feeds' history rows.
     */
    fun readReceived(keys: Set<String>): Pair<Set<String>, List<HistoryRow>> {
        val read = keys.filterTo(HashSet()) { feeds[it]?.unread == true }
        feeds.markRead(read)
        val rows = history.markRead(keys)
        rows.mapTo(read) { it.change.uid }
        if (read.isNotEmpty()) listener?.changed()
        return read to rows
    }

    /** Undoes [readReceived] of [keys], which read my feeds' history [rows]. */
    fun unreadReceived(
        keys: Set<String>,
        rows: List<HistoryRow>,
    ) {
        feeds.markUnread(keys)
        history.markUnread(rows)
        listener?.changed()
    }

    /** The catch-up fold was opened: its unit leaves the badge. */
    fun foldOpened() {
        if (feeds.foldOpened()) listener?.changed()
    }

    /**
     * TAK's change notice [change] at [now], a display hint: a mark that arrived waiting for it becomes a row of its feed,
     * and one that came directly moves to its feed; one already on my map before its notice, as when a feed is copied or
     * caught up, waits for my feeds' history like a catch-up copy ([FeedInbox]), and an early round reads it; one not here
     * yet is awaited 30 s. An item on my map that is not a mark is not the Inbox's, and neither is one this device made, as
     * another plugin here may put an item in a feed.
     */
    fun noticed(
        change: FeedChange,
        now: Long,
    ) {
        if (stopped) return
        val self = MapView.getDeviceUid()
        val added =
            change.changes
                .filter { it.kind == ContentKind.ADDED && !mine(it.uid) && !sentHere(it.uid) && !it.madeBy(self) }
                .map { it.uid }
        val changes = LinkedHashMap<String, Change>()
        var waits = false
        for (uid in added) {
            val item = MapView.getMapView()?.rootGroup?.deepFindUID(uid)
            if (item != null && !isMark(item)) continue
            var result = feeds.tagged(uid, now)
            if (result == Change.IGNORED && item != null) {
                // Taken in just now, it is live; on the map since before, it was copied or caught up: quiet.
                val fresh = FeedInbox.isFresh(item.getMetaLong(MetaKeys.UPDATED, 0L), now)
                val s = read(item, now, mine = false)
                if (s != null) {
                    val held = uid in feeds
                    result = feeds.seen(s, item.remarks, true, !fresh, now, facts(item), ::stillMark)
                    if (!fresh && !held && uid in feeds) waits = true
                }
            }
            changes[uid] = result
        }
        if (after(changes, feed = true)) listener?.changed()
        if (waits) onWaiting?.invoke() // an early round, which may end at once and settle them
    }

    /** FOR YOU's [notice] about a mark of mine; [alert] offers a banner, for a change named by a fresh notice. */
    fun noticed(
        notice: MineNotice,
        alert: Boolean,
    ) {
        if (stopped) return
        feeds.note(notice)
        listener?.changed()
        if (alert) listener?.raised(notice.uid, Level.MY_MARK)
    }

    /** Measures again now, e.g. after ENEMY NEAR ME or my unit changed: what now qualifies joins the list. */
    fun refresh() {
        if (!stopped) update(fromMap = false)
    }

    /** Where I am and what counts, now. */
    fun situation(now: Long = System.currentTimeMillis()): Situation =
        Situation(fix(), ground.area, now, settings.inboxRadius(), lifetimeMs(settings.staleHours()))

    /**
     * My position from ATAK's self marker; null without a fix. ATAK marks both a position set by hand and the last point
     * it keeps when GPS is lost `h-e`.
     */
    fun fix(): Fix? {
        val self = MapView.getMapView()?.selfMarker ?: return null
        val point = self.point ?: return null
        if (!point.isValid || (point.latitude == 0.0 && point.longitude == 0.0)) return null
        return Fix(point.latitude, point.longitude, noGps = self.getMetaString(MetaKeys.HOW, null) == NO_GPS)
    }

    // A copy from an event: [imported] when ATAK took it in from the network, [catchUp] when Data Sync fetched it,
    // [restored] when ATAK put back what it saved, [added] when ATAK added or refreshed it, which it also does while it
    // imports an item from the network: a mark the seen log brings back is read now, as ATAK saved it. The bands take it
    // first, so Received never alerts for a change a band alerted for.
    private fun seen(
        item: MapItem,
        imported: Boolean,
        catchUp: Boolean,
        restored: Boolean,
        added: Boolean,
    ) {
        val uid = item.uid ?: return
        if (stopped) return
        val now = System.currentTimeMillis()
        if (restored && uid in restoring) after(mapOf(uid to restore(item, now)), feed = true)
        if (catchUp) {
            tags.caughtUp(uid, now) // in a feed, for its map label
            onCaughtUp?.invoke()
        }
        // An import of any kind: its add was the import's, never made here. One from the network ends a made-here note too.
        if (!added && own.imported(uid, imported)) settings.setInboxMade(made.format())
        band(uid, item, imported, catchUp, restored, added, now)
        if (!imported && !catchUp && !restored) changedHere(item, now)
        if (imported && !mine(uid) && !sentHere(uid)) fromFeed(item, catchUp, now)
    }

    // Changed here, as by ATAK's details, whose rename ends in a save alone: a Received row takes its new title and
    // symbol, quietly.
    private fun changedHere(
        item: MapItem,
        now: Long,
    ) {
        val uid = item.uid ?: return
        if (stopped || uid !in feeds) return
        read(item, now, mine = false)?.let { s -> if (after(mapOf(uid to feeds.local(s)), feed = true)) listener?.changed() }
    }

    // A copy for the bands, as [seen] took it: an enemy candidate, or a report they hold. ATAK's put-back of a mark I
    // sent, [restored], is mine as it is when the Inbox is built from the map: it may come after that build. A new item
    // ATAK [added] that names this device its author is mine too, but never a report the Inbox holds, ATAK's put-back or
    // the build: a sender writes that name on an import, whose add and refresh come before its import, and ATAK keeps
    // it on what it saves. One no import followed is noted as made here ([madeHere]), so it stays mine after a restart.
    // Only an import counts a copy too bad to read as refused: every copy from the network ends in one, and an add may
    // be a drawing under way here.
    private fun band(
        uid: String,
        item: MapItem,
        imported: Boolean,
        catchUp: Boolean,
        restored: Boolean,
        added: Boolean,
        now: Long,
    ) {
        // Not for the bands; a report of my own that turned still is, so the picture lets it go.
        if (!inbox.has(uid) && !inbox.owns(uid) && !Sighting.isCandidate(item.type.orEmpty())) return
        val authored = added && authored(item)
        val origin =
            own.origin(
                uid,
                SystemClock.elapsedRealtime(),
                imported,
                inbox.has(uid),
                fromMap = restored,
                authored = authored,
                catchUp = catchUp,
            )
        if (authored && origin == Origin.MINE && own.added(uid, SystemClock.elapsedRealtime())) {
            MapView.getMapView()?.postDelayed(madeHere, OwnSends.MADE_MS)
        }
        if (origin == Origin.LOCAL) return
        val s = read(item, now, origin == Origin.MINE) ?: return
        val observed = inbox.observe(s, situation(now), audit = !added)
        val change =
            when {
                !added -> firsts.imported(uid, observed)
                origin == Origin.THEIRS -> firsts.early(uid, observed, SystemClock.elapsedRealtime())
                else -> observed
            }
        if (added && observed == Change.RAISED && change == Change.SILENT) MapView.getMapView()?.postDelayed(release, FirstCopies.WAIT_MS)
        if (after(mapOf(uid to change), caughtUp = catchUp)) listener?.changed()
    }

    // Whether ATAK names this device as [item]'s author (its parent uid). Asked only of an add or a refresh, and trusted
    // for a new item alone ([OwnSends.origin]): a sender can write it on an import, and ATAK keeps it on what it saves.
    private fun authored(item: MapItem): Boolean {
        val me = MapView.getDeviceUid()?.takeIf { it.isNotEmpty() } ?: return false
        return item.getMetaString(MetaKeys.AUTHOR, null) == me
    }

    // A copy from the network of a mark someone else placed: a row of its feed once a notice names it, or one that came
    // directly after its wait; quiet when caught up after offline time. The first live copy of an ODMain mark, one with
    // its CoT time, is timed by the coordinated clock its sender stamped that time with.
    private fun fromFeed(
        item: MapItem,
        catchUp: Boolean,
        now: Long,
    ) {
        val uid = item.uid ?: return
        if (!isMark(item)) {
            feeds.notMark(uid) // a notice that named it is no orphan
            return
        }
        val s = read(item, now, mine = false) ?: return
        // A mark the seen log brings back: its row first, so the copy measures against it.
        if (uid in restoring) after(mapOf(uid to restore(item, now)), feed = true)
        val held = uid in feeds
        val first = !catchUp && !held
        val at = CoordinatedTime.currentTimeMillis()
        val change = feeds.seen(s, item.remarks, false, catchUp, now, facts(item), ::stillMark)
        val waits = catchUp && !held && uid in feeds
        // Timed only once the feeds hold it, so a copy they refuse is never a first copy again.
        if (first && uid in feeds) item.getMetaString(MetaKeys.SENT, null)?.toLongOrNull()?.let { timings.arrived(s.identity, it, at) }
        if (after(mapOf(uid to change), feed = true)) listener?.changed()
        if (waits) onWaiting?.invoke() // an early round, which may end at once and settle it
    }

    // The feeds' tick at [now]: the copies whose wait is over are rows, if still marks on the map: of the feed their
    // map label names, else direct; then the catch-up copies my feeds' history has settled, or whose wait is over.
    private fun feedTick(now: Long) {
        after(feeds.tick(now, ::stillMark) { tags.status(it) is LabelStatus.InFeed }, feed = true)
        settle(now)
    }

    // The catch-up copies waiting for my feeds' history, settled at [now] by what that history says so far of who added each
    // to one of my feeds; whether any changed something. Counts only in the log.
    private fun settle(now: Long): Boolean {
        if (feeds.waiting().isEmpty()) return false
        val changed = after(feeds.settle(now, ::stillMark, history.ownAdds(MapView.getDeviceUid())), feed = true)
        if (feeds.ownLeftOut > leftOut) log.info("inbox left out ${feeds.ownLeftOut - leftOut} catch-ups of items this device added")
        if (feeds.waitedOut > waitedOut) log.info("inbox folded ${feeds.waitedOut - waitedOut} catch-ups its history did not settle")
        leftOut = feeds.ownLeftOut
        waitedOut = feeds.waitedOut
        return changed
    }

    // Whether [uid] is still a mark on the map.
    private fun stillMark(uid: String): Boolean =
        MapView
            .getMapView()
            ?.rootGroup
            ?.deepFindUID(uid)
            ?.let(::isMark) == true

    // [item], a mark that came directly before ODMain last stopped: its row back as the seen log left it, quiet.
    private fun restore(
        item: MapItem,
        now: Long,
    ): Change {
        restoring.remove(item.uid)
        if (!isMark(item)) return Change.IGNORED
        val s = read(item, now, mine = false) ?: return Change.IGNORED
        return feeds.restored(s, item.remarks, facts(item))
    }

    // Whether [item] is a mark someone placed ([Incoming]), not a device's position: ATAK's contacts tell, and a device
    // found goes into [notMarks], so its next positions stop on the event thread. A carrier ([isCarrier]) is no mark:
    // it has no row, band or alert, whatever its type, and goes into [carriers], so my feeds' history never lists it.
    private fun isMark(item: MapItem): Boolean {
        if (isCarrier(item)) {
            carriers.add(item.uid)
            return false
        }
        if (!Incoming.isMark(item.type.orEmpty(), item.getMetaString(MetaKeys.HOW, null))) return false
        if (Contacts.getInstance()?.getContactByUuid(item.uid) == null) return true
        notMarks.add(item.uid)
        return false
    }

    // Whether [item] carries a fire request or an answer, or is a card a family plugin hides on its own map, by its
    // detail or its uid.
    private fun isCarrier(item: MapItem): Boolean =
        item.hasMetaValue(MetaKeys.REQUEST_KIND) ||
            item.hasMetaValue(MetaKeys.ANSWER_KIND) ||
            Incoming.isHiddenCard(item.getMetaString(MetaKeys.UAVOPS_KIND, null)) ||
            Carriers.isCarrierUid(item.uid)

    // Who wrote [item], as the map labels read it; whether it came through a feed is the row's to say.
    private fun facts(item: MapItem) = authorFacts(item, mine = false, fromFeed = false)

    // An item gone from its group may be on its way to another one; it counts as removed only if it is gone from the map.
    private fun gone(uid: String) {
        if (stopped || MapView.getMapView()?.rootGroup?.deepFindUID(uid) != null) return
        val now = System.currentTimeMillis()
        val feed = feeds.removed(uid, now)
        if (after(mapOf(uid to inbox.remove(uid, now))) || feed != Change.IGNORED) listener?.changed()
    }

    // The tick, and the build from the map at start: my position, my unit's ground, the connection, and every report
    // measured and aged again. Reports come in by their events; the build reads each once, and the tick only notes what
    // left the map without an event, so a flood held over the row cap cannot come back on every tick. Each finds the
    // marks the seen log brings back, and saves the log when due.
    private fun update(fromMap: Boolean) {
        val now = System.currentTimeMillis()
        val candidates = mutableListOf<MapItem>()
        val onMap = HashSet<String>()
        val friendlies = mutableListOf<Friendly>()
        val back = mutableListOf<MapItem>()
        MapView.getMapView()?.rootGroup?.deepForEachItem(
            object : MapGroup.MapItemsCallback {
                override fun onItemFunction(item: MapItem): Boolean {
                    val type = item.type ?: return false
                    if (Sighting.isCandidate(type) || item.uid in known) {
                        onMap.add(item.uid)
                        if (fromMap) candidates.add(item)
                    }
                    if (item.uid in restoring) back.add(item)
                    // A carrier ATAK put back at its start, which no event brought.
                    if (isCarrier(item)) carriers.add(item.uid)
                    friendly(item, type)?.let(friendlies::add)
                    return false
                }
            },
        )
        ground = Ground.of(friendlies, settings.orbat(), settings.myUnitId())
        val server = CotMapComponent.getInstance()?.isServerConnected == true
        connection.update(CotMapComponent.hasServer(), server, SystemClock.elapsedRealtime())?.let {
            feeds.seen.gap(now - it, now, GapKind.OFFLINE)
        }
        val at = situation(now)
        val changes = LinkedHashMap<String, Change>()
        for (item in candidates) {
            val mine = own.origin(item.uid, SystemClock.elapsedRealtime(), imported = false, held = false, fromMap = true) == Origin.MINE
            read(item, now, mine, fromMap = true)?.let { changes[it.uid] = inbox.observe(it, at) }
        }
        changes.putAll(inbox.removeUnseen(onMap, now))
        changes.putAll(inbox.tick(at))
        // The order of the steps is part of what the alerts mean, and nothing here reorders: the bands first, as for a
        // copy, so Received never alerts for a change a band alerted for; then the marks the seen log brings back, as
        // feed changes; the feeds' tick; my own requests, which may have lapsed; the saves (seen log, read set); the
        // AUDIT counts; the timings; and the listener last, so the views read the state all of it left.
        after(changes)
        after(back.associate { it.uid to restore(it, now) }, feed = true)
        feedTick(now)
        asksChanged()
        store.save(now)
        saveRead()
        audit()
        timings.due()
        listener?.changed()
    }

    // Alerts and counts for [changes], to the Inbox's rows or, [feed], to Received; whether any changed something.
    // What Data Sync [caughtUp] after offline time alerts only for a close enemy; an observation of Received's that is
    // already stale, or a change a band alerted for, never. The log counts the bands' alerts only.
    private fun after(
        changes: Map<String, Change>,
        feed: Boolean = false,
        caughtUp: Boolean = false,
    ): Boolean {
        val now = System.currentTimeMillis()
        val lifetime = lifetimeMs(settings.staleHours())
        // A mark the Inbox took stale on arrival is held read: its copy in Received is read as it comes.
        if (AlertRouting.readStaleArrivals(inbox, feeds, changes, lifetime)) saveRead()
        val routed = AlertRouting.route(inbox, feeds, changes, feed, caughtUp, now, lifetime) ?: return false
        known = routed.known
        routed.alerts.forEach { listener?.raised(it.key, it.level) }
        if (routed.tally.isNotEmpty()) {
            log.info("inbox raised ${routed.tally.entries.joinToString { "${it.value} ${it.key.name.lowercase()}" }}")
        }
        return true
    }

    /** [item] as the Inbox reads it, untrusted: raw values, which `:core` checks. */
    private fun read(
        item: MapItem,
        now: Long,
        mine: Boolean,
        fromMap: Boolean = false,
    ): Sighting? {
        val uid = item.uid ?: return null
        val type = item.type ?: return null
        val points = points(item) ?: return null
        // Kept in version 10 whichever version the sender's ATAK held it in, so one mark is one code.
        val sidc = item.getMetaString(MetaKeys.MILSYM, null)?.let(::toCanonical)
        val detail = detail(item)
        val updated = item.getMetaLong(MetaKeys.UPDATED, 0L).takeIf { it > 0 }
        val received = if (fromMap) updated ?: now else now
        return Sighting(
            uid = uid,
            identity = Identity.fromCotType(type, sidc),
            sidc = sidc,
            cotType = type,
            points = points,
            closed = closed(item),
            // When its sender saw it, as ODMain's detail recorded it; else when ATAK took it in.
            observedAt = item.getMetaString(MetaKeys.SEEN, null)?.toLongOrNull() ?: updated ?: received,
            receivedAt = received,
            status = Sighting.statusOf(sidc),
            count = detail?.count,
            echelon = Sighting.echelonOf(sidc),
            activity = detail?.activity,
            reporterUnit = detail?.unit,
            title = item.title,
            mine = mine,
        )
    }

    // A Friendly item of an ORBAT unit: ODMain's own positions, routes, areas and unit marks.
    private fun friendly(
        item: MapItem,
        type: String,
    ): Friendly? {
        if (!item.hasMetaValue(MetaKeys.UNIT)) return null
        val unit = detail(item)?.unit ?: return null
        val sidc = item.getMetaString(MetaKeys.MILSYM, null)
        if (!Ground.isFriendly(Identity.fromCotType(type, sidc))) return null
        val points = points(item) ?: return null
        return Friendly(unit, Shape(points, closed(item)), Ground.isAreaOfOperations(sidc))
    }

    // ODMain's detail as OdmainDetailHandler stored it, decoded again through `:core`'s allow-list.
    private fun detail(item: MapItem): Observation? = OdmainDetail.decodeObservation(MetaKeys.observation { item.getMetaString(it, null) })

    private fun closed(item: MapItem) = item is MapShape && (item.style and Polyline.STYLE_CLOSED_MASK) != 0

    // One more point than `:core` takes, so an oversized shape is refused and counted, not copied whole.
    private fun points(item: MapItem): List<Point>? =
        when (item) {
            is PointMapItem -> item.point?.let { listOf(Point(it.latitude, it.longitude)) }
            is MapShape -> item.points?.take(Shape.MAX_POINTS + 1)?.map { Point(it.latitude, it.longitude) }
            else -> null
        }

    private fun saveRead() {
        val text = read.format()
        if (text != savedRead) {
            settings.setInboxRead(text)
            savedRead = text
        }
        val unread = feeds.unread(server().orEmpty()).format()
        if (unread == savedUnread) return
        settings.setInboxUnread(unread)
        savedUnread = unread
    }

    private fun audit() {
        if (inbox.refused > refused) log.audit("inbox refused ${inbox.refused - refused} marks with a bad uid or geometry")
        if (inbox.dropped > dropped) log.audit("inbox dropped ${inbox.dropped - dropped} rows over its cap")
        if (feeds.orphans > orphans) log.audit("inbox dropped ${feeds.orphans - orphans} feed notices with no mark here in 30 s")
        if (feeds.overflowed > overflowed) log.audit("inbox dropped ${feeds.overflowed - overflowed} arrivals over the wait cap")
        refused = inbox.refused
        dropped = inbox.dropped
        orphans = feeds.orphans
        overflowed = feeds.overflowed
    }

    private companion object {
        const val TICK_MS = 15_000L
        val EVENTS =
            listOf(MapEvent.ITEM_ADDED, MapEvent.ITEM_REFRESH, MapEvent.ITEM_IMPORTED, MapEvent.ITEM_REMOVED, MapEvent.ITEM_PERSIST)

        const val NO_GPS = "h-e" // ATAK's self marker, placed by hand or kept since GPS was lost
    }
}
