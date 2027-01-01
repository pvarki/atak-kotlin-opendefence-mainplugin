package fi.opendefence.atak.main

import android.content.Context
import android.os.SystemClock
import com.atak.plugins.impl.PluginContextProvider
import com.atakmap.android.cot.detail.CotDetailManager
import com.atakmap.android.maps.MapView
import com.atakmap.app.preferences.ToolsPreferenceFragment
import fi.opendefence.atak.main.admin.AdminCheck
import fi.opendefence.atak.main.admin.ConfigMenu
import fi.opendefence.atak.main.admin.Publisher
import fi.opendefence.atak.main.api.ApiBridge
import fi.opendefence.atak.main.api.Fires
import fi.opendefence.atak.main.api.LapsedCarriers
import fi.opendefence.atak.main.api.OfferedSettings
import fi.opendefence.atak.main.api.Refusals
import fi.opendefence.atak.main.api.Units
import fi.opendefence.atak.main.api.newToken
import fi.opendefence.atak.main.bar.BarProviders
import fi.opendefence.atak.main.bar.ThumbBar
import fi.opendefence.atak.main.config.DraftStore
import fi.opendefence.atak.main.config.OdmainPreferences
import fi.opendefence.atak.main.config.PreferenceHooks
import fi.opendefence.atak.main.config.PrivateWriter
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.config.SetupCard
import fi.opendefence.atak.main.config.SetupStore
import fi.opendefence.atak.main.config.SetupSync
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.Timings.Via
import fi.opendefence.atak.main.core.handoff.BarRegistry
import fi.opendefence.atak.main.core.handoff.Call
import fi.opendefence.atak.main.core.handoff.CallState
import fi.opendefence.atak.main.core.handoff.FiresRegistry
import fi.opendefence.atak.main.core.handoff.HandoffRegistry
import fi.opendefence.atak.main.core.inbox.Post
import fi.opendefence.atak.main.core.inbox.PostClear
import fi.opendefence.atak.main.core.send.FeedReach
import fi.opendefence.atak.main.core.send.FeedTags
import fi.opendefence.atak.main.core.send.OwnLines
import fi.opendefence.atak.main.core.send.OwnRequests
import fi.opendefence.atak.main.core.send.Settle
import fi.opendefence.atak.main.handoff.HandoffMenu
import fi.opendefence.atak.main.handoff.Handoffs
import fi.opendefence.atak.main.inbox.FeedsSheet
import fi.opendefence.atak.main.inbox.InboxTool
import fi.opendefence.atak.main.inbox.SeenStore
import fi.opendefence.atak.main.inbox.SightingWatcher
import fi.opendefence.atak.main.marker.DrawMode
import fi.opendefence.atak.main.marker.FireEditor
import fi.opendefence.atak.main.marker.MapDimmer
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.MarkerTool
import fi.opendefence.atak.main.marker.Pen
import fi.opendefence.atak.main.marker.Summaries
import fi.opendefence.atak.main.marker.TypeFollower
import fi.opendefence.atak.main.marker.UnitPicker
import fi.opendefence.atak.main.marker.sayNoUnits
import fi.opendefence.atak.main.send.CardDock
import fi.opendefence.atak.main.send.DataSyncFeeds
import fi.opendefence.atak.main.send.FeedListener
import fi.opendefence.atak.main.send.FireRequests
import fi.opendefence.atak.main.send.FireSheet
import fi.opendefence.atak.main.send.MarkEdit
import fi.opendefence.atak.main.send.Mine
import fi.opendefence.atak.main.send.SendToSheet
import fi.opendefence.atak.main.send.Sends
import fi.opendefence.atak.main.server.BoundServer
import fi.opendefence.atak.main.server.FeedReader
import fi.opendefence.atak.main.server.ServerWork
import fi.opendefence.atak.main.server.TakServerCalls
import gov.tak.api.plugin.IPlugin
import gov.tak.api.plugin.IServiceController
import gov.tak.api.ui.IHostUIService

