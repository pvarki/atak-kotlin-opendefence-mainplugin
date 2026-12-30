package fi.opendefence.atak.main.inbox

import android.content.Context
import android.graphics.drawable.Drawable
import android.os.SystemClock
import com.atakmap.android.maps.MapView
import com.atakmap.android.navigation.NavButtonManager
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.api.broadcast
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.inbox.AlertPrefs
import fi.opendefence.atak.main.core.inbox.BadgeCount
import fi.opendefence.atak.main.core.inbox.BadgeImage
import fi.opendefence.atak.main.core.inbox.FeedNames
import fi.opendefence.atak.main.core.inbox.FeedState
import fi.opendefence.atak.main.core.inbox.InboxPost
import fi.opendefence.atak.main.core.inbox.Level
import fi.opendefence.atak.main.core.inbox.Notice
import fi.opendefence.atak.main.core.inbox.Post
import fi.opendefence.atak.main.core.inbox.ReceivedRow
import fi.opendefence.atak.main.core.relevance.lifetimeMs
import fi.opendefence.atak.main.handoff.Handoffs
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.send.DataSyncFeeds
import fi.opendefence.atak.main.server.FeedReader
import gov.tak.api.commons.graphics.Bitmap
import gov.tak.api.ui.ToolbarItem
import gov.tak.api.ui.ToolbarItemAdapter
import gov.tak.platform.marshal.MarshalManager

/**
 * The Inbox on ATAK's toolbar: a tray, with ATAK's own red badge counting what is unread, and in its corner a red ◆
 * while an unread enemy is close, a crossed bell while No buzz is on, red for both ([BadgeCount]). A tap opens the
 * sheet, again and again the same one; a row or a tile opens the card, for an item of any kind. It reads the map only,
 * through [SightingWatcher], and sends nothing.
 */
