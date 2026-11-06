package fi.opendefence.atak.main.inbox

import android.app.Dialog
import android.content.Context
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.inbox.Author
import fi.opendefence.atak.main.core.inbox.AxisDay
import fi.opendefence.atak.main.core.inbox.DayWord
import fi.opendefence.atak.main.core.inbox.EntryKind
import fi.opendefence.atak.main.core.inbox.FeedEdit
import fi.opendefence.atak.main.core.inbox.FeedMark
import fi.opendefence.atak.main.core.inbox.FeedState
import fi.opendefence.atak.main.core.inbox.GapKind
import fi.opendefence.atak.main.core.inbox.LaneFolds
import fi.opendefence.atak.main.core.inbox.LocalClock
import fi.opendefence.atak.main.core.inbox.MarkBy
import fi.opendefence.atak.main.core.inbox.OlderAsks
import fi.opendefence.atak.main.core.inbox.ReceivedRow
import fi.opendefence.atak.main.core.inbox.SeenEntry
import fi.opendefence.atak.main.core.inbox.SeenKind
import fi.opendefence.atak.main.core.inbox.TimelineAxis
import fi.opendefence.atak.main.core.inbox.TimelineHistory
import fi.opendefence.atak.main.core.inbox.TimelineHours
import fi.opendefence.atak.main.core.inbox.TimelineLanes
import fi.opendefence.atak.main.core.inbox.TimelineLine
import fi.opendefence.atak.main.core.send.ListedFeed
import fi.opendefence.atak.main.core.send.ReadOutcome
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.send.DataSyncFeeds
import fi.opendefence.atak.main.send.clock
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
    private var sheet: Dialog? = null
    private var info: Dialog? = null
    private val markSheet = MarkSheet(context, look, settings, watcher, text) // a mark's details
    private var body: LinearLayout? = null
    private var chart: TimelineChart? = null
    private var zoomIn: View? = null
    private var zoomOut: View? = null
    private var notice: View? = null // 'Update' in the title's row, once a change arrives
    private var newest: List<Long?> = emptyList() // each lane's newest change as built, to see a new one arrive
    private var now = 0L
    private lateinit var local: LocalClock // the phone's clock over the lanes' 7 days
    private var span: Long? = null // what the lanes' width shows; null until the sheet opens, fitted to its changes
    private var folds = LaneFolds.ALL_FOLDED // which lanes are unfolded, as this phone keeps them
    private var peek: String? = null // the lane opened at an item, unfolded while the sheet is open
    private var history = TimelineHistory.DEFAULT // how far back the lanes reach, as the sheet opened
    private var asks = OlderAsks() // the lanes that read their older history this opening
    private var froms: Map<String, Long?> = emptyMap() // how far back each of my feeds' timeline holds, as built
    private var cuts: Map<String, Long> = emptyMap() // how far forward each of my feeds' lane shows, as built
    private var stale = false // an older read came in that my feeds' lanes do not show yet
    private var received: List<ReceivedRow> = emptyList() // Received's rows as the lanes were built, for who added each
    private var indexed: List<FeedState> = emptyList() // the timelines the lanes were built from, for who added each
    private var authorOf: (String) -> Author? = { null } // who added each item, by uid, as the lanes were built
    private val authors = HashMap<String, String?>() // who added each item, in a pill's words, by uid, as built

    // The lanes as built, my feeds and Direct in the order the sheet opened with, and the feeds not mine read since.
    private var lanes: List<Lane> = emptyList()
    private var keys: List<String> = emptyList() // each of my feeds' and Direct's lane's, as built
    private var order: List<String>? = null // as the sheet opened, the busiest first
    private val extra = ArrayList<Pair<ListedFeed, FeedState>>()

    // The item whose marks are filled, in my feed of that guid, and the lane to open at, once.
    private var focusFeed: String? = null
    private var focusItem: String? = null
    private var focus: Int? = null

    // The changes shown unread since the sheet opened: still outlined once read, as it follows the reads.
    private val outlined = HashSet<Any>()
    private var othersOpen = false
    private var reading: ListedFeed? = null // a feed not mine whose one read is under way
    private val seen = watcher.feeds.seen // what came directly, Direct's lane
    private val tick =
        object : Runnable {
            override fun run() {
                if (sheet == null) return
                refresh()
                MapView.getMapView()?.postDelayed(this, TICK_MS)
            }
        }
    private val pin =
        object : Runnable {
            override fun run() = pin()
        }

    /** The Inbox's row, near its top: Timelines, its dot on while one of my feeds, or Direct, has a change unread. */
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
        val unread = reader.mine.feeds.any { it.timeline?.unread?.isNotEmpty() == true } || seen.entries.any { !it.read }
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
        val chart = chart ?: return
        stale = true
        chart.whenStill { if (this.chart === chart) relayout() }
    }

    /**
     * A round of reads ended, or a minute went by: where a change arrived that the open sheet's lanes do not show, it says
     * so, and the lanes stay as they are until that is tapped.
     */
    fun refresh() {
        if (chart == null || newest() == newest) return
        notice?.visibility = View.VISIBLE
    }

    fun stop() {
        MapView.getMapView()?.removeCallbacks(tick)
        markSheet.stop()
        info?.dismiss()
        sheet?.dismiss()
    }

    // The sheet, with − and + beside its title; the lanes built and laid out, at the lane [guid] if given.
    private fun show(
        guid: String?,
        at: String?,
    ) {
        stop()
        othersOpen = false
        reading = null
        extra.clear()
        outlined.clear()
        span = null
        folds = LaneFolds.parse(settings.timelineOpen())
        history = settings.timelineHistory()
        asks = OlderAsks()
        order = null
        chart = null // the sheet before may not have closed yet
        focusFeed = guid
        focusItem = at
        peek = guid.takeIf { at != null }
        build()
        focus = keys.indexOf(guid).takeIf { it >= 0 && at != null }
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        this.body = body
        lateinit var dialog: Dialog
        dialog =
            look.sheet(
                body,
                WIDTH_DP,
                wideDp = WIDE_DP,
                top = titleRow(),
                onTurn = ::relayout,
                alone = true,
            ) {
                if (sheet === dialog) {
                    MapView.getMapView()?.removeCallbacks(tick)
                    sheet = null
                    this.body = null
                    chart = null
                    reading = null
                    extra.clear()
                    outlined.clear()
                    reader.dropOlder()
                }
                changed()
            }
        sheet = dialog
        look.retitle(dialog, null) // the title is in the row with 'Update', − and +, so they have its room
        layout(null, null, null)
        MapView.getMapView()?.apply {
            removeCallbacks(tick)
            postDelayed(tick, TICK_MS)
        }
    }

    // The title's row, but ✕: the title; 'Update', small accent words, once a change arrives, which bring the lanes up
    // to now, read 'New changes' by TalkBack; and − and +: the span the lanes show, halved or doubled. Nothing in it
    // lies over the marks.
    private fun titleRow(): View {
        val outWords = context.getString(R.string.timeline_zoom_out) // the plugin's words, not a button's context
        val inWords = context.getString(R.string.timeline_zoom_in)
        val newWords = context.getString(R.string.timeline_new_changes)
        val out = look.chip(MINUS, { zoom(false) }, Look.Kind.QUIET).apply { contentDescription = outWords }
        val into = look.chip(PLUS, { zoom(true) }, Look.Kind.QUIET).apply { contentDescription = inWords }
        val notice =
            look.chip(context.getString(R.string.timeline_update), { update() }, Look.Kind.QUIET).apply {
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
        zoomOut = out
        zoomIn = into
        this.notice = notice
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(notice, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, look.dp(TARGET_DP)))
            addView(out, LinearLayout.LayoutParams(look.dp(TARGET_DP), look.dp(TARGET_DP)))
            addView(into, LinearLayout.LayoutParams(look.dp(TARGET_DP), look.dp(TARGET_DP)))
        }
    }

    private fun zoom(inward: Boolean) {
        chart?.zoom(inward)
    }

    // The sheet's body kept at its height as laid out, so the title's row stays put as the lanes change.
    private fun pin() {
        val body = body ?: return
        if (body.height > 0) body.layoutParams = body.layoutParams.apply { height = body.height }
    }

    // The lanes up to now, where they stand down: 'Update' tapped.
    private fun update() {
        val chart = chart ?: return
        build()
        layout(null, null, chart.down())
    }

    // The lanes as my feeds stand now, at the sheet's own time: where an older read began, its lane says it reads, and
    // where one came in, its older changes join it. A lane of mine shows no change newer than it did as built, and the
    // others are as built, so a change that arrived since still waits for 'Update', which stays.
    private fun restated(): List<Lane> {
        val mine = reader.mine.feeds.associateBy { it.feed.guid }
        index(mine.values + extra.map { it.second })
        return lanes.map { lane -> renewed(lane, mine[lane.key]) ?: lane }
    }

    // The lanes' lines as my feeds stand now, drawn again by the lanes on screen, which stay: an older read began, so
    // its lane says it reads, and the user's swipe or pinch goes on.
    private fun restate() {
        lanes = restated()
        chart?.restate(lanes)
    }

    // [lane] as [state] stands now, where it is one of mine that showed a timeline as built: up to what it showed.
    private fun renewed(
        lane: Lane,
        state: FeedState?,
    ): Lane? {
        val to = cuts[lane.key] ?: return null
        val timeline = state?.timeline ?: return null
        return feedLane(state.copy(timeline = timeline.upTo(to)), mine = true)
    }

    // Each lane's newest change, my feeds', Direct's: one that changes is a change arrived; not one older than a lane
    // held as built, which an older read brought.
    private fun newest(): List<Long?> =
        reader.mine.feeds.map { f -> f.timeline?.newest(froms[f.feed.guid] ?: Long.MIN_VALUE) } + seen.entries.maxOfOrNull { it.at }

    // The span as zoomed, and − and + greyed where they would change nothing.
    private fun zoomed() {
        val chart = chart ?: return
        span = chart.span
        zoomOut?.alpha = if (chart.canZoom(false)) 1f else DISABLED_ALPHA
        zoomIn?.alpha = if (chart.canZoom(true)) 1f else DISABLED_ALPHA
    }

    // The lanes laid out again where they stand, e.g. as the phone turns: the same time at their right edge, and as far
    // down.
    private fun relayout() {
        val chart = chart ?: return
        layout(chart.rightTime(), null, chart.down())
    }

    // My feeds' and Direct's lanes, the busiest first as the sheet opened, then those of the feeds not mine read since,
    // as they stand now.
    private fun build() {
        stale = false
        now = System.currentTimeMillis()
        local = LocalClock(::clockOffset, now - TimelineHours.WINDOW_MS, now)
        received = watcher.received(settings.orbat())
        val mine = reader.mine.feeds
        index(mine + extra.map { it.second })
        froms = mine.associate { it.feed.guid to it.timeline?.from }
        cuts = mine.mapNotNull { f -> f.timeline?.let { f.feed.guid to it.shown } }.toMap()
        newest = newest()
        val own = mine.map { it.feed.guid to feedLane(it, mine = true) } + (LaneFolds.DIRECT to directLane())
        val busy =
            own.map { (_, lane) ->
                TimelineLanes.count(
                    lane.marks.map(LaneMark::at),
                    lane.marks.map(LaneMark::count),
                    now - TimelineHours.DAY_MS,
                    now,
                )
            }
        val order = order ?: TimelineLanes.order(busy).map { own[it].first }.also { order = it }
        val sorted = own.sortedBy { order.indexOf(it.first).takeIf { i -> i >= 0 } ?: Int.MAX_VALUE }
        keys = sorted.map { it.first }
        lanes = sorted.map { it.second } + extra.map { feedLane(it.second, mine = false) }
    }

    // The lanes on the axis as the screen is now, [right] at their right edge, now when null; scrolled down to lane
    // [reveal], else [down] pixels; first at the lane the sheet opened at, if any; with the older changes come in since
    // the last. ✕ alone closes it, so the lanes have the height; the sheet fits them, then keeps that height.
    private fun layout(
        right: Long?,
        reveal: Int?,
        down: Int?,
    ) {
        val body = body ?: return
        if (stale) {
            stale = false
            lanes = restated()
        }
        body.removeCallbacks(pin)
        body.removeAllViews()
        body.layoutParams?.let { body.layoutParams = it.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT } }
        val span = this.chart?.span ?: span ?: TimelineAxis.span(lanes.flatMap { it.marks.map(LaneMark::at) }, now)
        this.span = span
        notice?.visibility = if (newest() == newest) View.GONE else View.VISIBLE
        val chart =
            TimelineChart(
                context,
                now,
                history.ms,
                local,
                lanes,
                others(),
                words(),
                look.wide(WIDTH_DP, WIDE_DP),
                span,
                look,
                ::folded,
                ::fold,
                ::group,
                ::zoomed,
                ::viewed,
            ) { body.post(pin) }
        this.chart = chart
        body.addView(chart.view, listParams())
        val focus = focus
        this.focus = null
        if (right == null && down == null && focus != null) chart.focus(focus) else chart.show(right, reveal, down)
        zoomed()
    }

    // Whether [lane] shows folded: as this phone keeps it, but the lane opened at an item.
    private fun folded(lane: Lane): Boolean = lane.key != peek && folds.folded(lane.key)

    // [lane] folded where it shows unfolded, else unfolded, and kept so on this phone; the lanes laid out again where
    // they stand. Unfolded, a lane of mine reads its older history, if due, and says so.
    private fun fold(lane: Lane) {
        val fold = !folded(lane)
        if (lane.key == peek) peek = null
        if (folds.folded(lane.key) != fold) {
            folds = folds.toggled(lane.key)
            settings.setTimelineOpen(folds.format())
        }
        if (!fold && older(lane, true, now)) stale = true
        relayout()
    }

    // The user moves the lanes, the span in view beginning at [from]: each lane of mine shown unfolded that reaches
    // back past what it holds reads its older history, if due, and its line says so at once, in place, as the move
    // goes on.
    private fun viewed(from: Long) {
        var began = false
        for (lane in lanes) began = older(lane, false, from) || began
        if (began) restate()
    }

    // Whether [lane], one of mine that showed a timeline as built, asked for its older history: once this opening at
    // most, as the user [unfold]s it, or unfolded with its view from [viewFrom] past what it holds. Only one asked for
    // ([FeedReader.readOlder]) counts as its ask, so a lane none was due for, as when offline or after a failed read,
    // asks as it is scrolled back later.
    private fun older(
        lane: Lane,
        unfold: Boolean,
        viewFrom: Long,
    ): Boolean {
        val from = froms[lane.key] ?: return false
        if (!asks.wants(lane.key, folded(lane), unfold, viewFrom, from)) return false
        val state = reader.mine.feeds.firstOrNull { it.feed.guid == lane.key } ?: return false
        if (!reader.readOlder(state.feed, history)) return false
        asks.asked(lane.key)
        return true
    }

    // The words the chart draws.
    private fun words() =
        ChartWords(
            context.getString(R.string.timeline_now),
            ::dayNames,
            { context.resources.getQuantityString(R.plurals.timeline_files_short, it, it) },
            ::changes,
            ::line,
            { context.getString(R.string.timeline_lane_info, it.name) },
            ::spoken,
            ::spanned,
        )

    // How many changes: '12 changes', or 'No changes'.
    private fun changes(n: Int): String {
        if (n == 0) return context.getString(R.string.timeline_lane_empty)
        return context.resources.getQuantityString(R.plurals.timeline_changes, n, n)
    }

    // A lane's line for TalkBack, its marks in view [shown]: its summary, then collapsed or expanded where it folds; with
    // what it does not know, [unknown], as its line says it over a hatch.
    private fun line(
        lane: Lane,
        shown: List<LaneMark>,
        folded: Boolean?,
        unknown: String?,
    ): String {
        val state = folded?.let { context.getString(if (it) R.string.timeline_folded else R.string.timeline_unfolded) }
        return listOfNotNull(summary(lane, shown, unknown), state).joinToString(SEPARATOR)
    }

    // A day's names on the axis, widest first, for where it has less room: Today or Yesterday, then its weekday, 'Mon';
    // then the day of its month, '23'.
    private fun dayNames(day: AxisDay): List<String> =
        listOfNotNull(
            when {
                day.back <= 0 -> context.getString(R.string.timeline_today)
                day.back == 1 -> context.getString(R.string.timeline_yesterday)
                else -> null
            },
            weekday(day.weekday),
            context.getString(R.string.timeline_date, day.date),
        )

    // A weekday, 1 Monday to 7, short: 'Mon'.
    private fun weekday(n: Int): String = context.getString(WEEKDAYS[(n - 1).coerceIn(0, WEEKDAYS.size - 1)])

    // A weekday a week back or more, 'last Fri', else 'Mon', for the day [day] as [word] names it.
    private fun weekday(
        day: AxisDay,
        word: DayWord,
    ): String {
        val name = weekday(day.weekday)
        return if (word == DayWord.LAST_WEEKDAY) context.getString(R.string.timeline_last_day, name) else name
    }

    // When [time] was, its day named as [word] says: '1449', 'today 1449', 'yesterday 1449', 'Mon 1449' or 'last Fri
    // 1449'.
    private fun stamp(
        time: Long,
        word: DayWord = TimelineAxis.day(time, now, local).word(),
    ): String {
        val at = clock(time)
        return when (word) {
            DayWord.NONE -> at
            DayWord.TODAY -> context.getString(R.string.timeline_today_at, at)
            DayWord.YESTERDAY -> context.getString(R.string.timeline_yesterday_at, at)
            else -> context.getString(R.string.timeline_day_at, weekday(TimelineAxis.day(time, now, local), word), at)
        }
    }

    // From [from] to [to] in words: within a day, its day said once, '1449–1456', 'Mon 2310–2340'; across days,
    // both, today's too, 'Wed 0932 – today 1527'.
    private fun span(
        from: Long,
        to: Long,
    ): String {
        val (first, last) = TimelineAxis.spanWords(TimelineAxis.day(from, now, local), TimelineAxis.day(to, now, local))
        val words = if (last == DayWord.NONE) R.string.timeline_span else R.string.timeline_span_days
        return context.getString(words, stamp(from, first), stamp(to, last))
    }

    // A mark in words, once: its whole name without its date-time group, what became of it and when, and who added it,
    // 'T-72, New, 1449, By ALFA-2'; an hour's files' changes, '2 files changed, 1449'.
    private fun spoken(m: LaneMark): String {
        val name = TimelineAxis.short(m.title, Int.MAX_VALUE).takeIf { m.became != Became.FILES }
        return listOfNotNull(name, m.what, stamp(m.at), m.by).joinToString(SEPARATOR)
    }

    // A count mark's changes in words: '10 changes, 1449–1456', a mark changed 3 times as 3.
    private fun spanned(marks: List<LaneMark>): String {
        val n = marks.sumOf { it.count }
        return context.resources.getQuantityString(R.plurals.timeline_changes_span, n, n, span(marks.first().at, marks.last().at))
    }

    // A lane in TalkBack's words, as the screen shows it with its marks in view [shown]: its name, unread, and how many
    // changes, a mark changed 3 times as 3, the newest and when, and that it reads older ones or does not show them; or
    // none, and its status; or, over a hatch, its status and what it does not know, [unknown], unless its brief status
    // says that.
    private fun summary(
        lane: Lane,
        shown: List<LaneMark>,
        unknown: String?,
    ): String {
        val name = if (lane.unread) context.getString(R.string.timeline_lane_unread, lane.name) else lane.name
        val none =
            if (unknown == null) {
                listOfNotNull(name, changes(0), lane.status)
            } else {
                listOfNotNull(name, lane.status.takeIf { it != changes(0) }, unknown.takeIf { lane.brief == null })
            }
        val newest = shown.lastOrNull() ?: return none.distinct().joinToString(SEPARATOR)
        val n = shown.sumOf { it.count }
        val words = context.resources.getQuantityString(R.plurals.timeline_lane_summary, n, name, n, newest.name, stamp(newest.at))
        return listOfNotNull(words, lane.status.takeIf { lane.brief != null }).joinToString(SEPARATOR)
    }

    // Under the lanes: why my feeds have none, and the feeds not mine, folded: 'Other feeds (n)', which opens in place on
    // the first [MAX_OTHERS], each read once on a tap.
    private fun others(): View {
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val mine = reader.mine
        if (mine.feeds.isEmpty()) {
            val empty = if (mine.listed) R.string.timelines_none_mine else R.string.timelines_no_list
            rows.addView(look.caption(context.getString(empty)), look.rowParams())
        }
        val shown = extra.mapTo(HashSet()) { it.first.guid }
        val others = mine.others.filter { it.guid !in shown }
        if (others.isEmpty()) return rows
        if (!othersOpen) {
            val fold =
                look.chip(context.getString(R.string.timelines_others, others.size), {
                    othersOpen = true
                    relayout()
                }, Look.Kind.QUIET)
            rows.addView(fold, look.rowParams())
            return rows
        }
        rows.addView(look.heading(context.getString(R.string.timelines_others_open)), look.rowParams())
        others.take(MAX_OTHERS).forEach { rows.addView(otherRow(it), look.rowParams()) }
        return rows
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

    // A feed not mine, read once: its lane joins the others under my feeds and Direct while the sheet is open.
    private fun readOnce(feed: ListedFeed) {
        if (reading != null) return
        reading = feed
        relayout()
        reader.readOnce(feed, history) { state ->
            if (reading === feed && sheet != null) {
                reading = null
                extra.add(feed to state)
                index(indexed + state)
                lanes = lanes + feedLane(state, mine = false)
                layout(chart?.rightTime(), lanes.size - 1, null)
            }
        }
    }

    // [state]'s lane: each change of the time the axis reaches a mark; its name, with how its last read went where that
    // is not all of them, that it reads older changes while it does, and where a cap or an older read left them out,
    // that it does not show them. Mine, it is read once on screen, and it unfolds to read further back while the
    // Timeline history reaches past what it holds, though it has no change.
    private fun feedLane(
        state: FeedState,
        mine: Boolean,
    ): Lane {
        val found = HashMap<String, Boolean>() // the map is asked for each item once
        val focused = focusItem?.takeIf { mine && state.feed.guid == focusFeed }
        val marks =
            state.timeline?.let { TimelineLanes.feed(it, local, now, history.ms) }.orEmpty().map { m ->
                val uid =
                    m.entry
                        ?.row
                        ?.change
                        ?.uid
                if (uid == null) files(m) else feedMark(m, state, focused, found.getOrPut(uid) { onMap(uid) })
            }
        val line = state.line(reader.connected, history)
        val status =
            when (line) {
                TimelineLine.CAPPED -> context.getString(R.string.timeline_capped)
                TimelineLine.READING -> context.getString(R.string.timeline_reading_older)
                TimelineLine.NOT_AVAILABLE, TimelineLine.OFFLINE -> lineWords(state, line)
                TimelineLine.WHOLE, TimelineLine.RECENT -> context.getString(R.string.timeline_lane_empty).takeIf { marks.isEmpty() }
            }
        val shown = state.timeline?.rows.orEmpty()
        val read =
            if (mine) {
                {
                    reader.mine.read(state.feed, shown)
                    changed()
                }
            } else {
                null
            }
        val brief =
            when (line) {
                TimelineLine.CAPPED -> context.getString(R.string.timeline_capped_short)
                TimelineLine.READING -> context.getString(R.string.timelines_reading)
                else -> null
            }
        val back = mine && state.readsBack(history)
        return Lane(
            state.feed.guid,
            state.feed.name,
            marks.any { it.unread },
            status,
            marks,
            read,
            brief,
            state.timeline?.from,
            brief ?: context.getString(R.string.timeline_not_loaded),
            back,
        ) { feedInfo(state, line) }
    }

    // One change of [state]'s lane: the item [focused] filled; its details open on a tap, and one on the map ([there]),
    // or whose history gives a place, offers its card there.
    private fun feedMark(
        m: FeedMark,
        state: FeedState,
        focused: String?,
        there: Boolean,
    ): LaneMark {
        val e = requireNotNull(m.entry)
        val change = e.row.change
        val removed = e.kind == EntryKind.REMOVED
        if (e.unread) outlined.add(e.row.key)
        val title = text.title(change)
        val became = became(e.kind == EntryKind.NEW, removed)
        val what = what(e.kind == EntryKind.NEW, removed, e.count)
        val item = {
            MarkItem(
                change.uid,
                title,
                icon(change.uid, change.type),
                became,
                changed(what, m.at),
                m.at,
                state.feed.name,
                state,
                e.where,
                sender = null,
                opens = there || e.where != null,
            )
        }
        return LaneMark(
            m.at,
            icon(change.uid, change.type),
            TimelineAxis.short(title),
            title,
            became,
            what,
            count = e.count,
            unread = e.unread || e.row.key in outlined,
            focused = change.uid == focused,
            tap = { details(item()) { go(change.uid, state) } },
            uid = change.uid,
            type = change.type,
            by = by(change.uid, null),
        )
    }

    // An hour's files' changes: counted, never named, one small muted mark at the newest that opens nothing.
    private fun files(m: FeedMark): LaneMark {
        val words = context.resources.getQuantityString(R.plurals.timeline_files, m.files, m.files)
        val short = context.resources.getQuantityString(R.plurals.timeline_files_short, m.files, m.files)
        return LaneMark(m.at, null, short, words, Became.FILES, words, count = m.files)
    }

    // Direct's lane: what came straight to this phone in the time the axis reaches, as the seen log holds it; its info
    // says what it cannot know: before it began to watch, and while ODMain did not run or no TAK server was connected,
    // for longer than a quick restart. Read once on screen.
    private fun directLane(): Lane {
        val marks = TimelineLanes.direct(seen, now, history.ms).map(::seenMark)
        val status = context.getString(R.string.timeline_lane_empty).takeIf { marks.isEmpty() }
        val shown = marks.filter { it.unread }.mapNotNull { it.uid }
        val read = {
            watcher.markRead(shown)
            changed()
        }
        return Lane(
            LaneFolds.DIRECT,
            context.getString(R.string.inbox_direct),
            marks.any { it.unread },
            status,
            marks,
            read,
            known = seen.since,
            unknown = since(seen.since, R.string.timeline_before, R.string.timeline_before_yesterday, R.string.timeline_before_day),
        ) { directInfo() }
    }

    private fun unseen() = TimelineLanes.unseen(seen, now, TimelineLanes.MIN_UNSEEN_MS, TimelineLanes.JOIN_UNSEEN_MS, history.ms)

    // One entry of Direct's lane: its details open on a tap, and a mark still a row of Received offers its card.
    private fun seenMark(e: SeenEntry): LaneMark {
        val live = e.kind != SeenKind.REMOVED && watcher.feeds[e.uid]?.let { it.edit != FeedEdit.REMOVED } == true
        val key = "${e.uid}@${e.at}"
        if (!e.read) outlined.add(key)
        val title = text.title(e)
        val removed = e.kind == SeenKind.REMOVED
        val became = became(e.kind == SeenKind.NEW, removed)
        val what = what(e.kind == SeenKind.NEW, removed, e.count)
        val direct = context.getString(R.string.inbox_direct)
        val item = {
            MarkItem(e.uid, title, icon(e.uid, e.cotType), became, changed(what, e.at), e.at, direct, null, null, e.author, opens = live)
        }
        return LaneMark(
            e.at,
            icon(e.uid, e.cotType),
            TimelineAxis.short(title),
            title,
            became,
            what,
            count = e.count,
            unread = !e.read || key in outlined,
            tap = { details(item()) { go(e.uid, null) } },
            uid = e.uid,
            type = e.cotType,
            by = by(e.uid, e.author),
        )
    }

    // Who added each item the lanes hold, as the Inbox gives it, from Received's rows as built and my feeds' history and
    // the timelines [states] ([SightingWatcher.authors]): one pass over their rows, so a long history stays quick.
    private fun index(states: List<FeedState>) {
        indexed = states
        authorOf = watcher.authors(received, states)
        authors.clear()
    }

    // Who added the item [uid] in a pill's words, 'By ALFA-2' or 'By you', as the Inbox gives it, else the seen log's
    // [sender]; none where unknown. Asked once a build.
    private fun by(
        uid: String,
        sender: String?,
    ): String? {
        if (uid in authors) return authors[uid]
        val words =
            when (val by = MarkBy.of(authorOf(uid), sender)) {
                MarkBy.You -> context.getString(R.string.timeline_by_you)
                is MarkBy.Named -> context.getString(R.string.timeline_by, by.name)
                null -> null
            }
        authors[uid] = words
        return words
    }

    // What became of an item and when, in words, its day and time never broken apart: 'Changed ×3, today 1449'.
    private fun changed(
        what: String,
        at: Long,
    ): String = listOf(what, stamp(at).replace(' ', NO_BREAK)).joinToString(SEPARATOR)

    // [item]'s details over the timelines, or over a count mark's list; Close and go to runs [go].
    private fun details(
        item: MarkItem,
        go: () -> Unit,
    ) {
        if (sheet == null) return
        markSheet.show(item, { stamp(it) }, go)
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

    // An item's symbol as the Inbox shows it: its copy's, else the frame its CoT [type] gives, or a line's or an area's
    // plain glyph. A new picture each time.
    private fun icon(
        uid: String?,
        type: String?,
    ): Drawable? {
        val size = look.dp(ICON_DP)
        return uid?.let { watcher.feeds[it] }?.let { text.icon(it.sighting, size) } ?: text.frame(type, size, uid)
    }

    // A count mark of [lane], tapped: its [marks], newest first, on a sheet over the timelines, each opening as its mark
    // does.
    private fun group(
        lane: Lane,
        marks: List<LaneMark>,
    ) {
        val rows = marks.asReversed().map { m -> markRow(m) }
        info(lane.name, listOf(spanned(marks)), null, rows)
    }

    // One mark of a count mark's list: its symbol and whole name, what became of it and when, and who added it on a small
    // line of its own, so the callsign is never what an ellipsis cuts; its details open on a tap.
    private fun markRow(m: LaneMark): View {
        val item = look.itemRow(icon(m.uid, m.type), Look.ACCENT.takeIf { m.focused }) { m.tap?.invoke() }
        item.dot.visibility = if (m.unread) View.VISIBLE else View.INVISIBLE
        item.title.text = m.title
        item.caption.text = listOf(m.what, stamp(m.at)).joinToString(SEPARATOR)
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

    // A feed lane's ⓘ, tapped: how its last read went, 'Last 7 days, as of 1209'; that it reads older changes, why
    // they are not shown where a cap or an older read left them out, or when they are read; and Data Sync's full
    // history.
    private fun feedInfo(
        state: FeedState,
        line: TimelineLine,
    ) {
        val asOf = state.timeline?.asOf
        val words = lineWords(state, line)
        val midnight = local.start(now, TimelineHours.DAY_MS)
        val shown =
            when {
                asOf == null || asOf < now - TimelineHours.DAY_MS -> words
                asOf < midnight -> context.getString(R.string.timeline_as_of_yesterday, words, clock(asOf))
                else -> context.getString(R.string.timeline_as_of, words, clock(asOf))
            }
        info(state.feed.name, listOfNotNull(shown, why(state, line)?.let(context::getString)), fullHistory(state.feed))
    }

    // Why [state]'s lane shows less than the axis reaches, as its [line] says, if it does: it reads older changes; it
    // reads them as the user opens it or scrolls back; a cap left them out; or its older read failed.
    private fun why(
        state: FeedState,
        line: TimelineLine,
    ): Int? {
        val cap = state.timeline?.capped == true || state.older == ReadOutcome.OVER_CAP
        return when (line) {
            TimelineLine.READING -> R.string.timeline_reading_older
            TimelineLine.RECENT -> R.string.timeline_older_later
            TimelineLine.CAPPED -> if (cap) R.string.timeline_capped_why else R.string.timeline_older_failed
            else -> null
        }
    }

    // Direct's ⓘ, tapped: since when this phone watches, and the spans its log cannot know, newest first, the first
    // few and how many more.
    private fun directInfo() {
        val since =
            if (seen.since > now - history.ms) {
                since(seen.since, R.string.timeline_before, R.string.timeline_before_yesterday, R.string.timeline_before_day)
            } else {
                last()
            }
        val spans = unseen().filter { it.gap != null }.asReversed()
        val gaps =
            spans.take(MAX_GAPS).map {
                val words = if (it.gap == GapKind.ATAK_OFF) R.string.timeline_atak_off else R.string.timeline_offline_gap
                context.getString(words, span(it.from, it.to))
            }
        val more =
            (spans.size - MAX_GAPS).takeIf { it > 0 }?.let {
                context.resources.getQuantityString(
                    R.plurals.timeline_gaps_more,
                    it,
                    it,
                )
            }
        info(context.getString(R.string.timeline_direct), listOf(since) + gaps + listOfNotNull(more), null)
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

    // What became of an item, for its mark.
    private fun became(
        new: Boolean,
        removed: Boolean,
    ): Became =
        when {
            new -> Became.NEW
            removed -> Became.REMOVED
            else -> Became.CHANGED
        }

    // What became of an item, in words: new, removed, or changed [count] times.
    private fun what(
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

    // How far [state]'s reads went, in words: all the axis reaches, 'Last 7 days'; less, 'Since 1842'; 'History not
    // available' or 'Offline'.
    private fun lineWords(
        state: FeedState,
        line: TimelineLine,
    ): String =
        when (line) {
            TimelineLine.WHOLE -> last()
            TimelineLine.RECENT, TimelineLine.READING, TimelineLine.CAPPED -> since(state.timeline?.from ?: now)
            TimelineLine.NOT_AVAILABLE -> context.getString(R.string.timeline_not_available)
            TimelineLine.OFFLINE -> context.getString(R.string.timeline_offline)
        }

    // All the axis reaches, in words: 'Last 24 h', 'Last 3 days' or 'Last 7 days'.
    private fun last(): String =
        context.getString(
            when (history) {
                TimelineHistory.DAY -> R.string.timeline_last_24h
                TimelineHistory.THREE_DAYS -> R.string.timeline_last_3d
                TimelineHistory.WEEK -> R.string.timeline_last_7d
            },
        )

    // [today]'s words for [time], 'Since 0914', [yesterday]'s, 'Since yesterday 2310', or [earlier]'s, 'Since Mon
    // 0914', 'Since last Fri 1632'.
    private fun since(
        time: Long,
        today: Int = R.string.timeline_since,
        yesterday: Int = R.string.timeline_since_yesterday,
        earlier: Int = R.string.timeline_since_day,
    ): String {
        val day = TimelineAxis.day(time, now, local)
        return when (val word = day.word()) {
            DayWord.NONE, DayWord.TODAY -> context.getString(today, clock(time))
            DayWord.YESTERDAY -> context.getString(yesterday, clock(time))
            else -> context.getString(earlier, weekday(day, word), clock(time))
        }
    }

    private companion object {
        const val WIDTH_DP = 400
        const val WIDE_DP = 4_000 // on its side, the whole width of the screen
        const val TARGET_DP = 44
        const val NOTICE_SP = 13f // small: it tells, it does not shout
        const val NOTICE_PAD_DP = 8
        const val ICON_DP = 24
        const val MAX_OTHERS = 16
        const val MAX_GAPS = 4
        const val NO_BREAK = '\u00A0'
        const val MUTED_ALPHA = 0.5f
        const val DISABLED_ALPHA = 0.35f
        const val TICK_MS = 60_000L
        const val SEPARATOR = ", "
        const val MINUS = "−"
        const val PLUS = "+"
        val WEEKDAYS =
            listOf(
                R.string.timeline_mon,
                R.string.timeline_tue,
                R.string.timeline_wed,
                R.string.timeline_thu,
                R.string.timeline_fri,
                R.string.timeline_sat,
                R.string.timeline_sun,
            )
    }
}

/** Whether the item [uid] is on the map now. */
internal fun onMap(uid: String) = MapView.getMapView()?.rootGroup?.deepFindUID(uid) != null
