package fi.opendefence.atak.main.inbox

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.inbox.AlertPrefs
import fi.opendefence.atak.main.core.inbox.InboxPrefs
import fi.opendefence.atak.main.core.inbox.InboxStatus
import fi.opendefence.atak.main.core.inbox.Notice
import fi.opendefence.atak.main.core.inbox.Report
import fi.opendefence.atak.main.core.inbox.Row
import fi.opendefence.atak.main.core.inbox.Section
import fi.opendefence.atak.main.core.inbox.StatusLine
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.marker.AGING
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.UnitPicker

/**
 * The Inbox: one dark sheet of lists, CLOSE first, each newest first, then the folded older reports; the status lines
 * whenever they are true, so an empty list never reads as all clear. Rows never move under a finger: what arrives
 * while it is open waits behind a pill, and only ages and distances change in place. A row is read when tapped, or
 * after 1.5 s on screen while the sheet has focus and the screen is on; its dot stays until the sheet closes.
 */
internal class InboxSheet(
    private val context: Context,
    private val engine: MarkerEngine,
    private val settings: Settings,
    private val watcher: SightingWatcher,
    private val text: InboxText,
    /** A row was tapped, and the sheet has closed: fly to its item. */
    private val open: (String) -> Unit,
    /** No buzz went on or off. */
    private val quietChanged: () -> Unit,
    private val picture: InboxPicture,
    /** The Timelines row near the top, and the sheets it opens. */
    private val timelines: TimelineSheets,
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
    private var sheet: Dialog? = null
    private var list: LinearLayout? = null
    private var top: LinearLayout? = null
    private var pictureBox: LinearLayout? = null
    private var timelinesRow: Look.ItemRow? = null
    private var sectors: Map<String, String?> = emptyMap()
    private var scroll: ScrollView? = null
    private var pill: Button? = null
    private var guardUntil = 0L

    // A row on the sheet, and its last material change when it was put there.
    private class Shown(
        val row: Look.ItemRow,
        val since: Long,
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
        fill(list)
        lateinit var dialog: Dialog
        dialog = look.sheet(body, WIDTH_DP, context.getString(R.string.inbox_name)) { closed(dialog) }
        sheet = dialog
        reader.start(dialog)
        MapView.getMapView()?.apply {
            removeCallbacks(ager) // the last sheet's, still waiting
            postDelayed(ager, AGE_TICK_MS)
        }
    }

    val showing: Boolean get() = sheet != null

    fun stop() {
        sheet?.dismiss()
    }

    /** Ages, distances and the picture again, in place: e.g. a sub-unit's list over it was read. */
    fun refresh() {
        if (sheet != null) update()
    }

    /** The Inbox changed: what is new waits behind the pill. */
    fun changed() {
        val pill = pill ?: return
        val fresh =
            watcher.inbox
                .rows()
                .filterKeys { it != Section.OLDER }
                .flatMap { (section, rows) -> rows.filter { it.unread && isNew(it) }.map { section } }
        if (fresh.isEmpty()) {
            pill.visibility = View.GONE
            return
        }
        val close = fresh.count { it == Section.CLOSE }
        pill.text =
            if (close > 0) {
                context.resources.getQuantityString(R.plurals.inbox_pill_close, close, close)
            } else {
                context.resources.getQuantityString(R.plurals.inbox_pill_new, fresh.size, fresh.size)
            }
        pill.backgroundTintList = if (close > 0) ColorStateList.valueOf(Look.RED) else null
        pill.visibility = View.VISIBLE
    }

    private fun isNew(row: Row): Boolean = shown[row.key]?.let { row.since > it.since } ?: true

    // A dismissed sheet's state goes, unless a new sheet has replaced it meanwhile: dismissing is posted.
    private fun closed(dialog: Dialog) {
        if (sheet !== dialog) return
        reader.stop()
        MapView.getMapView()?.removeCallbacks(ager)
        shown.clear()
        sheet = null
        list = null
        top = null
        pictureBox = null
        timelinesRow = null
        scroll = null
        pill = null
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
        val now = System.currentTimeMillis()
        val at = watcher.situation(now)
        val rows = watcher.inbox.rows()
        val orbat = settings.orbat()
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
        val offline = watcher.connection.offlineFor(SystemClock.elapsedRealtime())
        InboxStatus.lines(at.me, offline != null).forEach { list.addView(status(it, offline ?: 0L), look.rowParams()) }
        timelinesRow = timelines.row().also { list.addView(it.view, look.rowParams()) }
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        pictureBox = box
        val shownPicture = picture.picture(orbat)
        sectors = shownPicture?.sectors.orEmpty()
        picture.fill(box, shownPicture, orbat)
        list.addView(box)
        val live = rows.filterKeys { it != Section.OLDER }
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
        if (live.isEmpty() && InboxStatus.checked(at.me)) {
            list.addView(look.caption(context.getString(R.string.inbox_empty, text.radius(at.radius))), look.rowParams())
        }
        feedRows.feeds(list, live.values.flatten().mapTo(HashSet()) { it.key }, now, ::tap)
        rows[Section.OLDER]?.let { older -> list.addView(fold(list, older, now, orbat), look.rowParams()) }
        if (myUnit == null) list.addView(look.chip(context.getString(R.string.inbox_set_unit), { setUnit(orbat) }), look.rowParams())
    }

    // FOR YOU's heading and its notices about my marks.
    private fun forYou(
        list: LinearLayout,
        radius: Int,
        now: Long,
    ) {
        list.addView(look.heading(text.heading(Section.FOR_YOU, radius, null)), look.rowParams())
        feedRows.mine(list, now, ::tap, removeFromRoles)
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
        val item = look.itemRow(icon, text.outline(section)) { tap(row.key) }
        item.dot.visibility = if (row.unread) View.VISIBLE else View.INVISIBLE
        text.fill(item, row, now, orbat, near(row.key, section, orbat), feed(row))
        shown[row.key] = Shown(item, row.since, section)
        if (row.unread) reader.track(row.key, item.view)
        return item.view
    }

    // Ages and distances, at most every half minute; a row gone from the Inbox greys out where it is.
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
        top?.let(::header)
        timelinesRow?.let(timelines::dot)
        pictureBox?.let { box -> picture.picture(orbat).also { sectors = it?.sectors.orEmpty() }.let { picture.fill(box, it, orbat) } }
    }

    // The feed a change notice last named for a report, if NetText lets it show: a muted tag, a hint.
    private fun feed(row: Row): String? = text.feed((row as? Report)?.let { watcher.tags[it.key] }?.takeIf { !it.removed }?.feed)

    // The sub-unit a report in my unit's area lies near: 'near 3J'.
    private fun near(
        key: String,
        section: Section,
        orbat: Orbat,
    ): String? = sectors[key]?.takeIf { section == Section.AREA }?.let { orbat.unit(it)?.designation }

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
                StatusLine.OFFLINE -> context.getString(R.string.inbox_offline, text.age(0L, offlineMs))
            },
        ).apply { setTextColor(AGING) }

    // The Alerts sheet over the Inbox; the Inbox reads its settings again when it closes.
    private fun alerts() = alerts.show(prefs()) { list?.let(::fill) }

    // No buzz, while it is on: how long is left, and Buzz on.
    private fun header(top: LinearLayout) {
        top.removeAllViews()
        val now = System.currentTimeMillis()
        val until = settings.inboxQuietUntil(now) ?: return
        val left = (until - now) / MINUTE_MS
        val time =
            if (left >= MINUTES_PER_HOUR) {
                context.getString(R.string.inbox_hours_minutes, left / MINUTES_PER_HOUR, left % MINUTES_PER_HOUR)
            } else {
                context.getString(R.string.inbox_minutes, maxOf(1L, left))
            }
        val line =
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    look.caption(context.getString(R.string.inbox_quiet, time)),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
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
