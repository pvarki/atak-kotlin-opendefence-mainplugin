package fi.opendefence.atak.main.inbox

import android.app.Dialog
import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.inbox.EntryKind
import fi.opendefence.atak.main.core.inbox.FeedState
import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.inbox.TimelineEntry
import fi.opendefence.atak.main.core.inbox.TimelineHour
import fi.opendefence.atak.main.core.inbox.TimelineHours
import fi.opendefence.atak.main.core.inbox.TimelineLine
import fi.opendefence.atak.main.core.send.ListedFeed
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.told
import fi.opendefence.atak.main.send.clock
import fi.opendefence.atak.main.send.clockOffset
import fi.opendefence.atak.main.server.FeedReader
import fi.opendefence.atak.main.core.relevance.age as ageOf

/**
 * Timelines (owner rule R5, decision D-A): the Inbox's row that opens them; the list of my feeds, the others listed
 * folded under them; and one feed's last 24 h from TAK Server's history, on a sheet over the list, newest first under
 * the phone's hours. A change's row flies to its item on the map, or else shows where its history last put it; a
 * removal's row, and one with nothing to show, is muted. Opening a feed's timeline reads it. It only reads: my feeds
 * come from [FeedReader]'s rounds, and a feed not mine is read once, on a tap, and kept nowhere. Words from the network
 * pass NetText and are plain text.
 */
