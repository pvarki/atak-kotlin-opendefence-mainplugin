package fi.opendefence.atak.main.inbox

import android.app.Dialog
import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.inbox.FeedState
import fi.opendefence.atak.main.core.inbox.LaneFolds
import fi.opendefence.atak.main.core.inbox.LaneOrder
import fi.opendefence.atak.main.core.inbox.LocalClock
import fi.opendefence.atak.main.core.inbox.OlderAsks
import fi.opendefence.atak.main.core.inbox.TimelineAxis
import fi.opendefence.atak.main.core.inbox.TimelineHistory
import fi.opendefence.atak.main.core.inbox.TimelineHours
import fi.opendefence.atak.main.core.inbox.TimelineLanes
import fi.opendefence.atak.main.core.inbox.TimelineLine
import fi.opendefence.atak.main.core.send.ListedFeed
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.send.DataSyncFeeds
import fi.opendefence.atak.main.send.clockOffset
import fi.opendefence.atak.main.server.FeedReader

/**
 * Timelines: the Inbox's row that opens them, and their sheet: my feeds and Direct, the busiest first as it opens, each
 * a lane on one time axis as far back as this phone's Timeline history reaches, 7 days unless set shorter, left to
 * right, opened at now on the last 24 h, from their oldest change to now; − and +, or a pinch, zoom it out to all of
 * it; the feeds not mine folded under them. Each lane folds to its line, with a strip of ticks where its changes are,
 * on a tap on it: every lane starts folded, and this phone keeps each one's fold, mine, Direct's and those not mine
 * alike. A feed's lane is its history from TAK Server, Direct's what came straight to this phone, as the seen log holds
 * it; what the log cannot know is in the lane's info, its ⓘ. Each change is a mark at its time, one pill: the item's
 * symbol and short name, before the symbol near now, and under the name, very small, who added it; a dot on a new one's
 * symbol, '×3' after one changed three times, a removed one muted with a '−'; outlined while unread; an hour's files'
 * changes one small muted chip; marks that crowd give up their names, and only those whose symbols would touch merge
 * into a count mark, which lists them: the symbol of its newest item not removed, that one's name where it fits, and
 * always '+4'. A mark, or a row of a count mark's list, opens its item's details over the timelines ([MarkSheet]),
 * whose Close and go to closes them and opens its card, on the map or where its history last put it; an hour's files'
 * changes open nothing. A lane's ⓘ tells how its last read went and, where Data Sync is loaded but never on developer
 * ATAK, offers Data Sync's full history. The card's history row opens the sheet at its item, its marks filled in
 * accent. A lane is read once it has been on screen unfolded, its marks still outlined while the sheet is open. While
 * open, the sheet keeps its time and its size: a change that arrives shows 'Update', which brings the lanes up to now
 * on a tap, and a zoom never moves the title's row. It only reads: my feeds come from [FeedReader]'s rounds, which read
 * a day; a lane of mine reads its older history once an opening at most ([OlderAsks]), as the user unfolds it, which it
 * does with no change too while the Timeline history reaches past what it holds, or, unfolded, scrolls or zooms back
 * past what was read, one read at a time, those not yet sent dropped as the sheet closes; its line says so while it
 * reads and where older changes are not shown, and they come in where the lanes stand, in the sheet open as they come,
 * whichever opening asked, once the lanes are still, a newer change with them still waiting for 'Update'; a folded lane
 * shows only what was read. A feed not mine is read once, on a tap, a lane while the sheet, or a card opened from it,
 * is open. Words from the network pass NetText and are plain text.
 *
 * This is the sheet's life and its older reads. [TimelineLaneBuilder] makes the lanes, [TimelineWords] words them, and
 * [TimelineLanes] orders them and sees a change arrive.
 */
