package fi.opendefence.atak.main.inbox

import android.app.Dialog
import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.inbox.DirectLine
import fi.opendefence.atak.main.core.inbox.EntryKind
import fi.opendefence.atak.main.core.inbox.FeedEdit
import fi.opendefence.atak.main.core.inbox.FeedState
import fi.opendefence.atak.main.core.inbox.GapKind
import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.inbox.SeenEntry
import fi.opendefence.atak.main.core.inbox.SeenKind
import fi.opendefence.atak.main.core.inbox.TimelineEntry
import fi.opendefence.atak.main.core.inbox.TimelineHour
import fi.opendefence.atak.main.core.inbox.TimelineHours
import fi.opendefence.atak.main.core.inbox.TimelineLine
import fi.opendefence.atak.main.core.send.ListedFeed
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.told
import fi.opendefence.atak.main.send.DataSyncFeeds
import fi.opendefence.atak.main.send.clock
import fi.opendefence.atak.main.send.clockOffset
import fi.opendefence.atak.main.server.FeedReader
import fi.opendefence.atak.main.core.relevance.age as ageOf

/**
 * Timelines (owner rule R5, decisions D-A and D-B): the Inbox's row that opens them; the list of my feeds, then Direct,
 * the others listed folded under them; one feed's last 24 h from TAK Server's history, or Direct's from the seen log,
 * on a sheet over the list, newest first under the phone's hours, an hour's files' changes counted on one muted line. A
 * change's row opens its item's card, on the map or where its history last put it; a removal's row, and one with nothing
 * to show, is muted. A feed's timeline offers Data Sync's full history where Data Sync is loaded, never on developer
 * ATAK. The card's history row opens a feed's timeline at its item, its changes outlined. Opening a timeline reads it.
 * It only reads: my feeds come from [FeedReader]'s rounds, and a feed not mine is read once, on a tap, and kept only
 * while its timeline, or a card opened from it, is open. Words from the network pass NetText and are plain text.
 */
