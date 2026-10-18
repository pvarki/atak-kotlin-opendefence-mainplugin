package fi.opendefence.atak.main.inbox

import android.content.Context
import android.graphics.drawable.Drawable
import android.os.SystemClock
import com.atakmap.android.navigation.NavButtonManager
import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.inbox.AlertPrefs
import fi.opendefence.atak.main.core.inbox.FeedNames
import fi.opendefence.atak.main.core.inbox.Level
import fi.opendefence.atak.main.handoff.Handoffs
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.send.DataSyncFeeds
import fi.opendefence.atak.main.server.FeedReader
import gov.tak.api.commons.graphics.Bitmap
import gov.tak.api.ui.ToolbarItem
import gov.tak.api.ui.ToolbarItemAdapter
import gov.tak.platform.marshal.MarshalManager

/**
 * The Inbox on ATAK's toolbar: a tray, with ATAK's own red badge counting what is unread and a crossed bell while No
 * buzz is on. A tap opens the sheet, again and again the same one; a row opens the card. It reads the map only,
 * through [SightingWatcher], and sends nothing.
 */
internal class InboxTool(
    context: Context,
    engine: MarkerEngine,
    private val settings: Settings,
    private val watcher: SightingWatcher,
    handoffs: Handoffs?,
    reader: FeedReader,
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
        )
    private val card = InboxCard(context, engine, settings, watcher, text, handoffs)
    private val picture: InboxPicture =
        InboxPicture(context, engine.look, settings, watcher, text, { key ->
            sheet.stop()
            open(key)
        }, { points ->
            sheet.stop()
            card.fit(points)
        }, { sheet.refresh() })
    private val timelines =
        TimelineSheets(context, engine.look, reader, text, { uid, where ->
            sheet.stop()
            if (where == null) open(uid) else card.fit(listOf(GeoPoint(where.lat, where.lon)))
        }, { sheet.refresh() })
    private val sheet: InboxSheet = InboxSheet(context, engine, settings, watcher, text, ::open, ::badge, picture, timelines) { prefs }
    private val bellOff: Drawable? = context.getDrawable(R.drawable.ic_bell_off)

    /** How each category and feed alerts: this device's local keys, read strictly once, saved at each change. */
    val prefs: AlertPrefs =
        AlertPrefs.parse(settings.alertValues()).let {
            if (it.skipped > 0) log.audit("skipped ${it.skipped} malformed alert settings in local preferences")
            it.value
        }
    private val alerts = InboxAlerts(context, engine, settings, watcher, text, log, busy, ::open, ::show) { prefs }

    // When the first unread close report came, monotonic: how long until the user looked is the S1.4 field test's
    // awareness time.
    private var firstClose: Long? = null

    val toolbarItem: ToolbarItem =
        ToolbarItem
            .Builder(
                context.getString(R.string.inbox_name),
                MarshalManager.marshal(context.getDrawable(R.drawable.ic_inbox), Drawable::class.java, Bitmap::class.java),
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
        alerts.stop()
        timelines.stop()
        sheet.stop()
        card.stop()
        apply(0, null)
        NavButtonManager.getInstance()?.removeModelListChangedListener(this)
    }

    /** Told each time the Inbox opens: my feeds' history is read again when a minute old. */
    var opened: (() -> Unit)? = null

    /** Opens the Inbox. */
    fun show() {
        looked()
        opened?.invoke()
        sheet.show()
    }

    /** A round of feed reads ended: the Timelines row and list follow. */
    fun feedsRead() {
        timelines.refresh()
        sheet.refresh()
    }

    /** Flies to [key]'s item and shows its card: the item is read. */
    fun open(key: String) {
        looked()
        watcher.markRead(listOf(key))
        if (watcher.inbox.find(key) == null) card.flyTo(key) else card.open(key)
    }

    /** Sends a delete to the role phones that keep a mark of mine removed here only; whether it went. */
    var removeFromRoles: ((String) -> Boolean)?
        get() = sheet.removeFromRoles
        set(value) {
            sheet.removeFromRoles = value
        }

    override fun changed() {
        badge()
        sheet.changed()
        card.changed()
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

    /** The badge as the Inbox stands: its unread count, and the crossed bell while No buzz is on. */
    fun badge() {
        val quiet = settings.inboxQuietUntil(System.currentTimeMillis()) != null
        apply(watcher.inbox.badge(), if (quiet) bellOff else null)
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
    }
}
