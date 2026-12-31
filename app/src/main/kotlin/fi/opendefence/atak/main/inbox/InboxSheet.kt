package fi.opendefence.atak.main.inbox

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.inbox.AlertPrefs
import fi.opendefence.atak.main.core.inbox.Display
import fi.opendefence.atak.main.core.inbox.InboxOrder
import fi.opendefence.atak.main.core.inbox.InboxPrefs
import fi.opendefence.atak.main.core.inbox.InboxStatus
import fi.opendefence.atak.main.core.inbox.Notice
import fi.opendefence.atak.main.core.inbox.Picture
import fi.opendefence.atak.main.core.inbox.ReceivedRow
import fi.opendefence.atak.main.core.inbox.Report
import fi.opendefence.atak.main.core.inbox.Row
import fi.opendefence.atak.main.core.inbox.Section
import fi.opendefence.atak.main.core.inbox.StatusLine
import fi.opendefence.atak.main.core.inbox.Strip
import fi.opendefence.atak.main.core.inbox.Tone
import fi.opendefence.atak.main.core.inbox.Unread
import fi.opendefence.atak.main.core.inbox.UnreadOrder
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.marker.AGING
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.UnitPicker
import fi.opendefence.atak.main.send.shownLines

/**
 * The Inbox: one dark sheet of lists, the NEW strip on top, then the bands, CLOSE first, the closest mark first in each,
 * then the folded older reports, or in the Newest order every report, older ones too, in one list, the newest seen
 * first; the status lines whenever they are true, so an empty list never reads as all clear. Rows and tiles never move
 * under a finger: what arrives while it is open, of every kind, waits behind a pill, and the NEW strip counts it behind
 * '+n', in its next free place, else in its last, whose tile '+n' replaces, a tap meant for that tile not taken for
 * '+n'. Only ages and distances change in place. A row is read when tapped, or after 1.5 s on screen while the sheet
 * has focus and the screen is on; its dot stays until the sheet closes. A row of Received read anywhere else loses its
 * dot at once.
 */
