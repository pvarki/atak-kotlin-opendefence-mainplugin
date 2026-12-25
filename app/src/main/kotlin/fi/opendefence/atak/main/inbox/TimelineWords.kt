package fi.opendefence.atak.main.inbox

import android.content.Context
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.inbox.AxisDay
import fi.opendefence.atak.main.core.inbox.DayWord
import fi.opendefence.atak.main.core.inbox.FeedState
import fi.opendefence.atak.main.core.inbox.GapKind
import fi.opendefence.atak.main.core.inbox.LocalClock
import fi.opendefence.atak.main.core.inbox.MarkBy
import fi.opendefence.atak.main.core.inbox.SeenLog
import fi.opendefence.atak.main.core.inbox.TimelineAxis
import fi.opendefence.atak.main.core.inbox.TimelineHistory
import fi.opendefence.atak.main.core.inbox.TimelineHours
import fi.opendefence.atak.main.core.inbox.TimelineLanes
import fi.opendefence.atak.main.core.inbox.TimelineLine
import fi.opendefence.atak.main.core.send.ReadOutcome
import fi.opendefence.atak.main.send.clock

/**
 * When a build of the lanes stands: [now], the phone's [local] clock over the lanes' days, and how far back the lanes
 * reach, [history]. Memory only.
 */
internal class Stand(
    val now: Long,
    val local: LocalClock,
    val history: TimelineHistory,
)

/** What an info sheet says: its [title], then its [lines]. */
internal class InfoText(
    val title: String,
    val lines: List<String>,
)

/**
 * Timelines' words, as a build of the lanes [stand]s: every date and time in them, a mark's and a lane's, what the axis
 * and TalkBack say, and the texts of the three info sheets: a feed lane's, Direct's and a count mark's. The lanes take
 * theirs through [LaneWords].
 */