internal class TimelineSheets(
    private val context: Context,
    private val look: Look,
    /** Where this phone keeps each lane's fold. */
    private val settings: Settings,
    private val reader: FeedReader,
    private val watcher: SightingWatcher,
    private val text: InboxText,
    /** Data Sync's timeline of [feed] on the TAK [server], at the item [item] if any, once ODMain's sheets close. */
    private val dataSync: (feed: String, server: String?, item: String?) -> Unit,
    /** A mark's Close and go to was tapped and the sheets closed: the card of the item [uid], from the timeline [state] if any. */
    private val card: (uid: String, state: FeedState?) -> Unit,
    /** The timelines were read: the Inbox's row follows. */
    private val changed: () -> Unit,
) {
    private var opening: Opening? = null // the sheet open now, if any, with all its state
    private var info: Dialog? = null
    private val markSheet = MarkSheet(context, look, settings, watcher, text) // a mark's details
    private val seen = watcher.feeds.seen // what came directly, Direct's lane
    private val tick =
        object : Runnable {
            override fun run() {
                if (opening == null) return
                refresh()
                MapView.getMapView()?.postDelayed(this, TICK_MS)
            }
        }
    private val pin =
        object : Runnable {
            override fun run() = pin()
        }

    /**
     * One opening of the sheet, all of its state: [show] makes a new one, and it is dropped as the sheet closes, so
     * nothing of one opening is in the next.
     */
    private class Opening(
        /** The sheet's body, the lanes in it. */
        val body: LinearLayout,
        /** How far back the lanes reach, as the sheet opened. */
        val history: TimelineHistory,
        /** Which lanes are unfolded, as this phone keeps them. */
        var folds: LaneFolds,
        /** The lane opened at an item, unfolded while the sheet is open. */
        var peek: String?,
        /** The item whose marks are filled, in my feed of that guid. */
        val focusFeed: String?,
        val focusItem: String?,
    ) {
        var dialog: Dialog? = null
        var chart: TimelineChart? = null
        var zoomIn: View? = null
        var zoomOut: View? = null
        var notice: View? = null // 'Update' in the title's row, once a change arrives
        var span: Long? = null // what the lanes' width shows; null until the sheet opens, fitted to its changes
        var focus: Int? = null // the lane to open at, once
        var stale = false // an older read came in that my feeds' lanes do not show yet
        var othersOpen = false
        var reading: ListedFeed? = null // a feed not mine whose one read is under way

        // The lanes as built, my feeds and Direct in the order the sheet opened with, and the feeds not mine read since.
        var lanes: List<Lane> = emptyList()
        lateinit var built: Built
        val asks = OlderAsks() // the lanes that read their older history this opening
        val order = LaneOrder() // the order the lanes opened in, the busiest first
        val extra = ArrayList<Pair<ListedFeed, FeedState>>()

        // The changes shown unread since the sheet opened: still outlined once read, as it follows the reads.
        val outlined = HashSet<String>()
    }

    /** What a build of the lanes stood on and made, replaced whole by the next build. */
    private class Built(
        val stand: Stand,
        val words: TimelineWords,
        val builder: TimelineLaneBuilder,
        /** Each lane's newest change as built, to see a new one arrive. */
        val newest: List<Long?>,
        /** How far back each of my feeds' timeline holds, as built. */
        val froms: Map<String, Long?>,
        /** How far forward each of my feeds' lane shows, as built. */
        val cuts: Map<String, Long>,
    )

    /**
     * The Inbox's row, near its top: Timelines, its dot on while one of my feeds, or Direct, has a change unread, never
     * a carrier's.
     */
    fun row(): Look.ItemRow =
        look.itemRow(context.getDrawable(R.drawable.ic_timeline), null) { show() }.also {
            it.title.text = context.getString(R.string.timelines)
            it.caption.text =
                context.getString(
                    when (settings.timelineHistory()) {
                        TimelineHistory.DAY -> R.string.timelines_line_24h
                        TimelineHistory.THREE_DAYS -> R.string.timelines_line_3d
                        TimelineHistory.WEEK -> R.string.timelines_line
                    },
                )
            dot(it)
        }

    /** [row]'s dot as my feeds and Direct stand now. */
    fun dot(row: Look.ItemRow) {
        val unread =
            reader.mine.feeds.any { f -> f.timeline?.unread?.any { !watcher.carrier(it.change.uid) } == true } ||
                seen.entries.any { !it.read }
        row.dot.visibility = if (unread) View.VISIBLE else View.INVISIBLE
    }

    /** Timelines, on a sheet in place of the Inbox, which is back as it closes: opened at now. */
    fun show() = show(null, null)

    /** Timelines at my feed [guid]'s lane, at the item [at]'s newest change if given, its marks filled in accent. */
    fun open(
        guid: String,
        at: String? = null,
    ) {
        if (reader.mine.feeds.any { it.feed.guid == guid }) show(guid, at)
    }

    /**
     * An older read of my feeds came in, whichever opening asked for it: in the sheet open now, if any, its rows join
     * the lanes where they stand and its lane's line says how it went, once no finger is on the lanes and they are
     * still, so a swipe, a fling or a pinch goes on; its feed's timeline holds them for the next.
     */
    fun olderRead() {
        val o = opening ?: return
        val chart = o.chart ?: return
        o.stale = true
        chart.whenStill { if (live(o) && o.chart === chart) relayout(o) }
    }

    /**
     * A round of reads ended, or a minute went by: where a change arrived that the open sheet's lanes do not show, it says
     * so, and the lanes stay as they are until that is tapped.
     */
    fun refresh() {
        val o = opening ?: return
        if (o.chart == null || newest(o) == o.built.newest) return
        o.notice?.visibility = View.VISIBLE
    }

    fun stop() {
        MapView.getMapView()?.removeCallbacks(tick)
        markSheet.stop()
        info?.dismiss()
        opening?.dialog?.dismiss()
    }

    // The sheet, with − and + beside its title; the lanes built and laid out, at the lane [guid] if given.
    private fun show(
        guid: String?,
        at: String?,
    ) {
        stop()
        val o =
            Opening(
                LinearLayout(context).apply { orientation = LinearLayout.VERTICAL },
                settings.timelineHistory(),
                LaneFolds.parse(settings.timelineOpen()),
                guid.takeIf { at != null },
                guid,
                at,
            )
        opening = o
        build(o)
        o.focus = o.lanes.indexOfFirst { it.key == guid }.takeIf { it >= 0 && at != null }
        val dialog =
            look.sheet(
                o.body,
                WIDTH_DP,
                wideDp = WIDE_DP,
                top = titleRow(o),
                onTurn = { relayout(o) },
                alone = true,
            ) {
                if (live(o)) {
                    MapView.getMapView()?.removeCallbacks(tick)
                    opening = null
                    reader.dropOlder()
                }
                changed()
            }
        o.dialog = dialog
        look.retitle(dialog, null) // the title is in the row with 'Update', − and +, so they have its room
        layout(o, null, null, null)
        MapView.getMapView()?.apply {
            removeCallbacks(tick)
            postDelayed(tick, TICK_MS)
        }
    }

    // Whether [o] is the sheet open now: not one a newer opening replaced, nor one that closed.
    private fun live(o: Opening): Boolean = opening === o

    // The title's row, but ✕: the title; 'Update', small accent words, once a change arrives, which bring the lanes up
    // to now, read 'New changes' by TalkBack; and − and +: the span the lanes show, halved or doubled. Nothing in it
    // lies over the marks.
    private fun titleRow(o: Opening): View {
        val outWords = context.getString(R.string.timeline_zoom_out) // the plugin's words, not a button's context
        val inWords = context.getString(R.string.timeline_zoom_in)
        val newWords = context.getString(R.string.timeline_new_changes)
        val out = look.chip(MINUS, { zoom(o, false) }, Look.Kind.QUIET).apply { contentDescription = outWords }
        val into = look.chip(PLUS, { zoom(o, true) }, Look.Kind.QUIET).apply { contentDescription = inWords }
        val notice =
            look.chip(context.getString(R.string.timeline_update), { update(o) }, Look.Kind.QUIET).apply {
                contentDescription = newWords
                textSize = NOTICE_SP
                setTextColor(Look.ACCENT)
                maxLines = 1
                setPadding(look.dp(NOTICE_PAD_DP), 0, look.dp(NOTICE_PAD_DP), 0)
                visibility = View.GONE
            }
        val title =
            look.heading(context.getString(R.string.timelines)).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
        o.zoomOut = out
        o.zoomIn = into
        o.notice = notice
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(notice, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, look.dp(TARGET_DP)))
            addView(out, LinearLayout.LayoutParams(look.dp(TARGET_DP), look.dp(TARGET_DP)))
            addView(into, LinearLayout.LayoutParams(look.dp(TARGET_DP), look.dp(TARGET_DP)))
        }
    }

    private fun zoom(
        o: Opening,
        inward: Boolean,
    ) {
        if (live(o)) o.chart?.zoom(inward)
    }

    // The sheet's body kept at its height as laid out, so the title's row stays put as the lanes change.
    private fun pin() {
        val body = opening?.body ?: return
        if (body.height > 0) body.layoutParams = body.layoutParams.apply { height = body.height }
    }

    // The lanes up to now, where they stand down: 'Update' tapped.
    private fun update(o: Opening) {
        if (!live(o)) return
        val chart = o.chart ?: return
        build(o)
        layout(o, null, null, chart.down())
    }

    // The lanes as my feeds stand now, at the sheet's own time: where an older read began, its lane says it reads, and
    // where one came in, its older changes join it. A lane of mine shows no change newer than it did as built, and the
    // others are as built, so a change that arrived since still waits for 'Update', which stays.
    private fun restated(o: Opening): List<Lane> {
        val mine = reader.mine.feeds.associateBy { it.feed.guid }
        o.built.builder.index(mine.values + o.extra.map { it.second })
        return o.lanes.map { lane -> renewed(o, lane, mine[lane.key]) ?: lane }
    }

    // The lanes' lines as my feeds stand now, drawn again by the lanes on screen, which stay: an older read began, so
    // its lane says it reads, and the user's swipe or pinch goes on.
    private fun restate(o: Opening) {
        o.lanes = restated(o)
        o.chart?.restate(o.lanes)
    }

    // [lane] as [state] stands now, where it is one of mine that showed a timeline as built: up to what it showed.
    private fun renewed(
        o: Opening,
        lane: Lane,
        state: FeedState?,
    ): Lane? {
        val to = o.built.cuts[lane.key] ?: return null
        val timeline = state?.timeline ?: return null
        return o.built.builder.feedLane(state.copy(timeline = timeline.upTo(to)), mine = true)
    }

    // Each lane's newest change, my feeds', Direct's: one that changes is a change arrived; not one older than a lane
    // held as built, which an older read brought.
    private fun newest(o: Opening): List<Long?> = TimelineLanes.newest(reader.mine.feeds, o.built.froms, seen)

    // The span as zoomed, and − and + greyed where they would change nothing.
    private fun zoomed(o: Opening) {
        if (!live(o)) return
        val chart = o.chart ?: return
        o.span = chart.span
        o.zoomOut?.alpha = if (chart.canZoom(false)) 1f else DISABLED_ALPHA
        o.zoomIn?.alpha = if (chart.canZoom(true)) 1f else DISABLED_ALPHA
    }

    // The lanes laid out again where they stand, e.g. as the phone turns: the same time at their right edge, and as far
    // down.
    private fun relayout(o: Opening) {
        if (!live(o)) return
        val chart = o.chart ?: return
        layout(o, chart.rightTime(), null, chart.down())
    }

    // My feeds' and Direct's lanes, the busiest first as the sheet opened, then those of the feeds not mine read since,
    // as they stand now.
    private fun build(o: Opening) {
        o.stale = false
        val now = System.currentTimeMillis()
        val stand = Stand(now, LocalClock(::clockOffset, now - TimelineHours.WINDOW_MS, now), o.history)
        val words = TimelineWords(context, stand)
        val builder =
            TimelineLaneBuilder(
                look,
                text,
                watcher,
                reader,
                words,
                stand,
                o.focusFeed,
                o.focusItem,
                o.outlined,
                watcher.received(settings.orbat()),
                actions(o),
            )
        val mine = reader.mine.feeds
        builder.index(mine + o.extra.map { it.second })
        val froms = mine.associate { it.feed.guid to it.timeline?.from }
        val cuts = mine.mapNotNull { f -> f.timeline?.let { f.feed.guid to it.shown } }.toMap()
        o.built = Built(stand, words, builder, TimelineLanes.newest(mine, froms, seen), froms, cuts)
        val own = mine.map { it.feed.guid to builder.feedLane(it, mine = true) } + (LaneFolds.DIRECT to builder.directLane())
        val busy =
            own.map { (_, lane) ->
                TimelineLanes.count(
                    lane.marks.map(LaneMark::at),
                    lane.marks.map(LaneMark::count),
                    now - TimelineHours.DAY_MS,
                    now,
                )
            }
        val sorted = o.order.of(own.map { it.first }, busy).map { own[it] }
        o.lanes = sorted.map { it.second } + o.extra.map { builder.feedLane(it.second, mine = false) }
    }

    // The lanes on the axis as the screen is now, [right] at their right edge, now when null; scrolled down to lane
    // [reveal], else [down] pixels; first at the lane the sheet opened at, if any; with the older changes come in since
    // the last. ✕ alone closes it, so the lanes have the height; the sheet fits them, then keeps that height.
    private fun layout(
        o: Opening,
        right: Long?,
        reveal: Int?,
        down: Int?,
    ) {
        if (!live(o)) return
        val body = o.body
        if (o.stale) {
            o.stale = false
            o.lanes = restated(o)
        }
        body.removeCallbacks(pin)
        body.removeAllViews()
        body.layoutParams?.let { body.layoutParams = it.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT } }
        val built = o.built
        val now = built.stand.now
        val span = o.chart?.span ?: o.span ?: TimelineAxis.span(o.lanes.flatMap { it.marks.map(LaneMark::at) }, now)
        o.span = span
        o.notice?.visibility = if (newest(o) == built.newest) View.GONE else View.VISIBLE
        val chart =
            TimelineChart(
                context,
                now,
                o.history.ms,
                built.stand.local,
                o.lanes,
                others(o),
                built.words.chart(),
                look.wide(WIDTH_DP, WIDE_DP),
                span,
                look,
                { lane -> folded(o, lane) },
                { lane -> fold(o, lane) },
                { lane, marks -> group(o, lane, marks) },
                { zoomed(o) },
                { from -> viewed(o, from) },
            ) { body.post(pin) }
        o.chart = chart
        body.addView(chart.view, listParams())
        val focus = o.focus
        o.focus = null
        if (right == null && down == null && focus != null) chart.focus(focus) else chart.show(right, reveal, down)
        zoomed(o)
    }

    // Whether [lane] shows folded: as this phone keeps it, but the lane opened at an item.
    private fun folded(
        o: Opening,
        lane: Lane,
    ): Boolean = lane.key != o.peek && o.folds.folded(lane.key)

    // [lane] folded where it shows unfolded, else unfolded, and kept so on this phone; the lanes laid out again where
    // they stand. Unfolded, a lane of mine reads its older history, if due, and says so.
    private fun fold(
        o: Opening,
        lane: Lane,
    ) {
        if (!live(o)) return
        val fold = !folded(o, lane)
        if (lane.key == o.peek) o.peek = null
        if (o.folds.folded(lane.key) != fold) {
            o.folds = o.folds.toggled(lane.key)
            settings.setTimelineOpen(o.folds.format())
        }
        if (!fold && older(o, lane, true, o.built.stand.now)) o.stale = true
        relayout(o)
    }

    // The user moves the lanes, the span in view beginning at [from]: each lane of mine shown unfolded that reaches
    // back past what it holds reads its older history, if due, and its line says so at once, in place, as the move
    // goes on.
    private fun viewed(
        o: Opening,
        from: Long,
    ) {
        if (!live(o)) return
        var began = false
        for (lane in o.lanes) began = older(o, lane, false, from) || began
        if (began) restate(o)
    }

    // Whether [lane], one of mine that showed a timeline as built, asked for its older history: once this opening at
    // most, as the user [unfold]s it, or unfolded with its view from [viewFrom] past what it holds. Only one asked for
    // ([FeedReader.readOlder]) counts as its ask, so a lane none was due for, as when offline or after a failed read,
    // asks as it is scrolled back later.
    private fun older(
        o: Opening,
        lane: Lane,
        unfold: Boolean,
        viewFrom: Long,
    ): Boolean {
        val from = o.built.froms[lane.key] ?: return false
        if (!o.asks.wants(lane.key, folded(o, lane), unfold, viewFrom, from)) return false
        val state = reader.mine.feeds.firstOrNull { it.feed.guid == lane.key } ?: return false
        if (!reader.readOlder(state.feed, o.history)) return false
        o.asks.asked(lane.key)
        return true
    }

    // Under the lanes: why my feeds have none, and the feeds not mine, folded: 'Other feeds (n)', which opens in place on
    // the first [MAX_OTHERS], each read once on a tap.
    private fun others(o: Opening): View {
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val mine = reader.mine
        if (mine.feeds.isEmpty()) {
            val empty = if (mine.listed) R.string.timelines_none_mine else R.string.timelines_no_list
            rows.addView(look.caption(context.getString(empty)), look.rowParams())
        }
        val shown = o.extra.mapTo(HashSet()) { it.first.guid }
        val others = mine.others.filter { it.guid !in shown }
        if (others.isEmpty()) return rows
        if (!o.othersOpen) {
            val fold =
                look.chip(context.getString(R.string.timelines_others, others.size), {
                    o.othersOpen = true
                    relayout(o)
                }, Look.Kind.QUIET)
            rows.addView(fold, look.rowParams())
            return rows
        }
        rows.addView(look.heading(context.getString(R.string.timelines_others_open)), look.rowParams())
        others.take(MAX_OTHERS).forEach { rows.addView(otherRow(o, it), look.rowParams()) }
        return rows
    }

    // A listed feed not mine: muted, read once on a tap.
    private fun otherRow(
        o: Opening,
        feed: ListedFeed,
    ): View {
        val item = look.itemRow(context.getDrawable(R.drawable.ic_timeline), null) { readOnce(o, feed) }
        item.view.alpha = MUTED_ALPHA
        item.title.text = feed.name
        if (o.reading?.guid == feed.guid) {
            item.caption.text = context.getString(R.string.timelines_reading)
        } else {
            item.caption.visibility = View.GONE
        }
        return item.view
    }

    // A feed not mine, read once: its lane joins the others under my feeds and Direct while the sheet is open.
    private fun readOnce(
        o: Opening,
        feed: ListedFeed,
    ) {
        if (o.reading != null) return
        o.reading = feed
        relayout(o)
        reader.readOnce(feed, o.history) { state ->
            if (o.reading === feed && live(o)) {
                o.reading = null
                o.extra.add(feed to state)
                o.lanes = o.lanes + o.built.builder.other(state)
                layout(o, o.chart?.rightTime(), o.lanes.size - 1, null)
            }
        }
    }

    // What the lanes of [o] do when tapped.
    private fun actions(o: Opening): LaneActions =
        object : LaneActions {
            override fun mark(
                item: MarkItem,
                uid: String,
                state: FeedState?,
            ) = details(o, item) { go(uid, state) }

            override fun feedInfo(
                state: FeedState,
                line: TimelineLine,
            ) = showFeedInfo(o, state, line)

            override fun directInfo() = showDirectInfo(o)

            override fun read() = changed()
        }

    // [item]'s details over the timelines, or over a count mark's list; Close and go to runs [go].
    private fun details(
        o: Opening,
        item: MarkItem,
        go: () -> Unit,
    ) {
        if (!live(o)) return
        markSheet.show(item, go)
    }

    // Close and go to: the sheets close, then the card of the item [uid], from the feed timeline [state] if any, which
    // flies the map to it.
    private fun go(
        uid: String,
        state: FeedState?,
    ) {
        stop()
        card(uid, state)
    }

    // A count mark of [lane], tapped: its [marks], newest first, on a sheet over the timelines, each opening as its mark
    // does.
    private fun group(
        o: Opening,
        lane: Lane,
        marks: List<LaneMark>,
    ) {
        if (!live(o)) return
        val crosses = o.built.words.crosses(marks)
        val rows = marks.asReversed().map { m -> markRow(o, m, crosses) }
        info(lane.name, listOf(o.built.words.spanned(marks)), null, rows)
    }

    // One mark of a count mark's list: its symbol and whole name, what became of it and when, and who added it on a small
    // line of its own, so the callsign is never what an ellipsis cuts; its details open on a tap.
    private fun markRow(
        o: Opening,
        m: LaneMark,
        crosses: Boolean,
    ): View {
        val built = o.built
        val item = look.itemRow(built.builder.icon(m.uid, m.type), Look.ACCENT.takeIf { m.focused }) { m.tap?.invoke() }
        item.dot.visibility = if (m.unread) View.VISIBLE else View.INVISIBLE
        item.title.text = m.title
        item.caption.text = built.words.listed(m, crosses)
        m.by?.let {
            item.by.text = it
            item.by.visibility = View.VISIBLE
        }
        if (m.became == Became.REMOVED) item.title.setTextColor(Look.MUTED)
        if (m.tap == null) {
            item.view.isClickable = false
            item.view.alpha = MUTED_ALPHA
        }
        return item.view
    }

    // A feed lane's ⓘ, tapped, its timeline's [line] being so: how its last read went, and Data Sync's full history.
    private fun showFeedInfo(
        o: Opening,
        state: FeedState,
        line: TimelineLine,
    ) {
        val words = o.built.words.feedInfo(state, line)
        info(words.title, words.lines, fullHistory(state.feed))
    }

    // Direct's ⓘ, tapped: since when this phone watches, and the spans its log cannot know.
    private fun showDirectInfo(o: Opening) {
        val words = o.built.words.directInfo(seen)
        info(words.title, words.lines, null)
    }

    // A sheet titled [title] over the timelines: [lines], then [rows], [action] under them if any; many scroll, and
    // Done stays on screen.
    private fun info(
        title: String,
        lines: List<String>,
        action: View?,
        rows: List<View> = emptyList(),
    ) {
        info?.dismiss()
        val done = look.chip(context.getString(R.string.done), { info?.dismiss() }, Look.Kind.STRONG)
        val words =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                lines.forEach { addView(look.caption(it), look.rowParams()) }
                rows.forEach { addView(it, look.rowParams()) }
            }
        val foot =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                action?.let { addView(it, look.rowParams()) }
                addView(look.grid(listOf(done), 1), look.rowParams())
            }
        lateinit var dialog: Dialog
        dialog = look.sheet(look.pinned(words, foot), Look.ASK_WIDTH_DP, title) { if (info === dialog) info = null }
        info = dialog
    }

    // 'Full history in Data Sync', of [feed]: only where Data Sync is loaded, never on developer ATAK.
    private fun fullHistory(feed: ListedFeed): View? {
        if (!DataSyncFeeds.loaded()) return null
        val words = context.getString(R.string.timeline_data_sync)
        val glyph = context.getDrawable(R.drawable.ic_timeline)
        return look.chip(words, { dataSync(feed.name, feed.server, null) }, Look.Kind.QUIET, glyph = glyph)
    }

    private companion object {
        const val WIDTH_DP = 400
        const val WIDE_DP = 4_000 // on its side, the whole width of the screen
        const val TARGET_DP = 44
        const val NOTICE_SP = 13f // small: it tells, it does not shout
        const val NOTICE_PAD_DP = 8
        const val MAX_OTHERS = 16
        const val MUTED_ALPHA = 0.5f
        const val DISABLED_ALPHA = 0.35f
        const val TICK_MS = 60_000L
        const val MINUS = "−"
        const val PLUS = "+"
    }
}