internal class TimelineSheets(
    private val context: Context,
    private val look: Look,
    private val reader: FeedReader,
    private val text: InboxText,
    /** A change's row was tapped and the sheets closed: fly to the item [uid] on the map, or, not null, pan to [where]. */
    private val fly: (uid: String, where: Point?) -> Unit,
    /** A timeline was read: the Inbox's row follows. */
    private val changed: () -> Unit,
) {
    private var list: Dialog? = null
    private var rows: LinearLayout? = null
    private var timeline: Dialog? = null
    private var othersOpen = false
    private var reading: ListedFeed? = null // a feed not mine whose one read is under way

    /** The Inbox's row, near its top: Timelines, its dot on while one of my feeds has a change unread. */
    fun row(): Look.ItemRow =
        look.itemRow(context.getDrawable(R.drawable.ic_timeline), null) { show() }.also {
            it.title.text = context.getString(R.string.timelines)
            it.caption.text = context.getString(R.string.timelines_line)
            dot(it)
        }

    /** [row]'s dot as my feeds stand now. */
    fun dot(row: Look.ItemRow) {
        val unread = reader.mine.feeds.any { it.timeline?.unread?.isNotEmpty() == true }
        row.dot.visibility = if (unread) View.VISIBLE else View.INVISIBLE
    }

    /** The list of my feeds, on a sheet over the Inbox, which dims. */
    fun show() {
        stop()
        othersOpen = false
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        this.rows = rows
        fill(rows)
        val done = look.chip(context.getString(R.string.done), { list?.dismiss() }, Look.Kind.STRONG)
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(ScrollView(context).apply { addView(rows) }, listParams())
                addView(look.grid(listOf(done), 1), look.rowParams())
            }
        lateinit var sheet: Dialog
        sheet =
            look.sheet(body, WIDTH_DP, context.getString(R.string.timelines)) {
                if (list === sheet) {
                    list = null
                    this.rows = null
                    reading = null
                }
            }
        list = sheet
    }

    /** A round of reads ended: the list on screen follows, unless a timeline is over it. */
    fun refresh() {
        if (timeline == null) rows?.let(::fill)
    }

    fun stop() {
        timeline?.dismiss()
        list?.dismiss()
    }

    // My feeds, then 'Other feeds (n)', which opens in place on the first [MAX_OTHERS].
    private fun fill(rows: LinearLayout) {
        rows.removeAllViews()
        val mine = reader.mine
        val now = System.currentTimeMillis()
        val midnight = TimelineHours.start(now, TimelineHours.DAY_MS, clockOffset(now))
        mine.feeds.forEach { rows.addView(feedRow(it, now, midnight), look.rowParams()) }
        if (mine.feeds.isEmpty()) {
            val empty = if (mine.listed) R.string.timelines_none_mine else R.string.timelines_no_list
            rows.addView(look.caption(context.getString(empty)), look.rowParams())
        }
        val others = mine.others
        if (others.isEmpty()) return
        if (!othersOpen) {
            val fold =
                look.chip(context.getString(R.string.timelines_others, others.size), {
                    othersOpen = true
                    fill(rows)
                }, Look.Kind.QUIET)
            rows.addView(fold, look.rowParams())
            return
        }
        rows.addView(look.heading(context.getString(R.string.timelines_others_open)), look.rowParams())
        others.take(MAX_OTHERS).forEach { rows.addView(otherRow(it), look.rowParams()) }
    }

    // One of my feeds: its name, its last change and today's count, or how its last read went.
    private fun feedRow(
        state: FeedState,
        now: Long,
        midnight: Long,
    ): View {
        val item = look.itemRow(context.getDrawable(R.drawable.ic_timeline), null) { open(state.feed) }
        val t = state.timeline
        item.dot.visibility = if (t?.unread?.isNotEmpty() == true) View.VISIBLE else View.INVISIBLE
        item.title.text = state.feed.name
        val last = t?.rows?.firstOrNull()
        item.caption.text =
            if (last != null) {
                val today = TimelineHours.count(t, midnight)
                context.resources.getQuantityString(R.plurals.timelines_feed_line, today, ago(last.serverTime, now), today)
            } else {
                line(state, now, midnight, empty = true)
            }
        return item.view
    }

    // A listed feed not mine: muted, read once on a tap.
    private fun otherRow(feed: ListedFeed): View {
        val item = look.itemRow(context.getDrawable(R.drawable.ic_timeline), null) { readOnce(feed) }
        item.view.alpha = MUTED_ALPHA
        item.title.text = feed.name
        if (reading?.guid == feed.guid) {
            item.caption.text = context.getString(R.string.timelines_reading)
        } else {
            item.caption.visibility = View.GONE
        }
        return item.view
    }

    private fun readOnce(feed: ListedFeed) {
        if (reading != null) return
        reading = feed
        rows?.let(::fill)
        reader.readOnce(feed) { state ->
            if (reading === feed) {
                reading = null
                rows?.let(::fill)
                timeline(state)
            }
        }
    }

    // One of my feeds' timeline over the list: its changes are read, their dots still shown on it.
    private fun open(feed: ListedFeed) {
        val state = reader.mine.feeds.firstOrNull { it.feed.guid == feed.guid } ?: return
        reader.mine.read(feed)
        timeline(state)
        changed()
    }

    private fun timeline(state: FeedState) {
        timeline?.dismiss()
        val now = System.currentTimeMillis()
        val offset = clockOffset(now)
        val midnight = TimelineHours.start(now, TimelineHours.DAY_MS, offset)
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        rows.addView(look.caption(line(state, now, midnight, empty = false)))
        val hours = state.timeline?.let { TimelineHours.of(it, offset, now) }.orEmpty()
        if (hours.isEmpty() && state.line(reader.connected) == TimelineLine.LAST_24_H) {
            rows.addView(look.caption(context.getString(R.string.timeline_nothing)), look.rowParams())
        }
        addHours(rows, hours, midnight)
        lateinit var sheet: Dialog
        val done = look.chip(context.getString(R.string.done), { sheet.dismiss() }, Look.Kind.STRONG)
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(ScrollView(context).apply { addView(rows) }, listParams())
                addView(look.grid(listOf(done), 1), look.rowParams())
            }
        sheet =
            look.sheet(body, WIDTH_DP, state.feed.name) {
                if (timeline === sheet) timeline = null
                refresh()
                changed()
            }
        timeline = sheet
    }

    // The hours' headings and entries, [SHOWN] entries at a time: 'Older changes (n)' adds the next in place. The map
    // is asked for each item once.
    private fun addHours(
        rows: LinearLayout,
        hours: List<TimelineHour>,
        midnight: Long,
    ) {
        val found = HashMap<String, Boolean>()
        val self = MapView.getDeviceUid()
        val lines: MutableList<Line> = ArrayList()
        for (hour in hours) {
            lines.add(Line(false) { look.heading(at(hour.start, midnight)) })
            for (e in hour.entries) {
                lines.add(Line(true) { entry(e, found.getOrPut(e.row.change.uid) { onMap(e.row.change.uid) }, self) })
            }
        }
        reveal(rows, lines, 0, lines.count { it.entry })
    }

    // [lines] from [start] up to the next [SHOWN] entries, then the fold over the [left] entries after them.
    private fun reveal(
        rows: LinearLayout,
        lines: List<Line>,
        start: Int,
        left: Int,
    ) {
        var i = start
        var shown = 0
        while (i < lines.size && shown < SHOWN) {
            if (lines[i].entry) shown++
            rows.addView(lines[i++].view(), look.rowParams())
        }
        val next = i
        val rest = left - shown
        if (rest <= 0) return
        lateinit var fold: View
        fold =
            look.chip(context.getString(R.string.timeline_older, rest), {
                rows.removeView(fold)
                reveal(rows, lines, next, rest)
            })
        rows.addView(fold, look.rowParams())
    }

    // A heading or an [entry] of a timeline, built when shown.
    private class Line(
        val entry: Boolean,
        val view: () -> View,
    )

    // One change: its item's frame and title, what became of it, by whom and when; 'Show where' for an item not on
    // the map whose history gives a place. A removal, or a change with nothing to show, is muted and does nothing.
    private fun entry(
        e: TimelineEntry,
        there: Boolean,
        self: String?,
    ): View {
        val change = e.row.change
        val removed = e.kind == EntryKind.REMOVED
        val item = look.itemRow(text.frame(change.type, look.dp(ICON_DP)), null) { tapped(change.uid, e.where) }
        item.dot.visibility = if (e.unread) View.VISIBLE else View.INVISIBLE
        item.title.text = text.title(change)
        val kind =
            when {
                e.kind == EntryKind.NEW -> context.getString(R.string.timeline_new)
                removed -> context.getString(R.string.timeline_removed)
                e.count > 1 -> context.getString(R.string.timeline_changed_times, e.count)
                else -> context.getString(R.string.timeline_changed)
            }
        val by = if (self != null && change.creator == self) context.getString(R.string.by_you) else text.by(change.creator)
        item.caption.text = listOfNotNull(kind, by, clock(e.row.serverTime)).joinToString(SEPARATOR)
        if (!removed && !there && e.where != null) {
            item.distance.text = context.getString(R.string.timeline_show_where)
            item.distance.setTextColor(Look.ACCENT)
        }
        if (removed) item.title.setTextColor(Look.MUTED)
        if (removed || (!there && e.where == null)) {
            item.view.isClickable = false
            item.view.alpha = MUTED_ALPHA
        }
        return item.view
    }

    // On the map, the item itself; else the place its history last gave; else nothing to show.
    private fun tapped(
        uid: String,
        where: Point?,
    ) {
        val there = onMap(uid)
        if (!there && where == null) return
        stop()
        fly(uid, where.takeUnless { there })
    }

    private fun onMap(uid: String) = MapView.getMapView()?.rootGroup?.deepFindUID(uid) != null

    // The line over a timeline, 'Last 24 h · as of 12:09'; with [empty], a feed row's words when it has no change.
    // An 'as of' older than the 24 h shown is left out.
    private fun line(
        state: FeedState,
        now: Long,
        midnight: Long,
        empty: Boolean,
    ): String {
        val from = state.timeline?.from ?: now
        val words =
            when (state.line(reader.connected)) {
                TimelineLine.LAST_24_H -> {
                    context.getString(if (empty) R.string.timeline_nothing else R.string.timeline_last_24h)
                }

                TimelineLine.SINCE -> {
                    context.getString(
                        if (from <
                            midnight
                        ) {
                            R.string.timeline_since_yesterday
                        } else {
                            R.string.timeline_since
                        },
                        clock(from),
                    )
                }

                TimelineLine.NOT_AVAILABLE -> {
                    context.getString(R.string.timeline_not_available)
                }

                TimelineLine.OFFLINE -> {
                    context.getString(R.string.timeline_offline)
                }
            }
        val asOf = state.timeline?.asOf
        return when {
            empty || asOf == null || asOf < now - TimelineHours.DAY_MS -> words
            asOf < midnight -> context.getString(R.string.timeline_as_of_yesterday, words, clock(asOf))
            else -> context.getString(R.string.timeline_as_of, words, clock(asOf))
        }
    }

    // An hour's heading: '12:00', or 'Yesterday 23:00' before [midnight].
    private fun at(
        hour: Long,
        midnight: Long,
    ): String = if (hour < midnight) context.getString(R.string.timeline_yesterday, clock(hour)) else clock(hour)

    // 'now', or '6 min ago', as the map labels say it.
    private fun ago(
        time: Long,
        now: Long,
    ): String {
        val age = ageOf(time, now)
        return if (age.now) context.getString(R.string.age_now) else context.getString(R.string.label_ago, told(context, age))
    }

    private companion object {
        const val WIDTH_DP = 400
        const val ICON_DP = 32
        const val SHOWN = 50 // entries built at a time; the rest wait behind a fold
        const val MAX_OTHERS = 16
        const val SEPARATOR = " · "
        const val MUTED_ALPHA = 0.5f
    }
}