internal class TimelineWords(
    private val context: Context,
    stand: Stand,
) : LaneWords {
    private val now = stand.now
    private val local = stand.local
    private val history = stand.history

    /** The words the chart draws. */
    fun chart() =
        ChartWords(
            context.getString(R.string.timeline_now),
            ::dayNames,
            ::filesShort,
            ::changes,
            ::line,
            { context.getString(R.string.timeline_lane_info, it.name) },
            ::spoken,
            ::spanned,
        )

    override fun noChanges(): String = context.getString(R.string.timeline_lane_empty)

    override fun notLoaded(): String = context.getString(R.string.timeline_not_loaded)

    override fun direct(): String = context.getString(R.string.inbox_direct)

    override fun status(
        state: FeedState,
        line: TimelineLine,
        empty: Boolean,
    ): String? =
        when (line) {
            TimelineLine.CAPPED -> context.getString(R.string.timeline_capped)
            TimelineLine.READING -> context.getString(R.string.timeline_reading_older)
            TimelineLine.NOT_AVAILABLE, TimelineLine.OFFLINE -> lineWords(state, line)
            TimelineLine.WHOLE, TimelineLine.RECENT -> noChanges().takeIf { empty }
        }

    override fun brief(line: TimelineLine): String? =
        when (line) {
            TimelineLine.CAPPED -> context.getString(R.string.timeline_capped_short)
            TimelineLine.READING -> context.getString(R.string.timelines_reading)
            else -> null
        }

    override fun before(time: Long): String =
        since(time, R.string.timeline_before, R.string.timeline_before_yesterday, R.string.timeline_before_day)

    override fun files(n: Int): String = context.resources.getQuantityString(R.plurals.timeline_files, n, n)

    override fun filesShort(n: Int): String = context.resources.getQuantityString(R.plurals.timeline_files_short, n, n)

    override fun by(by: MarkBy): String =
        when (by) {
            MarkBy.You -> context.getString(R.string.timeline_by_you)
            is MarkBy.Named -> context.getString(R.string.timeline_by, by.name)
        }

    // What became of an item, in words: new, removed, or changed [count] times.
    override fun what(
        became: Became,
        count: Int,
    ): String =
        when {
            became == Became.NEW -> context.getString(R.string.timeline_new)
            became == Became.REMOVED -> context.getString(R.string.timeline_removed)
            count > 1 -> context.getString(R.string.timeline_changed_times, count)
            else -> context.getString(R.string.timeline_changed)
        }

    // What became of an item and when, in words, its day and time never broken apart: 'Changed ×3, today 14:49'.
    override fun changed(
        what: String,
        at: Long,
    ): String = listOf(what, stamp(at).replace(' ', NO_BREAK)).joinToString(SEPARATOR)

    /**
     * A feed lane's ⓘ, tapped: how its last read went, 'Last 7 days, as of 12:09'; that it reads older changes, why
     * they are not shown where a cap or an older read left them out, or when they are read.
     */
    fun feedInfo(
        state: FeedState,
        line: TimelineLine,
    ): InfoText {
        val asOf = state.timeline?.asOf
        val words = lineWords(state, line)
        val midnight = local.start(now, TimelineHours.DAY_MS)
        val shown =
            when {
                asOf == null || asOf < now - TimelineHours.DAY_MS -> words
                asOf < midnight -> context.getString(R.string.timeline_as_of_yesterday, words, clock(context, asOf))
                else -> context.getString(R.string.timeline_as_of, words, clock(context, asOf))
            }
        return InfoText(state.feed.name, listOfNotNull(shown, why(state, line)?.let(context::getString)))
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

    /**
     * Direct's ⓘ, tapped: since when this phone watches, and the spans its [seen] log cannot know, newest first, the
     * first few and how many more.
     */
    fun directInfo(seen: SeenLog): InfoText {
        val watching = if (seen.since > now - history.ms) before(seen.since) else last()
        val unseen = TimelineLanes.unseen(seen, now, TimelineLanes.MIN_UNSEEN_MS, TimelineLanes.JOIN_UNSEEN_MS, history.ms)
        val spans = unseen.filter { it.gap != null }.asReversed()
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
        return InfoText(context.getString(R.string.timeline_direct), listOf(watching) + gaps + listOfNotNull(more))
    }

    /** A count mark's changes in words: '10 changes, 14:49–14:56', a mark changed 3 times as 3. */
    fun spanned(marks: List<LaneMark>): String {
        val n = marks.sumOf { it.count }
        return context.resources.getQuantityString(R.plurals.timeline_changes_span, n, n, span(marks.first().at, marks.last().at))
    }

    /** One mark of a count mark's list, under its name: what became of it and when. */
    fun listed(m: LaneMark): String = listOf(m.what, stamp(m.at)).joinToString(SEPARATOR)

    /**
     * When [time] was, its day named as [word] says: '14:49', 'today 14:49', 'yesterday 14:49', 'Mon 14:49' or 'last Fri
     * 14:49'.
     */
    fun stamp(
        time: Long,
        word: DayWord = TimelineAxis.day(time, now, local).word(),
    ): String {
        val at = clock(context, time)
        return when (word) {
            DayWord.NONE -> at
            DayWord.TODAY -> context.getString(R.string.timeline_today_at, at)
            DayWord.YESTERDAY -> context.getString(R.string.timeline_yesterday_at, at)
            else -> context.getString(R.string.timeline_day_at, weekday(TimelineAxis.day(time, now, local), word), at)
        }
    }

    // How many changes: '12 changes', or 'No changes'.
    private fun changes(n: Int): String {
        if (n == 0) return noChanges()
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

    // From [from] to [to] in words: within a day, its day said once, '14:49–14:56', 'Mon 23:10–23:40'; across days,
    // both, today's too, 'Wed 09:32 – today 15:27'.
    private fun span(
        from: Long,
        to: Long,
    ): String {
        val (first, last) = TimelineAxis.spanWords(TimelineAxis.day(from, now, local), TimelineAxis.day(to, now, local))
        val words = if (last == DayWord.NONE) R.string.timeline_span else R.string.timeline_span_days
        return context.getString(words, stamp(from, first), stamp(to, last))
    }

    // A mark in words, once: its whole name without its date-time group, what became of it and when, and who added it,
    // 'T-72, New, 14:49, By ALFA-2'; an hour's files' changes, '2 files changed, 14:49'.
    private fun spoken(m: LaneMark): String {
        val name = TimelineAxis.short(m.title, Int.MAX_VALUE).takeIf { m.became != Became.FILES }
        return listOfNotNull(name, m.what, stamp(m.at), m.by).joinToString(SEPARATOR)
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

    // How far [state]'s reads went, in words: all the axis reaches, 'Last 7 days'; less, 'Since 18:42'; 'History not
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

    /**
     * Received's words when nothing has arrived since [time]: 'Nothing has arrived since 18:42', 'since yesterday 23:10',
     * 'since Mon 09:14' or 'since last Fri 16:32'.
     */
    fun nothingSince(time: Long): String =
        since(time, R.string.received_nothing, R.string.received_nothing_yesterday, R.string.received_nothing_day)

    // [today]'s words for [time], 'Since 09:14', [yesterday]'s, 'Since yesterday 23:10', or [earlier]'s, 'Since Mon
    // 09:14', 'Since last Fri 16:32'.
    private fun since(
        time: Long,
        today: Int = R.string.timeline_since,
        yesterday: Int = R.string.timeline_since_yesterday,
        earlier: Int = R.string.timeline_since_day,
    ): String {
        val day = TimelineAxis.day(time, now, local)
        return when (val word = day.word()) {
            DayWord.NONE, DayWord.TODAY -> context.getString(today, clock(context, time))
            DayWord.YESTERDAY -> context.getString(yesterday, clock(context, time))
            else -> context.getString(earlier, weekday(day, word), clock(context, time))
        }
    }

    private companion object {
        const val MAX_GAPS = 4
        const val NO_BREAK = ' '
        const val SEPARATOR = ", "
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