/**
 * The plugin's composition root. ATAK creates it from assets/plugin.xml;
 * whatever onStart registers, onStop unregisters.
 */
class MainPlugin(
    services: IServiceController,
) : IPlugin {
    private val context: Context =
        PhoneLanguage
            .of(requireNotNull(services.getService(PluginContextProvider::class.java)).pluginContext)
            .apply { setTheme(R.style.PluginTheme) }
    private val ui: IHostUIService? = services.getService(IHostUIService::class.java)
    private val log = PluginLog(TAG)
    private val detailHandler = OdmainDetailHandler(log)
    private val engine = MarkerEngine(context, log)
    private val drawMode = DrawMode(context, engine)
    private val pen = Pen(context, engine)
    private val fire = FireEditor(context, engine)
    private val dimmer = MapDimmer()

    // Moves an ODMain mark's code to its type's side and function after each import; first of ODMain's import listeners.
    private val typeFollower = TypeFollower { engine.cotTypes }
    private val summaries = Summaries(context)

    // The fire requests this device made, and how each is going: the Inbox's rows under Sent.
    private val asks = OwnRequests()

    // Whether draw mode, the pen, the firing-area editor or an ODMain sheet has the screen.
    private val busy: () -> Boolean = { drawMode.active || pen.active || fire.active || engine.look.showing }
    private var tool: MarkerTool? = null
    private var menu: ConfigMenu? = null
    private var toolbarSlot: ToolbarSlot? = null
    private var handoffs: Handoffs? = null
    private var handoffMenu: HandoffMenu? = null
    private var cards: CardDock? = null
    private var mine: Mine? = null
    private var notices: FeedListener? = null

    // What TAK's change notices last said about each item, and what Data Sync caught up: display hints, in memory only.
    private val tags = FeedTags()
    private var bridge: ApiBridge? = null
    private var fires: Fires? = null
    private var carriers: LapsedCarriers? = null
    private var refusals: Refusals? = null
    private var watcher: SightingWatcher? = null
    private var inbox: InboxTool? = null
    private var work: ServerWork? = null
    private var sync: SetupSync? = null
    private var setupCard: SetupCard? = null
    private var reader: FeedReader? = null
    private var bar: ThumbBar? = null
    private var barButtons: BarRegistry? = null
    private var barProviders: BarProviders? = null
    private var feeds: FeedsSheet? = null
    private var files: PrivateWriter? = null

    // What ODMain's page in ATAK's Tool Preferences changes; the page holds it weakly, so this keeps it while ODMain runs.
    private var preferenceHooks: PreferenceHooks? = null

    override fun onStart() {
        CotDetailManager.getInstance().registerHandler(detailHandler)
        typeFollower.start()
        // Built here, not in the constructor: they read ATAK's map and preferences, which exist once ATAK has started.
        // The setup in use is the one taken from the bound server, so the binding comes first.
        val bound = BoundServer(log)
        val setups = SetupStore(log) { bound.boundConnectString }
        val files = PrivateWriter(log).also { this.files = it }
        val settings = Settings(setups, files)
        engine.start(settings)
        // What the family plugins ask about my ORBAT (contract/IN-ATAK.md, Units), and ODMain's unit picker for their picks.
        val units =
            Units(
                settings,
                busy,
                noUnits = { sayNoUnits(context) },
            ) { orbat, at, title, done ->
                UnitPicker(context, engine.look).show(orbat, at, null, onTop = true, title = title, onCancel = { done(null) }) { done(it) }
            }
        val mine = Mine(settings, log, tags, bound::connected).also { it.start() }
        this.mine = mine
        // The feeds this device may have left, as its sends tell: in memory, shared by the notices, the cards and the
        // feed reader.
        val reach = FeedReach { feed -> DataSyncFeeds.serverUp(feed) }
        summaries.status = { uid -> mine[uid]?.labelStatus ?: tags.status(uid) }
        summaries.mine = { uid -> uid in mine || watcher?.sentHere(uid) == true }
        // The family plugins' bus (contract/IN-ATAK.md) has a new nonce at each start, for the hand-off and the bar alike.
        val nonce = newToken()
        val handoffs = handoffs(settings, mine, nonce)
        // The settings the family plugins offer for the whole operation (contract/IN-ATAK.md, Settings), which an admin sets.
        val offered = OfferedSettings(nonce, settings, handoffs.refusals)
        summaries.provider = handoffs::app
        val cards = CardDock(context, engine, mine, settings, reach, log, busy).also { this.cards = it }
        mine.onChange = {
            summaries.refresh()
            cards.changed()
        }
        // Where my marks go: the card's usual target and Try again, read again at each tap.
        val sends = Sends(engine, mine, settings, tags, log)
        cards.usual = sends::usual
        cards.sendUsual = { uids, row -> sends.send(uids, row, Via.FAVOURITE) }
        cards.retry = sends::retry
        cards.update = sends::update
        // The fire requests this device made, and the fires plugins that take them (contract/IN-ATAK.md, Fires).
        val fires =
            Fires(
                FiresRegistry({ SystemClock.elapsedRealtime() }, nonce),
                asks,
                engine,
                handoffs.refusals,
                settings,
                log,
                handoffs::finnish,
            )
        this.fires = fires
        val requests = FireRequests(engine, settings, log, asks, fires, handoffs, mine, sends)
        fires.requests = requests
        // Held marks and answers go on one tick, once a server has been connected for Settle.MS (ATAK-NOTES.md).
        cards.flush = { link ->
            if (Settle.due(link)) {
                sends.flush()
                fires.flush()
            }
        }
        // Each second of the TAK link, after my marks' timeouts: the carriers of my requests that no notice confirmed.
        cards.ticked = { link -> fires.tick(link) { feed -> reach.unconfirmed(feed) } }
        detailHandler.onRequest = fires::requestArrived
        detailHandler.onAnswer = fires::answerArrived
        carriers = LapsedCarriers(log).also { it.start() }
        val fireSheet = FireSheet(context, engine, settings, requests, busy)
        val sendTo = SendToSheet(context, engine, mine, sends, handoffs)
        cards.sendTo = sendTo::open
        // TAK's feed change notices, from a configured server only: they confirm my sends and tag what arrives.
        notices =
            FeedListener(log).also {
                it.onChange = { change, server, at ->
                    reach.noticed(server, change.feed)
                    tags.note(change, at)
                    mine.noticed(change, server, at)
                    fires.noticed(change, server)
                    watcher?.noticed(change, at)
                    reader?.noticed(change.feed, server)
                    summaries.refresh() // the feed names on the map
                }
                it.start()
            }
        val tool = MarkerTool(context, engine, drawMode, pen, fire, settings, busy).also { this.tool = it }
        ui?.addToolbarItem(tool.toolbarItem)
        val edits = MarkEdit(context, engine, mine, tool, sends)
        cards.edit = edits::open
        cards.copy = edits::copy
        // In ATAK's menu.
        // The setup an admin publishes, from the TAK server, and the admin's tools for it, all through one worker.
        val work = ServerWork(log).also { work = it }
        val calls = TakServerCalls(bound, work, log)
        val sync = SetupSync(calls, work, setups, settings, log).also { this.sync = it }
        // A new setup in use says so on the map, and asks for My unit again when it is no longer in it, or when the
        // setup is the first from another TAK server.
        val arrival = SetupCard(context, engine, settings) { watcher?.refresh() }.also { setupCard = it }
        sync.arrived = { arrival.show(it) }
        val admin = AdminCheck(log, calls, work)
        val publisher = Publisher(context, engine.look, calls, work, bound, sync, settings, admin, log)
        // The last good open feed list from the bound server, as the feed reader below keeps it: on the map's thread.
        val directory = {
            this.reader
                ?.mine
                ?.directory
                ?.takeIf { it.server == bound.boundConnectString }
        }
        // My unit's feeds to follow, checked against what this phone already reads: at each feed round (the first
        // after ATAK's start too), a new setup and a change of my unit, and whenever the Inbox or the menu shows them.
        val feeds =
            FeedsSheet(context, engine.look, settings, directory, {
                this.reader
                    ?.mine
                    ?.subscriptions
                    .orEmpty()
            }, log).also {
                this.feeds = it
                sync.applied = { it.recheck("new setup") }
                it.start()
            }
        // The family plugins ask again when my unit changes or a new setup comes into use: told after what each did already.
        val unitChanged = settings.unitChanged
        settings.unitChanged = {
            unitChanged?.invoke()
            units.changed()
        }
        val applied = sync.applied
        sync.applied = {
            applied?.invoke()
            units.changed()
            offered.applied()
        }
        menu =
            ConfigMenu(
                context,
                ui,
                busy,
                engine,
                settings,
                dimmer,
                drawMode,
                pen,
                DraftStore(log),
                handoffs,
                admin,
                sync,
                bound,
                publisher,
                { watcher?.refresh() },
                feeds,
                directory,
                offered,
            ).also {
                ui?.addToolbarItem(it.toolbarItem)
            }
        sync.start()
        val hooks =
            PreferenceHooks(
                context,
                settings,
                dimmer,
                radiusChanged = { watcher?.refresh() },
                offered = { offered.offers },
                isAdmin = admin::isAdmin,
                openMenu = { menu?.open() },
            ).also { preferenceHooks = it }
        OdmainPreferences.remember(hooks)
        ToolsPreferenceFragment.register(
            ToolsPreferenceFragment.ToolPreference(
                context.getString(R.string.prefs_title),
                context.getString(R.string.prefs_summary),
                OdmainPreferences.KEY,
                context.getDrawable(R.drawable.ic_plugin),
                OdmainPreferences(),
            ),
        )
        tool.opening = sync::fetchIfStale
        // What came directly in the last 7 days, read back from ATAK's private files: the Inbox's rows come back, and
        // what my feeds changed since ODMain last ran arrives unread.
        val seen = SeenStore(log)
        // My feeds' history from the same server, in memory: it tells the map labels which items are in a feed, and
        // who first added them there.
        val reader =
            FeedReader(calls, work, settings, tags, reach, seen.seen.savedAt, log).also {
                it.onRead = summaries::refresh
                it.onHistory = { read, gone ->
                    this.mine?.historyRead(read, gone)
                    fires.leftFeed(tags)
                }
                it.start()
            }
        this.reader = reader
        summaries.adder = reader.mine::firstAdder
        val items = listOf(MarkerTool.IDENTIFIER, ConfigMenu.IDENTIFIER) // ODMain's toolbar items, the Inbox's aside
        toolbarSlot = ToolbarSlot(items, InboxTool.IDENTIFIER, settings, log)
        dimmer.set(settings.dim())
        summaries.start(settings)
        startHandoffs(handoffs, mine, cards, sendTo, fireSheet, tool, units, fires, offered, nonce, (items + InboxTool.IDENTIFIER).toSet())
        startInbox(settings, handoffs, reader, seen, feeds, reach) { bound.boundConnectString }
        toolbarSlot?.start() // once the Inbox is on the toolbar too
        startBar(settings, tool)
        log.info("started")
    }

    // The family plugins' offers, on a monotonic clock, and ODMain's entries to them (contract/IN-ATAK.md), with a new
    // DISCOVER nonce at each start. Nothing is offered while draw mode, the pen or an ODMain sheet has the screen.
    private fun handoffs(
        settings: Settings,
        mine: Mine,
        nonce: String,
    ): Handoffs {
        val registry = HandoffRegistry({ SystemClock.elapsedRealtime() }, { newToken() }, nonce)
        val refusals = Refusals(log, "hand-off")
        this.refusals = refusals
        return Handoffs(context, engine, registry, settings, mine, log, refusals, busy).also { handoffs = it }
    }

    // The radial buttons, the card after placing, and the bus the family plugins speak on, last, with the thumb bar's
    // buttons from them, never drawn with ODMain's own icons. A placed mark is mine.
    private fun startHandoffs(
        handoffs: Handoffs,
        mine: Mine,
        cards: CardDock,
        sendTo: SendToSheet,
        fireSheet: FireSheet,
        tool: MarkerTool,
        units: Units,
        fires: Fires,
        offered: OfferedSettings,
        nonce: String,
        ownItems: Set<String>,
    ) {
        handoffMenu =
            HandoffMenu(
                context,
                handoffs,
                fireSheet::takes,
                { uid -> uid in mine },
                cards::open,
                { uid -> sendTo.open(listOf(uid)) },
                { uid -> fireSheet.open(uid) },
            ).also { it.start() }
        engine.onPlaced = { placing ->
            mine.placed(placing)
            cards.placed(placing)
            if (placing.previous == null) engine.timings.placed(placing.uid, placing.identity) // new, not an ORBAT unit placed again
        }
        engine.onBusy = {
            cards.busyChanged()
            bar?.refresh()
        }
        cards.start()
        val events =
            object : ApiBridge.Events {
                override fun result(
                    call: Call,
                    state: CallState,
                ) = handoffs.result(call, state)

                override fun barChanged() {
                    barProviders?.changed()
                }

                override fun posted(post: Post) {
                    watcher?.posted(post)
                }

                override fun cleared(clear: PostClear) {
                    watcher?.cleared(clear)
                }
            }
        val finnish = context.getString(R.string.handoff_language) == "fi"
        val buttons =
            BarRegistry({ SystemClock.elapsedRealtime() }, { newToken() }, nonce, ownItems, fits = { offers ->
                bar?.fits(offers.map { it.labelIn(finnish) }) ?: true
            }) { BarProviders.knows(it) }
        barButtons = buttons
        bridge =
            ApiBridge(
                handoffs.registry,
                buttons,
                units,
                fires,
                fireSheet,
                tool,
                offered,
                nonce,
                context.getString(R.string.plugin_version),
                handoffs.refusals,
                events,
                log,
            ).also { it.start() }
    }

    // What is near me and in my unit's area: built from the map now, kept up to date by its events and a tick.
    private fun startInbox(
        settings: Settings,
        handoffs: Handoffs,
        reader: FeedReader,
        seen: SeenStore,
        feeds: FeedsSheet,
        reach: FeedReach,
        server: () -> String?,
    ) {
        val mine = mine
        val lines = {
            OwnLines(
                context.getString(R.string.inbox_state_lapsed),
                context.getString(R.string.inbox_state_waiting),
                context.getString(R.string.inbox_state_not_sent),
                context.getString(R.string.inbox_state_removed),
            ) { feed ->
                // As a mark's card says it: the advice only for a feed this device may have left.
                val left = reach.left(DataSyncFeeds.writable()).any { it.name == feed }
                context.getString(if (left) R.string.inbox_state_left_feed else R.string.inbox_state_unconfirmed, feed)
            }
        }
        val watcher =
            SightingWatcher(
                settings,
                log,
                engine.timings,
                tags,
                reader.mine,
                seen,
                server,
                { uid -> mine?.contains(uid) == true },
                asks,
                lines,
            )
        this.watcher = watcher
        fires?.onOwn = watcher::asksChanged
        mine?.onNotice = watcher::noticed
        watcher.onCaughtUp = summaries::refresh
        watcher.onWaiting = reader::caughtUp
        engine.onSent = watcher::sent
        inbox =
            InboxTool(context, engine, settings, watcher, handoffs, reader, feeds, log, busy).also {
                ui?.addToolbarItem(it.toolbarItem)
                it.removeFromRoles = { uid -> removeFromRoles(uid) }
                it.cancelRequest = { id -> fires?.cancel(id) == true }
                it.requestWaits = { id -> fires?.waiting(id) == true }
                it.requestUnconfirmed = { id -> fires?.unconfirmed(id) == true }
                it.retryRequest = { id -> fires?.retry(id) == true }
                it.opened = reader::inboxOpened
                reader.onRound = {
                    watcher.historyRead()
                    it.feedsRead()
                    feeds.recheck("feed round")
                }
                reader.onOlder = it::olderRead
                it.start()
            }
        watcher.start()
    }

    // The thumb bar: the Inbox above, with its badge; below, the family plugins' buttons (contract/IN-ATAK.md), then
    // Markers. Each of ODMain's is named and drawn as its toolbar button and does what it does.
    private fun startBar(
        settings: Settings,
        tool: MarkerTool,
    ) {
        val inbox = inbox ?: return
        val bar = ThumbBar(context, engine, busy, settings::selfBoxInCorner).also { this.bar = it }
        val markers = bar.Button(context.getString(tool.name), context.getDrawable(tool.icon), tap = tool::open)
        val tray = bar.Button(context.getString(inbox.name), context.getDrawable(inbox.icon), { inbox.showing }, inbox::show)
        bar.start(tray, listOf(ThumbBar.Group(listOf(markers))))
        inbox.badged = tray::badge
        inbox.badge()
        val buttons = barButtons ?: return
        val handoffs = handoffs ?: return
        // Those offered since the bus started show at once, the newest refused till the rest fit.
        buttons.trim().takeIf { it.isNotEmpty() }?.let {
            log.info("bar button(s) of ${it.joinToString()} refused: no room beside ATAK's corner")
        }
        barProviders = BarProviders(context, engine.look, buttons, handoffs.registry, bar, log).also { it.changed() }
    }

    // FOR YOU's 'Remove from HQ too': ATAK's delete to the phones a role send recorded for my mark, on the user's tap.
    private fun removeFromRoles(uid: String): Boolean {
        val phones =
            mine
                ?.get(uid)
                ?.roles
                ?.uids
                ?.toList() ?: return false
        if (!engine.forceDelete(uid, phones)) return false
        log.audit("the user sent a delete for 1 mark to the phones it went to")
        return true
    }

    override fun onStop() {
        ToolsPreferenceFragment.unregister(OdmainPreferences.KEY)
        preferenceHooks = null
        barProviders?.stop()
        barProviders = null
        barButtons = null
        bar?.stop()
        bar = null
        inbox?.badged = null
        inbox?.let {
            it.stop()
            ui?.removeToolbarItem(it.toolbarItem)
        }
        inbox = null
        engine.onSent = null
        watcher?.stop()
        watcher = null
        bridge?.stop()
        bridge = null
        detailHandler.onRequest = null
        detailHandler.onAnswer = null
        fires?.onOwn = null
        fires?.requests = null
        fires?.stop()
        fires = null
        carriers?.stop()
        carriers = null
        handoffMenu?.stop()
        handoffMenu = null
        engine.onPlaced = null
        engine.onBusy = null
        notices?.stop()
        notices = null
        cards?.stop()
        cards = null
        mine?.stop()
        mine = null
        handoffs?.stop()
        handoffs = null
        refusals?.stop()
        refusals = null
        tool?.let {
            it.stop()
            ui?.removeToolbarItem(it.toolbarItem)
        }
        tool = null
        menu?.let {
            it.stop()
            ui?.removeToolbarItem(it.toolbarItem)
        }
        menu = null
        sync?.stop()
        sync = null
        setupCard?.stop()
        setupCard = null
        reader?.stop()
        reader = null
        feeds?.stop()
        feeds = null
        work?.stop()
        work = null
        engine.look.dismissAll() // the sheets opened from the popup and the menu, too
        engine.stop()
        dimmer.stop()
        summaries.stop()
        toolbarSlot?.stop()
        toolbarSlot = null
        typeFollower.stop()
        CotDetailManager.getInstance().unregisterHandler(detailHandler)
        detailHandler.stop()
        files?.stop() // last: what stopped before it may have saved
        files = null
        log.info("stopped")
    }

    private companion object {
        const val TAG = "OdMain"
    }
}