internal class InboxTool(
    context: Context,
    engine: MarkerEngine,
    private val settings: Settings,
    private val watcher: SightingWatcher,
    handoffs: Handoffs?,
    reader: FeedReader,
    /** My unit's feeds to follow: the Inbox's line on them and their sheet. */
    feeds: FeedsSheet,
    private val log: PluginLog,
    /** Whether draw mode, the pen, the firing-area editor or an ODMain sheet has the screen: banners wait. */
    busy: () -> Boolean,
) : SightingWatcher.Listener,
    NavButtonManager.OnModelListChangedListener {
    // Feed names as NetText lets them show, against the admin's feeds and Data Sync's writable ones.
    private val text =
        InboxText(
            context,
            engine,
            FeedNames({ settings.inUse().sendTo.feeds }, { DataSyncFeeds.writable().map { it.name } }, { log.audit(it) }),
        ) { lifetimeMs(settings.staleHours()) }
    private val card =
        InboxCard(context, engine, settings, watcher, text, handoffs, ::dataSync, { key -> open(key) }) { guid, uid ->
            timelines.open(guid, uid)
        }
    private val picture: InboxPicture =
        InboxPicture(context, engine.look, settings, watcher, text, { key ->
            sheet.stop()
            open(key)
        }, { points ->
            sheet.stop()
            card.fit(points)
        }, { sheet.refresh() })
    private val timelines =
        TimelineSheets(context, engine.look, settings, reader, watcher, text, ::dataSync, { uid, state ->
            sheet.stop()
            open(uid, state)
        }) {
            sheet.refresh()
            badge()
        }
    private val received = ReceivedSheet(context, engine.look, settings, watcher, text, ::tapped)
    private val sheet: InboxSheet =
        InboxSheet(context, engine, settings, watcher, text, ::tapped, ::badge, picture, timelines, received, feeds) { prefs }
    private val images = pictures(context)

    // The thumb bar's own: a drawable is drawn by one view only.
    private val barImages = pictures(context)

    /** How each category and feed alerts: this device's local keys, read strictly once, saved at each change. */
    val prefs: AlertPrefs =
        AlertPrefs.parse(settings.alertValues()).let {
            if (it.skipped > 0) log.audit("skipped ${it.skipped} malformed alert settings in local preferences")
            it.value
        }
    private val alerts = InboxAlerts(context, engine, settings, watcher, text, log, busy, { open(it, withMe = true) }, ::show) { prefs }

    // When the first unread close report came, monotonic: how long until the user looked is logged, the time it took
    // to notice a close enemy.
    private var firstClose: Long? = null

    /** The Inbox's name, a string resource, on ATAK's toolbar and the thumb bar. */
    val name = R.string.inbox_name

    /** The Inbox's icon, a drawable resource, on ATAK's toolbar and the thumb bar. */
    val icon = R.drawable.ic_inbox

    val toolbarItem: ToolbarItem =
        ToolbarItem
            .Builder(
                context.getString(name),
                MarshalManager.marshal(context.getDrawable(icon), Drawable::class.java, Bitmap::class.java),
            ).setIdentifier(IDENTIFIER)
            .setListener(
                object : ToolbarItemAdapter() {
                    override fun onClick(item: ToolbarItem) = show()
                },
            ).build()

    fun start() {
        watcher.listener = this
        NavButtonManager.getInstance()?.addModelListChangedListener(this)
        badge()
    }

    /** Takes the badge, the sheet, the card and the listeners off: nothing of a stopped plugin stays. */
    fun stop() {
        watcher.listener = null
        MapView.getMapView()?.removeCallbacks(refresh)
        refreshing = false
        alerts.stop()
        timelines.stop()
        received.stop()
        sheet.stop()
        card.stop()
        apply(0, null)
        NavButtonManager.getInstance()?.removeModelListChangedListener(this)
    }

    /** Told each time the Inbox opens: my feeds' history is read again when a minute old. */
    var opened: (() -> Unit)? = null

    /** Told the badge as it changes, its count and its picture: the thumb bar's Inbox button. */
    var badged: ((Int, Drawable?) -> Unit)? = null

    /** Whether an item's card is on the map. */
    val showing: Boolean get() = card.showing

    /** Opens the Inbox: the toolbar's tap, and the thumb bar's. */
    fun show() {
        looked()
        opened?.invoke()
        sheet.show()
    }

    /**
     * A round of feed reads ended: the Timelines row and sheet, the badge and the card follow, and the open Inbox takes
     * what the history brought as it takes any arrival.
     */
    fun feedsRead() {
        timelines.refresh()
        sheet.refresh()
        val received = watcher.received(settings.orbat())
        badge(received)
        sheet.changed(received)
        card.changed(received)
    }

    /** An older read for Timelines came in: the Timelines open, if any, follow. */
    fun olderRead() = timelines.olderRead()

    /**
     * Shows [key]'s card, of any kind, and flies to its item: the item is read. [from] is the timeline its row was
     * tapped on, which knows an item that no list or feed of mine does; an alert's, [withMe], keeps me in view where I
     * am near it. A source's post has no card of ODMain's: the sheet and the card close, the map flies to its mark if it
     * is on the map, and the source is told, so its own sheet is the only one open. Every way a key opens comes here.
     */
    fun open(
        key: String,
        from: FeedState? = null,
        withMe: Boolean = false,
    ) {
        looked()
        watcher.markRead(listOf(key))
        val post = (watcher.inbox.find(key) as? Notice)?.post
        if (post != null && post.source != InboxPost.ODMAIN) return handBack(post)
        card.open(key, from, withMe)
    }

    // The user tapped a source's row: ODMain's sheet and card close, the map flies to the post's mark, then the source
    // is told which row, only now.
    private fun handBack(post: Post) {
        sheet.stop()
        card.stop()
        card.flyTo(post.target)
        broadcast(InboxPost.OPEN, InboxPost.open(post))
    }

    // Data Sync's own timeline: ODMain's sheets and card close, then it opens at [feed] on the TAK [server]
    // if Data Sync lets this user write it, else at every feed, and at the item [item], if any.
    private fun dataSync(
        feed: String,
        server: String?,
        item: String?,
    ) {
        timelines.stop()
        received.stop()
        sheet.stop()
        card.stop()
        DataSyncFeeds.showTimeline(feed, server, item)
    }

    // A row or a tile was tapped on a sheet: the Inbox closes, then [uid]'s card.
    private fun tapped(uid: String) {
        sheet.stop()
        open(uid)
    }

    /** Sends a delete to the role phones that keep a mark of mine removed here only; whether it went. */
    var removeFromRoles: ((String) -> Boolean)?
        get() = sheet.removeFromRoles
        set(value) {
            sheet.removeFromRoles = value
            card.removeFromRoles = value
        }

    /** Takes back a request of mine that waits for a TAK server, by its id; whether it did. */
    var cancelRequest: ((String) -> Boolean)?
        get() = card.cancelRequest
        set(value) {
            card.cancelRequest = value
        }

    /** Whether the request [id] of mine waits for a TAK server: its card then offers Cancel request. */
    var requestWaits: ((String) -> Boolean)?
        get() = card.requestWaits
        set(value) {
            card.requestWaits = value
        }

    /** Whether the feed did not confirm the request [id] of mine. */
    var requestUnconfirmed: ((String) -> Boolean)?
        get() = card.requestUnconfirmed
        set(value) {
            card.requestUnconfirmed = value
        }

    /** Sends the request [id] of mine again, the carrier only; whether it went. */
    var retryRequest: ((String) -> Boolean)?
        get() = card.retryRequest
        set(value) {
            card.retryRequest = value
        }

    // Every change rebuilds Received's rows, which a busy track source asks for many times a second: at most once each
    // [REFRESH_MS], never starved by a steady stream, as a debounce would be. An alert stays immediate ([raised]).
    private var refreshing = false
    private val refresh =
        object : Runnable {
            override fun run() {
                refreshing = false
                refreshNow()
            }
        }

    override fun changed() {
        if (refreshing) return
        val map = MapView.getMapView() ?: return refreshNow()
        refreshing = map.postDelayed(refresh, REFRESH_MS)
        if (!refreshing) refreshNow()
    }

    private fun refreshNow() {
        val rows = watcher.received(settings.orbat())
        badge(rows)
        sheet.changed(rows)
        received.changed(rows)
        card.changed(rows)
        if (watcher.inbox.unreadClose() == 0) firstClose = null
    }

    override fun raised(
        key: String,
        level: Level,
    ) {
        if (level == Level.CLOSE && firstClose == null) firstClose = SystemClock.elapsedRealtime()
        alerts.offer(key, level)
    }

    // ATAK rebuilt its buttons: the badge goes on again.
    override fun onModelListChanged() = badge()

    private fun looked() {
        val since = firstClose ?: return
        log.info("inbox looked at ${(SystemClock.elapsedRealtime() - since) / MS_PER_S} s after the first unread close report")
        firstClose = null
    }

    /** The badge as the Inbox stands: its unread count, and its picture. */
    fun badge() = badge(watcher.received(settings.orbat()))

    // The badge, with [received] Received's rows now.
    private fun badge(received: List<ReceivedRow>) {
        val quiet = settings.inboxQuietUntil(System.currentTimeMillis()) != null
        val count = BadgeCount.count(watcher.inbox, watcher.feeds, received)
        val image = BadgeCount.image(watcher.inbox, quiet)
        apply(count, images[image])
        badged?.invoke(count, barImages[image])
    }

    private fun apply(
        count: Int,
        image: Drawable?,
    ) {
        val buttons = NavButtonManager.getInstance() ?: return
        val model = buttons.getModelByReference(IDENTIFIER) ?: return
        if (model.badgeCount == count && model.badgeImage === image) return
        model.badgeCount = count
        model.badgeImage = image
        buttons.notifyModelChanged(model)
    }

    companion object {
        /** The Inbox's toolbar reference. */
        const val IDENTIFIER = "fi.opendefence.atak.main.inbox"
        private const val MS_PER_S = 1_000L
        private const val REFRESH_MS = 250L

        // The badge's pictures, by what they show.
        private fun pictures(context: Context): Map<BadgeImage, Drawable?> =
            mapOf(
                BadgeImage.CLOSE to context.getDrawable(R.drawable.ic_badge_close),
                BadgeImage.QUIET to context.getDrawable(R.drawable.ic_bell_off),
                BadgeImage.QUIET_CLOSE to context.getDrawable(R.drawable.ic_bell_off_close),
            )
    }
}