internal class InboxSheet(
    private val context: Context,
    private val engine: MarkerEngine,
    private val settings: Settings,
    private val watcher: SightingWatcher,
    private val text: InboxText,
    /** A row or a tile was tapped, and the sheet has closed: its item's card. */
    private val open: (String) -> Unit,
    /** No buzz went on or off. */
    private val quietChanged: () -> Unit,
    private val picture: InboxPicture,
    /** The Timelines row near the top, and the sheets it opens. */
    private val timelines: TimelineSheets,
    /** All received, which Received's last row opens. */
    private val received: ReceivedSheet,
    /** My unit's feeds to follow: the line on them near the top, and the sheet it opens. */
    private val feeds: FeedsSheet,
    /** How each category and feed alerts, which the Alerts sheet changes in place. */
    private val prefs: () -> AlertPrefs,
) {
    private val look = engine.look
    private val reader = RowReader(watcher)
    private val feedRows = FeedRows(context, look, watcher, text, reader)
    private val alerts = AlertsSheet(context, look, settings, watcher)

    /** Sends a delete to the role phones that keep a mark of mine removed here only; whether it went. */
    var removeFromRoles: ((String) -> Boolean)? = null
    private val shown = HashMap<String, Shown>()

    // Each item of every kind the list held when filled, with its last material change: the pill counts what is new.
    private var filled: Map<String, Long> = emptyMap()

    // The NEW strip, taken as the sheet opens, its heading, its tiles with what each showed, '+n' and its row of places.
    private var strip: Strip? = null
    private var newHeading: TextView? = null
    private val tiles = ArrayList<Pair<Unread, View>>()
    private var moreTile: View? = null
    private var stripLine: LinearLayout? = null
    private var sheet: Dialog? = null
    private var list: LinearLayout? = null
    private var top: LinearLayout? = null
    private var quietLeft: TextView? = null // No buzz's minutes left, while it is on
    private var pictureBox: LinearLayout? = null
    private var drawnPicture: Pair<Picture?, Boolean>? = null // what the picture's cells were drawn from, and turned
    private var timelinesRow: Look.ItemRow? = null
    private var sectors: Map<String, String> = emptyMap()
    private var scroll: ScrollView? = null
    private var pill: Button? = null
    private var markAll: View? = null
    private var guardUntil = 0L

    // A row of the Inbox's own on the sheet, and its section.
    private class Shown(
        val row: Look.ItemRow,
        val section: Section,
    )

    private val ager =
        object : Runnable {
            override fun run() {
                if (sheet == null) return
                update()
                MapView.getMapView()?.postDelayed(this, AGE_TICK_MS)
            }
        }

    /** Opens the Inbox, or opens it again: never two on screen. */
    fun show() {
        stop()
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(context).apply { addView(list) }
        val pill =
            look.chip("", { showNew() }, Look.Kind.STRONG).apply {
                visibility = View.GONE
                elevation = look.dp(4).toFloat()
            }
        val frame =
            FrameLayout(context).apply {
                addView(scroll)
                addView(
                    pill,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP or Gravity.CENTER_HORIZONTAL,
                    ),
                )
            }
        // Mark all read, in the header while anything is unread: every dot on this sheet goes, close enemies too; no Undo,
        // nothing leaves the list.
        val markAll = look.fitChip(context.getString(R.string.inbox_mark_all), ::markAllRead) // one line beside the title
        // No buzz waits for the buzz itself: its place stays, so Done never moves.
        val chips =
            listOf(
                look.chip(context.getString(R.string.alerts), ::alerts),
                look.chip(context.getString(R.string.inbox_no_buzz), ::chooseQuiet),
                look.chip(context.getString(R.string.done), { sheet?.dismiss() }, Look.Kind.STRONG),
            )
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(frame, listParams())
                addView(look.grid(chips, chips.size), look.rowParams()) // pinned: Done never scrolls away
            }
        this.list = list
        this.scroll = scroll
        this.pill = pill
        this.markAll = markAll
        strip = null // the last sheet's, if its close is still on its way
        reader.reset() // and what it read by looking
        fill(list)
        lateinit var dialog: Dialog
        dialog = look.sheet(body, WIDTH_DP, context.getString(R.string.inbox_name), top = markAll) { closed(dialog) }
        sheet = dialog
        reader.start(dialog)
        MapView.getMapView()?.apply {
            removeCallbacks(ager) // the last sheet's, still waiting
            postDelayed(ager, AGE_TICK_MS)
        }
    }

    fun stop() {
        sheet?.dismiss()
    }

    /** Ages, distances and the picture again, in place: e.g. a sub-unit's list over it was read. */
    fun refresh() {
        if (sheet != null) update()
    }

    /**
     * The Inbox changed, with [received] Received's rows now: what is unread and new since the list was filled, of every
     * kind, waits behind the pill; a row of Received read anywhere else loses its dot.
     */
    fun changed(received: List<ReceivedRow>) {
        markAllShown(received)
        val pill = pill ?: return
        feedRows.relight(received)
        arrive(received)
        timelinesRow?.let(timelines::dot)
        val fresh = UnreadOrder.fresh(UnreadOrder.unread(watcher.inbox, watcher.feeds, received), filled)
        if (fresh.isEmpty()) {
            pill.visibility = View.GONE
            return
        }
        val close = fresh.count { it.close }
        pill.text =
            if (close > 0) {
                context.resources.getQuantityString(R.plurals.inbox_pill_close, close, close)
            } else {
                context.resources.getQuantityString(R.plurals.inbox_pill_new, fresh.size, fresh.size)
            }
        pill.backgroundTintList = if (close > 0) ColorStateList.valueOf(Look.RED) else null
        pill.visibility = View.VISIBLE
    }

    // A dismissed sheet's state goes, unless a new sheet has replaced it meanwhile: dismissing is posted.
    private fun closed(dialog: Dialog) {
        if (sheet !== dialog) return
        reader.stop()
        MapView.getMapView()?.removeCallbacks(ager)
        shown.clear()
        feedRows.clear()
        strip = null
        newHeading = null
        tiles.clear()
        moreTile = null
        stripLine = null
        filled = emptyMap()
        sheet = null
        list = null
        top = null
        quietLeft = null
        pictureBox = null
        drawnPicture = null
        timelinesRow = null
        scroll = null
        pill = null
        markAll = null
    }

    // The new rows put in, the list back at the top; a tap meant for the old list is not taken for the new one.
    private fun showNew() {
        list?.let(::fill)
        scroll?.scrollTo(0, 0)
        guardUntil = SystemClock.uptimeMillis() + PILL_GUARD_MS
        pill?.visibility = View.GONE
    }

    private fun fill(list: LinearLayout) {
        list.removeAllViews()
        shown.clear()
        reader.clear()
        feedRows.clear()
        val now = System.currentTimeMillis()
        val at = watcher.situation(now)
        val rows = watcher.inbox.rows()
        val orbat = settings.orbat()
        val arrived = watcher.received(orbat)
        filled = UnreadOrder.filled(watcher.inbox, watcher.feeds, arrived)
        val myUnit = orbat.unit(settings.myUnitId())
        val top = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        this.top = top
        header(top)
        list.addView(top)
        // While close-enemy alerts are List only, the Inbox says so, with the way back.
        if (prefs().closeOff) {
            list.addView(
                look.chip(context.getString(R.string.inbox_close_off), ::alerts, Look.Kind.QUIET),
                look.rowParams(),
            )
        }
        // While my unit misses feeds to follow, or Data Sync is off, the Inbox says so, with the way to them: checked as
        // it fills, and never moved while open. Open Data Sync on the sheet closes the Inbox first.
        feeds.line(feeds.check())?.let { line ->
            list.addView(look.chip(line, { feeds.show(::stop) }, Look.Kind.QUIET), look.rowParams())
        }
        val offline = watcher.connection.offlineFor(SystemClock.elapsedRealtime())
        InboxStatus.lines(at.me, offline != null).forEach { list.addView(status(it, offline ?: 0L), look.rowParams()) }
        strip(list, arrived, now)
        timelinesRow = timelines.row().also { list.addView(it.view, look.rowParams()) }
        // The order switch, only while there is a report to order: Older's count.
        if (InboxOrder.offered(rows)) list.addView(orderRow(), look.rowParams())
        // Filled again once the phone turned: its cells go on one line or a name over a count ([InboxPicture.fill]).
        val box =
            object : LinearLayout(context) {
                override fun onConfigurationChanged(changed: Configuration?) {
                    super.onConfigurationChanged(changed)
                    MapView.getMapView()?.post(
                        object : Runnable {
                            override fun run() = refresh()
                        },
                    )
                }
            }.apply { orientation = LinearLayout.VERTICAL }
        pictureBox = box
        sectors = picture.near(orbat)
        drawnPicture = (picture.picture(orbat) to picture.turned()).also { picture.fill(box, it.first, orbat) }
        list.addView(box)
        // Newest lists every report in one list, Older's too: only the posts keep their sections.
        val order = settings.inboxOrder()
        val layout = order.layout(rows, watcher.inbox.listed())
        val live = layout.sections
        val flat = layout.flat
        // FOR YOU's notices about my marks head its section, before the posts.
        if (Section.FOR_YOU !in live && watcher.feeds.mine().isNotEmpty()) forYou(list, at.radius, now)
        live.forEach { (section, items) ->
            if (section == Section.FOR_YOU) {
                forYou(list, at.radius, now)
            } else {
                list.addView(look.heading(text.heading(section, at.radius, myUnit?.designation)), look.rowParams())
            }
            items.forEach { list.addView(row(it, section, now, orbat), look.rowParams()) }
        }
        // Never 'nothing new near you' unless a GPS fix was checked: not without one, nor from a set or last position.
        if (layout.nothingNew && InboxStatus.checked(at.me)) {
            list.addView(look.caption(context.getString(R.string.inbox_empty, text.radius(at.radius))), look.rowParams())
        }
        if (flat.isNotEmpty()) {
            list.addView(look.heading(context.getString(R.string.inbox_reports)), look.rowParams())
            flat.forEach { (section, report) -> list.addView(row(report, section, now, orbat), look.rowParams()) }
        }
        val close = rows[Section.CLOSE].orEmpty().mapTo(HashSet()) { it.key }
        feedRows.received(list, arrived, layout.listed, close, now, orbat, ::tap, received::show)
        if (order == InboxOrder.NEAREST) rows[Section.OLDER]?.let { older -> list.addView(fold(list, older, now, orbat), look.rowParams()) }
        // My unit comes only from a published ORBAT: before one, the Inbox says so instead of offering the built-in one.
        if (myUnit == null) {
            val unit =
                if (settings.inUse().unitsPublished) {
                    look.chip(context.getString(R.string.inbox_set_unit), { setUnit(orbat) })
                } else {
                    look.caption(context.getString(R.string.no_units_published))
                }
            list.addView(unit, look.rowParams())
        }
        markAllShown(arrived)
    }

    // Nearest threat or Newest for the enemy reports below, in one row's width: the choice is this device's own, and the
    // list is filled again on a tap.
    private fun orderRow(): View {
        val words = mapOf(InboxOrder.NEAREST to R.string.inbox_order_nearest, InboxOrder.NEWEST to R.string.inbox_order_newest)
        val orders = InboxOrder.entries
        val options = orders.map { context.getString(words.getValue(it)) to Look.LIGHT }
        return look.segmented(options, orders.indexOf(settings.inboxOrder())) {
            settings.setInboxOrder(orders[it])
            list?.let(::fill)
            pill?.visibility = View.GONE
        }
    }

    // Every key with a dot on this sheet, whatever its band: the strip's and the lists', and the folded older reports'.
    private fun unreadKeys(received: List<ReceivedRow>): Set<String> {
        val keys = UnreadOrder.unread(watcher.inbox, watcher.feeds, received).mapTo(HashSet()) { it.key }
        val older = watcher.inbox.rows()[Section.OLDER].orEmpty()
        older.filter { it.unread }.mapTo(keys) { it.key }
        return keys
    }

    // Mark all read: the dots go, the rows stay listed, the catch-up fold counts as opened.
    private fun markAllRead() {
        val received = watcher.received(settings.orbat())
        watcher.markRead(unreadKeys(received) + UnreadOrder.olderCopies(watcher.inbox, received))
        if (watcher.feeds.foldUnseen) watcher.foldOpened()
        reader.reset() // every dot goes, those of rows read by looking too
        strip = null // taken afresh as the list fills: nothing is unread, so no New
        list?.let(::fill) // and the chip with it
        pill?.visibility = View.GONE
    }

    // The chip shows while a dot does, rows read by looking included (they keep theirs until the sheet closes). Hidden it
    // keeps its place, so the header's height never changes under a finger.
    private fun markAllShown(received: List<ReceivedRow>) {
        val chip = markAll ?: return
        val dots = unreadKeys(received).isNotEmpty() || reader.looked.isNotEmpty() || watcher.feeds.foldUnseen
        chip.visibility = if (dots) View.VISIBLE else View.INVISIBLE
    }

    // The NEW strip, taken as the sheet opens and kept until it closes, the list filled again or not: what the badge
    // counted then, unread close enemies first, outlined in red, then the newest of any kind, at most [UnreadOrder.TILES]
    // tiles, the catch-up fold's last and '+n' for the rest. Its number, 'New (n)', is what its tiles and '+n' stand for,
    // and reading never changes it. None while nothing is unread. A tile with nothing to show is muted and does nothing,
    // as its row is; one whose observation is stale is muted and opens, as its row is.
    private fun strip(
        list: LinearLayout,
        arrived: List<ReceivedRow>,
        now: Long,
    ) {
        tiles.clear()
        moreTile = null
        newHeading = null
        stripLine = null
        val strip = UnreadOrder.refill(this.strip, UnreadOrder.badged(watcher.inbox, watcher.feeds, arrived), watcher.feeds.foldUnseen)
        this.strip = strip
        if (strip.count == 0) return
        newHeading = look.heading(context.getString(R.string.inbox_new, strip.count)).also { list.addView(it, look.rowParams()) }
        val views = ArrayList<View>()
        for (u in strip.tiles) {
            val r = (u as? Unread.Received)?.row
            val tile =
                look.tile("", label(u, arrived, now), TILE_DP, icon = icon(u), outline = Look.RED.takeIf { u.close }) { tap(u.key) }
            if (r != null && !text.shows(r)) {
                tile.alpha = GONE_ALPHA
                tile.isClickable = false
            }
            tiles.add(u to tile)
            views.add(tile)
        }
        if (strip.fold) {
            val caught = arrived.count { it.item?.caughtUp == true }
            val icon = context.getDrawable(R.drawable.ic_caught_up)
            views.add(look.tile("", context.getString(R.string.inbox_new_caught_up, caught), TILE_DP, icon = icon) { openFold() })
        }
        if (strip.more > 0) views.add(moreTile(strip.more))
        val grid = look.grid(views, UnreadOrder.TILES)
        stripLine = grid.getChildAt(0) as? LinearLayout
        list.addView(grid, look.rowParams())
        relight(arrived, now) // its items as they are now, the list filled again
    }

    // '+n', the strip's last place.
    private fun moreTile(n: Int): View =
        look.tile("", context.getString(R.string.inbox_new_more, n), TILE_DP) { more() }.also { moreTile = it }

    // What arrived while the sheet is open, with [arrived] Received's rows, a catch-up as one: the strip's number and '+n'
    // grow together, in place, '+n' taking the next free place, else the last, whose tile goes, a tap meant for it held
    // off as the pill's is; no other tile moves. A strip not on the list waits for the list to be filled again.
    private fun arrive(arrived: List<ReceivedRow>) {
        val built = strip ?: return
        val badged = UnreadOrder.badged(watcher.inbox, watcher.feeds, arrived)
        val strip = UnreadOrder.arrive(built, badged, watcher.feeds.foldUnseen, filled)
        this.strip = strip
        val line = stripLine ?: return
        if (strip.more == built.more) return
        newHeading?.text = context.getString(R.string.inbox_new, strip.count)
        val more = moreTile ?: moreTile(strip.more)
        look.relabel(more, context.getString(R.string.inbox_new_more, strip.more))
        val at = strip.moreAt
        val was = line.getChildAt(at)
        if (was !== more) {
            line.removeViewAt(at)
            line.addView(more, at, was.layoutParams)
            if (at < built.moreAt) guardUntil = SystemClock.uptimeMillis() + PILL_GUARD_MS
        }
        while (tiles.size > strip.tiles.size) tiles.removeAt(tiles.lastIndex)
    }

    // A tile's words: how far a report in a band is, else where the item came from, Received's word for it first; then
    // when it was. Gone from the map, only when, as its row says. Seen on an earlier day, only its full time, in the two
    // lines its width allows ('291842B' over 'DEC2026'): a tile has no room for it and a source or a distance.
    private fun label(
        u: Unread,
        arrived: List<ReceivedRow>,
        now: Long,
    ): String {
        val (from, time) =
            when (u) {
                is Unread.Listed -> {
                    when (val row = u.row) {
                        is Report -> {
                            if (u.removed) return text.removed(row.goneAt, now)
                            val source = arrived.firstOrNull { it.key == row.key }?.let(text::source) ?: feed(row)
                            (text.distance(row.distance, row.bearing).ifEmpty { null } ?: source) to row.time
                        }

                        is Notice -> {
                            context.getString(R.string.inbox_for_you) to row.since
                        }
                    }
                }

                is Unread.Received -> {
                    if (u.removed) return text.removed(u.row.item?.goneAt ?: u.row.since, now)
                    text.source(u.row) to text.observed(u.row)
                }

                is Unread.ForYou -> {
                    context.getString(R.string.inbox_for_you) to u.since
                }
            }
        val lines = shownLines(time, now)
        if (lines.size > 1) return lines.joinToString("\n")
        return listOfNotNull(from?.let { Display.ellipsised(it, MAX_TILE) }, lines.single()).joinToString("\n")
    }

    // A tile's picture: the item's symbol; for what is for me without one, the in-tray.
    private fun icon(u: Unread): Drawable? =
        text.icon(u, look.dp(TILE_DP)) ?: context.getDrawable(R.drawable.ic_inbox).takeUnless { u is Unread.Received }

    // '+n': the list scrolls to the first unread row no tile shows, else to Received; nothing is read.
    private fun more() {
        val list = list ?: return
        if (SystemClock.uptimeMillis() < guardUntil) return
        val skip = strip?.tiles.orEmpty().mapTo(HashSet()) { it.key }
        val unread = UnreadOrder.unread(watcher.inbox, watcher.feeds, watcher.received(settings.orbat())).mapTo(HashSet()) { it.key }
        val first =
            reader.tracked
                .filterKeys { it in unread && it !in skip }
                .values
                .filter { it.parent === list }
                .minByOrNull(list::indexOfChild)
        (first ?: feedRows.start)?.let(::scrollTo)
    }

    // The catch-up fold's tile: the fold opens in place, its unit off the badge, and the list scrolls to it.
    private fun openFold() {
        if (SystemClock.uptimeMillis() < guardUntil) return
        feedRows.openFold?.invoke()?.let(::scrollTo)
    }

    // The list scrolled to [view], one of its rows, once laid out.
    private fun scrollTo(view: View) {
        val scroll = scroll ?: return
        scroll.post(
            object : Runnable {
                override fun run() = scroll.smoothScrollTo(0, maxOf(0, view.top - look.dp(SCROLL_GAP_DP)))
            },
        )
    }

    // FOR YOU's heading and its notices about my marks.
    private fun forYou(
        list: LinearLayout,
        radius: Int,
        now: Long,
    ) {
        list.addView(look.heading(text.heading(Section.FOR_YOU, radius, null)), look.rowParams())
        feedRows.mine(list, now, ::tap, ::guard, removeFromRoles)
    }

    // 'Older reports (n)', which opens in place.
    private fun fold(
        list: LinearLayout,
        older: List<Row>,
        now: Long,
        orbat: Orbat,
    ): View {
        lateinit var fold: View
        fold =
            look.chip(context.getString(R.string.inbox_older, older.size), {
                val at = list.indexOfChild(fold)
                list.removeView(fold)
                older.forEachIndexed { index, row -> list.addView(row(row, Section.OLDER, now, orbat), at + index, look.rowParams()) }
            })
        return fold
    }

    private fun row(
        row: Row,
        section: Section,
        now: Long,
        orbat: Orbat,
    ): View {
        val icon =
            when (row) {
                is Report -> text.icon(row.sighting, look.dp(ICON_DP))
                is Notice -> text.icon(row, look.dp(ICON_DP))
            }
        val tone = (row as? Notice)?.post?.tone ?: Tone.NONE
        val item = look.itemRow(icon, text.outline(section), tone = tone) { tap(row.key) }
        item.dot.visibility = if (row.unread || row.key in reader.looked) View.VISIBLE else View.INVISIBLE
        text.fill(item, row, now, orbat, near(row.key, section, orbat), feed(row))
        shown[row.key] = Shown(item, section)
        if (row.unread) reader.track(row.key, item.view)
        return item.view
    }

    // Ages and distances, at most every half minute, of rows and tiles alike; a row gone from the Inbox greys out where
    // it is.
    private fun update() {
        val now = System.currentTimeMillis()
        val orbat = settings.orbat()
        val held =
            watcher.inbox
                .rows()
                .values
                .flatten()
                .associateBy { it.key }
        shown.forEach { (key, s) ->
            val row = held[key]
            if (row == null) s.row.view.alpha = GONE_ALPHA else text.fill(s.row, row, now, orbat, near(key, s.section, orbat), feed(row))
        }
        val arrived = watcher.received(orbat)
        feedRows.refresh(arrived, now, orbat)
        relight(arrived, now)
        top?.let(::refreshHeader)
        timelinesRow?.let(timelines::dot)
        // The picture and the header change in place, or are built again only when they changed: a rebuild every half
        // minute would drop a press under a finger and TalkBack's place.
        pictureBox?.let { box ->
            sectors = picture.near(orbat)
            val next = picture.picture(orbat) to picture.turned()
            if (next != drawnPicture) drawnPicture = next.also { picture.fill(box, it.first, orbat) }
        }
    }

    // The strip's tiles as their items are now, with [arrived] Received's rows: their words in place; one whose item is
    // gone, removed or stale greys where it is, and lights again once back and fresh. One with nothing to show stays muted.
    private fun relight(
        arrived: List<ReceivedRow>,
        now: Long,
    ) {
        for ((u, tile) in tiles) {
            val current = UnreadOrder.find(u.key, watcher.inbox, watcher.feeds, arrived)
            current?.let { look.relabel(tile, label(it, arrived, now)) }
            val muted =
                current == null || current.removed || (current is Unread.Listed && current.stale) ||
                    (current is Unread.Received && text.stale(current.row, now))
            if (tile.isClickable) tile.alpha = if (muted) GONE_ALPHA else 1f
        }
    }

    // The feed a change notice last named for a report, if NetText lets it show: a muted tag, a hint.
    private fun feed(row: Row): String? = text.feed((row as? Report)?.let { watcher.tags[it.key] }?.takeIf { !it.removed }?.feed)

    // The sub-unit a report in my unit's area lies near: 'near 3J'.
    private fun near(
        key: String,
        section: Section,
        orbat: Orbat,
    ): String? = sectors[key]?.takeIf { section == Section.AREA }?.let { orbat.unit(it)?.designation }

    // [action], unless the list was just rebuilt under the finger: a tap meant for the old list is not for this one.
    private fun guard(action: () -> Unit): () -> Unit =
        {
            if (SystemClock.uptimeMillis() >= guardUntil) action()
        }

    private fun tap(key: String) {
        if (SystemClock.uptimeMillis() < guardUntil) return
        watcher.markRead(listOf(key))
        sheet?.dismiss()
        open(key)
    }

    private fun status(
        line: StatusLine,
        offlineMs: Long,
    ) = look
        .caption(
            when (line) {
                StatusLine.NO_FIX -> context.getString(R.string.inbox_no_fix)
                StatusLine.NO_GPS -> context.getString(R.string.inbox_no_gps)
                StatusLine.OFFLINE -> context.getString(R.string.inbox_offline, text.lasted(0L, offlineMs))
            },
        ).apply { setTextColor(AGING) }

    // The Alerts sheet over the Inbox; the Inbox reads its settings again when it closes.
    private fun alerts() = alerts.show(prefs()) { list?.let(::fill) }

    // No buzz's line, while it is on, at [now]: how long is left; null while it is off.
    private fun quiet(now: Long): String? {
        val until = settings.inboxQuietUntil(now) ?: return null
        val left = (until - now) / MINUTE_MS
        val time =
            if (left >= MINUTES_PER_HOUR) {
                context.getString(R.string.inbox_hours_minutes, left / MINUTES_PER_HOUR, left % MINUTES_PER_HOUR)
            } else {
                context.getString(R.string.inbox_minutes, maxOf(1L, left))
            }
        return context.getString(R.string.inbox_quiet, time)
    }

    // The header as No buzz stands now: its minutes left in place, built again only when No buzz went on or off.
    private fun refreshHeader(top: LinearLayout) {
        val text = quiet(System.currentTimeMillis())
        val shown = quietLeft
        if (text != null && shown != null) {
            shown.text = text
        } else if ((text == null) != (shown == null)) {
            header(top)
        }
    }

    // No buzz, while it is on: how long is left, and Buzz on.
    private fun header(top: LinearLayout) {
        top.removeAllViews()
        quietLeft = null
        val text = quiet(System.currentTimeMillis()) ?: return
        val caption = look.caption(text).also { quietLeft = it }
        val line =
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(caption, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(
                    look.chip(context.getString(R.string.inbox_buzz_on), {
                        settings.setInboxQuiet(null, System.currentTimeMillis())
                        quietChanged()
                        header(top)
                    }),
                )
            }
        top.addView(line)
    }

    // No buzz for, on a sheet over the Inbox: it closes on the choice; a tap outside or Back changes nothing.
    private fun chooseQuiet() {
        lateinit var chooser: Dialog
        val hours = InboxPrefs.QUIET_HOURS
        val options = hours.map { context.getString(R.string.inbox_hours, it) to Look.LIGHT }
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(
                    look.segmented(options, hours.indexOf(settings.inboxQuietLast()), toggles = true) {
                        settings.setInboxQuiet(hours[it], System.currentTimeMillis())
                        chooser.dismiss()
                        quietChanged()
                        this@InboxSheet.top?.let(::header)
                    },
                )
                addView(look.caption(context.getString(R.string.inbox_no_buzz_hint)), look.rowParams())
            }
        chooser = look.sheet(body, Look.ASK_WIDTH_DP, context.getString(R.string.inbox_no_buzz_for))
    }

    // My unit, from the ORBAT picker: the local choice only, nothing placed on the map.
    private fun setUnit(orbat: Orbat) {
        UnitPicker(context, look).show(orbat, null, null) { unit ->
            settings.setMyUnitId(unit.id)
            watcher.refresh()
            list?.let(::fill)
        }
    }

    private companion object {
        const val WIDTH_DP = 400
        const val ICON_DP = 32
        const val TILE_DP = 32
        const val MAX_TILE = 10 // a feed's name on a tile, ellipsised
        const val SCROLL_GAP_DP = 8
        const val AGE_TICK_MS = 30_000L
        const val PILL_GUARD_MS = 400L
        const val GONE_ALPHA = 0.5f
        const val MINUTE_MS = 60_000L
        const val MINUTES_PER_HOUR = 60L
    }
}

/**
 * A sheet's scrolling list, added to the sheet's body with these, takes only the height the rows under it leave,
 * measured again on every layout, so its chip row stays on screen in either orientation and after a rotation.
 */
internal fun listParams() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