internal class TimelineSheets(
    private val context: Context,
    private val look: Look,
    private val reader: FeedReader,
    private val watcher: SightingWatcher,
    private val text: InboxText,
    /** Data Sync's timeline of [feed] on the TAK [server], at the item [item] if any, once ODMain's sheets close. */
    private val dataSync: (feed: String, server: String?, item: String?) -> Unit,
    /** A change's row was tapped and the sheets closed: the card of the item [uid], from the feed timeline [state] if any. */
    private val card: (uid: String, state: FeedState?) -> Unit,
    /** A timeline was read: the Inbox's row follows. */
    private val changed: () -> Unit,
) {
    private var list: Dialog? = null
    private var rows: LinearLayout? = null
    private var timeline: Dialog? = null
    private var othersOpen = false
    private var reading: ListedFeed? = null // a feed not mine whose one read is under way
    private val seen = watcher.feeds.seen // what came directly, Direct's timeline

    /** The Inbox's row, near its top: Timelines, its dot on while one of my feeds, or Direct, has a change unread. */
    fun row(): Look.ItemRow =
        look.itemRow(context.getDrawable(R.drawable.ic_timeline), null) { show() }.also {
            it.title.text = context.getString(R.string.timelines)
            it.caption.text = context.getString(R.string.timelines_line)
            dot(it)
        }

    /** [row]'s dot as my feeds and Direct stand now. */
    fun dot(row: Look.ItemRow) {
        val unread = reader.mine.feeds.any { it.timeline?.unread?.isNotEmpty() == true } || seen.entries.any { !it.read }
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

    // My feeds, Direct, then 'Other feeds (n)', which opens in place on the first [MAX_OTHERS].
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
        rows.addView(directRow(now, midnight), look.rowParams())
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
        val t = state.timeline
        val last = t?.let(TimelineHours::last)
        val today = t?.let { TimelineHours.count(it, midnight) } ?: 0
        val empty = line(state, now, midnight, empty = true)
        return sourceRow(state.feed.name, t?.unread?.isNotEmpty() == true, last, today, empty, now) { open(state.feed.guid) }
    }

    // Direct, what came straight to this phone: its last change and today's count, or since when it watches.
    private fun directRow(
        now: Long,
        midnight: Long,
    ): View {
        val title = context.getString(R.string.inbox_direct)
        val last = seen.entries.lastOrNull()?.at
        val today = TimelineHours.count(seen, midnight)
        return sourceRow(title, seen.entries.any { !it.read }, last, today, directLine(now, midnight, empty = true), now) { direct() }
    }

    // A source of the list, [title]: its dot while [unread]; its [last] change and [today]'s count, else [empty].
    private fun sourceRow(
        title: String,
        unread: Boolean,
        last: Long?,
        today: Int,
        empty: String,
        now: Long,
        open: () -> Unit,
    ): View {
        val item = look.itemRow(context.getDrawable(R.drawable.ic_timeline), null, open)
        item.dot.visibility = if (unread) View.VISIBLE else View.INVISIBLE
        item.title.text = title
        item.caption.text =
            if (last != null) {
                context.resources.getQuantityString(R.plurals.timelines_feed_line, today, ago(last, now), today)
            } else {
                empty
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

    /**
     * The timeline of my feed [guid], over the list when it is open: its changes are read, their dots still shown on it.
     * With [at], it opens at that item's newest change, each of its changes outlined.
     */
    fun open(
        guid: String,
        at: String? = null,
    ) {
        val state = reader.mine.feeds.firstOrNull { it.feed.guid == guid } ?: return
        reader.mine.read(state.feed)
        timeline(state, at)
        changed()
    }

    private fun timeline(
        state: FeedState,
        focus: String? = null,
    ) {
        val now = System.currentTimeMillis()
        val offset = clockOffset(now)
        val midnight = TimelineHours.start(now, TimelineHours.DAY_MS, offset)
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        rows.addView(look.caption(line(state, now, midnight, empty = false)))
        val hours = state.timeline?.let { TimelineHours.of(it, offset, now) }.orEmpty()
        if (hours.isEmpty() && state.line(reader.connected) == TimelineLine.LAST_24_H) {
            rows.addView(look.caption(context.getString(R.string.timeline_nothing)), look.rowParams())
        }
        sheet(state.feed.name, rows, addHours(rows, hours, midnight, state, focus), fullHistory(state.feed))
    }

    // 'Full history in Data Sync', of [feed]: only where Data Sync is loaded, never on developer ATAK (design D6).
    private fun fullHistory(feed: ListedFeed): View? {
        if (!DataSyncFeeds.loaded()) return null
        val words = context.getString(R.string.timeline_data_sync)
        val glyph = context.getDrawable(R.drawable.ic_timeline)
        return look.chip(words, { dataSync(feed.name, feed.server, null) }, Look.Kind.QUIET, glyph = glyph)
    }

    /**
     * Direct's timeline (design §2.5): what came straight to this phone in the last 24 h, as the seen log holds it, when
     * ODMain did not run or no TAK server was connected, and since when it watches. Shown, its entries are read, their
     * dots still on it: in Received too, as one read state.
     */
    private fun direct() {
        val now = System.currentTimeMillis()
        val offset = clockOffset(now)
        val midnight = TimelineHours.start(now, TimelineHours.DAY_MS, offset)
        val lines = TimelineHours.direct(seen, offset, now)
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        rows.addView(look.caption(directLine(now, midnight, empty = lines.none { it is DirectLine.Seen })))
        val paged =
            lines.map { line ->
                when (line) {
                    is DirectLine.Hour -> {
                        PagedLine(false) { look.heading(at(line.start, midnight)) }
                    }

                    is DirectLine.Gap -> {
                        val words = if (line.kind == GapKind.ATAK_OFF) R.string.timeline_atak_off else R.string.timeline_offline_gap
                        PagedLine(false) { look.caption(context.getString(words, clock(line.from), clock(line.to))) }
                    }

                    is DirectLine.Before -> {
                        PagedLine(
                            false,
                        ) { look.caption(since(line.since, midnight, R.string.timeline_before, R.string.timeline_before_yesterday)) }
                    }

                    is DirectLine.Seen -> {
                        PagedLine(true) { seenRow(line.entry) }
                    }
                }
            }
        look.reveal(rows, paged, SHOWN, { context.getString(R.string.timeline_older, it) })
        sheet(context.getString(R.string.timeline_direct), rows, null)
        watcher.markRead(seen.entries.filter { !it.read }.map { it.uid })
    }

    // [rows] on a timeline's sheet titled [title], over the list when it is open, [below] them if any; once laid out,
    // [first] at the top.
    private fun sheet(
        title: String,
        rows: LinearLayout,
        first: View?,
        below: View? = null,
    ) {
        timeline?.dismiss()
        lateinit var sheet: Dialog
        val done = look.chip(context.getString(R.string.done), { sheet.dismiss() }, Look.Kind.STRONG)
        val scroll = ScrollView(context).apply { addView(rows) }
        val body =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(scroll, listParams())
                below?.let { addView(it, look.rowParams()) }
                addView(look.grid(listOf(done), 1), look.rowParams())
            }
        sheet =
            look.sheet(body, WIDTH_DP, title) {
                if (timeline === sheet) timeline = null
                refresh()
                changed()
            }
        timeline = sheet
        // Once laid out, the item's newest change at the top.
        first?.let { view ->
            scroll.post(
                object : Runnable {
                    override fun run() = scroll.scrollTo(0, maxOf(0, view.top - look.dp(SCROLL_GAP_DP)))
                },
            )
        }
    }

    // The hours' headings and entries of [state]'s timeline, [SHOWN] entries at a time, and at least down to the item
    // [focus]'s newest: 'Older changes (n)' adds the next in place. The map is asked for each item once. The item's
    // newest entry, if built.
    private fun addHours(
        rows: LinearLayout,
        hours: List<TimelineHour>,
        midnight: Long,
        state: FeedState,
        focus: String?,
    ): View? {
        val found = HashMap<String, Boolean>()
        val self = MapView.getDeviceUid()
        val lines: MutableList<PagedLine> = ArrayList()
        var first: View? = null
        for (hour in hours) {
            lines.add(PagedLine(false) { look.heading(at(hour.start, midnight)) })
            val files = hour.files.takeIf { it.isNotEmpty() }?.let { PagedLine(false) { fileChanges(it) } }
            for ((i, e) in hour.entries.withIndex()) {
                if (i == hour.filesAt) files?.let(lines::add)
                val uid = e.row.change.uid
                val focused = uid == focus
                lines.add(
                    PagedLine(true) {
                        val view = entry(e, found.getOrPut(uid) { onMap(uid) }, self, state, focused)
                        if (focused) first = first ?: view
                        view
                    },
                )
            }
            if (hour.filesAt == hour.entries.size) files?.let(lines::add)
        }
        val reach = hours.flatMap { it.entries }.indexOfFirst { it.row.change.uid == focus } + 1
        look.reveal(rows, lines, SHOWN, { context.getString(R.string.timeline_older, it) }, first = maxOf(SHOWN, reach))
        return first
    }

    // One change of [state]'s timeline: its item's frame and title, what became of it, by whom and when; 'Show where'
    // for an item not on the map whose history gives a place; [outlined] in accent, the item the card opened it at. A
    // removal, or a change with nothing to show, is muted and does nothing.
    private fun entry(
        e: TimelineEntry,
        there: Boolean,
        self: String?,
        state: FeedState,
        outlined: Boolean,
    ): View {
        val change = e.row.change
        val removed = e.kind == EntryKind.REMOVED
        val item =
            look.itemRow(
                text.frame(change.type, look.dp(ICON_DP)),
                Look.ACCENT.takeIf { outlined },
            ) { tapped(change.uid, e.where, state) }
        item.dot.visibility = if (e.unread) View.VISIBLE else View.INVISIBLE
        item.title.text = text.title(change)
        val by = if (self != null && change.creator == self) context.getString(R.string.by_you) else text.by(change.creator)
        val what = became(e.kind == EntryKind.NEW, removed, e.count)
        item.caption.text = listOfNotNull(what, by, clock(e.row.serverTime)).joinToString(SEPARATOR)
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

    // An hour's files' changes, at [times], newest first: counted, never named, on a muted line.
    private fun fileChanges(times: List<Long>): View {
        val count = context.resources.getQuantityString(R.plurals.timeline_files, times.size, times.size)
        return look.caption(listOf(count, clock(times.first())).joinToString(SEPARATOR))
    }

    // One entry of Direct's timeline: its mark's frame and title, what became of it, by whom and when. A mark still a row
    // of Received opens its card; a removal, or a mark gone, is muted and does nothing.
    private fun seenRow(e: SeenEntry): View {
        val live = e.kind != SeenKind.REMOVED && watcher.feeds[e.uid]?.let { it.edit != FeedEdit.REMOVED } == true
        val item =
            look.itemRow(text.frame(e.cotType, look.dp(ICON_DP)), null) {
                if (live) {
                    stop()
                    card(e.uid, null)
                }
            }
        item.dot.visibility = if (e.read) View.INVISIBLE else View.VISIBLE
        item.title.text = text.title(e)
        val what = became(e.kind == SeenKind.NEW, e.kind == SeenKind.REMOVED, e.count)
        item.caption.text = listOfNotNull(what, text.author(e), clock(e.at)).joinToString(SEPARATOR)
        if (e.kind == SeenKind.REMOVED) item.title.setTextColor(Look.MUTED)
        if (!live) {
            item.view.isClickable = false
            item.view.alpha = MUTED_ALPHA
        }
        return item.view
    }

    // What became of an item, in words: new, removed, or changed [count] times.
    private fun became(
        new: Boolean,
        removed: Boolean,
        count: Int,
    ): String =
        when {
            new -> context.getString(R.string.timeline_new)
            removed -> context.getString(R.string.timeline_removed)
            count > 1 -> context.getString(R.string.timeline_changed_times, count)
            else -> context.getString(R.string.timeline_changed)
        }

    // The card of the item on the map, or of one whose history last gave a place, from [state]; else nothing to show.
    private fun tapped(
        uid: String,
        where: Point?,
        state: FeedState,
    ) {
        if (!onMap(uid) && where == null) return
        stop()
        card(uid, state)
    }

    // The line over a timeline, 'Last 24 h · as of 12:09'; with [empty], a feed row's words when it has no change.
    // An 'as of' older than the 24 h shown is left out.
    private fun line(
        state: FeedState,
        now: Long,
        midnight: Long,
        empty: Boolean,
    ): String {
        val words =
            when (state.line(reader.connected)) {
                TimelineLine.LAST_24_H -> {
                    context.getString(if (empty) R.string.timeline_nothing else R.string.timeline_last_24h)
                }

                TimelineLine.SINCE -> {
                    since(state.timeline?.from ?: now, midnight)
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

    // The line over Direct's timeline, or with [empty] its row's words when nothing came: 'Last 24 h' once this phone
    // has watched that long, else since when.
    private fun directLine(
        now: Long,
        midnight: Long,
        empty: Boolean,
    ): String =
        when {
            seen.since > now - TimelineHours.DAY_MS -> since(seen.since, midnight)
            empty -> context.getString(R.string.timeline_nothing)
            else -> context.getString(R.string.timeline_last_24h)
        }

    // [today]'s words for [time], 'Since 09:14', or [yesterday]'s before [midnight], 'Since yesterday 23:10'.
    private fun since(
        time: Long,
        midnight: Long,
        today: Int = R.string.timeline_since,
        yesterday: Int = R.string.timeline_since_yesterday,
    ): String = context.getString(if (time < midnight) yesterday else today, clock(time))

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
        const val SCROLL_GAP_DP = 8
        const val SEPARATOR = " · "
        const val MUTED_ALPHA = 0.5f
    }
}

/** Whether the item [uid] is on the map now. */
internal fun onMap(uid: String) = MapView.getMapView()?.rootGroup?.deepFindUID(uid) != null
