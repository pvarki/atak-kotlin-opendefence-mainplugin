package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.splitStamp
import java.util.Locale

/** A tick of a [TimelineAxis] at [time], epoch milliseconds, at [x]: the local [hour], 0 to 23, and [minute] it marks. */
data class Tick(
    val time: Long,
    val x: Float,
    val hour: Int,
    val minute: Int = 0,
) {
    /** Its label, `1300` or `1330`, as the phone's clock writes it. */
    val label: String get() = String.format(Locale.ROOT, "%02d%02d", hour, minute)

    /** Its label in short, the hour alone: `13`, for an axis whose labels lie hours apart. */
    val short: String get() = String.format(Locale.ROOT, "%02d", hour)

    /** Local midnight: the day changes here, yesterday on its left, since the axis ends now. */
    val midnight: Boolean get() = hour == 0 && minute == 0
}

/**
 * How an axis marks its time: a label each [step] milliseconds, the hour alone where [short] (`13`), else with its
 * minutes (`1300`); and between them, if any, a tick without a label each [minor]. A step of a day labels the days
 * alone ([days]), by name at each midnight.
 */
data class Scale(
    val step: Long,
    val short: Boolean,
    val minor: Long?,
) {
    /** Whether only the days are named, no hour. */
    val days: Boolean get() = step >= TimelineHours.DAY_MS
}

/**
 * How words name the day of a time: [NONE] today, unless [TODAY] is asked for; [YESTERDAY]; its [WEEKDAY] ('Mon') in the
 * week before; and [LAST_WEEKDAY] ('last Fri') a week back or more, which never reads as today.
 */
enum class DayWord { NONE, TODAY, YESTERDAY, WEEKDAY, LAST_WEEKDAY }

/**
 * A local day as the axis names it: [back] days before today, 0 today and 1 yesterday; its [weekday], 1 Monday to 7;
 * and its [date], the day of its month, 1 to 31.
 */
data class AxisDay(
    val back: Int,
    val weekday: Int,
    val date: Int = 1,
) {
    /** How words name a time on it ([DayWord]): today by its time alone, unless [today] asks for its name. */
    fun word(today: Boolean = false): DayWord =
        when {
            back <= 0 -> if (today) DayWord.TODAY else DayWord.NONE
            back == 1 -> DayWord.YESTERDAY
            back < WEEK -> DayWord.WEEKDAY
            else -> DayWord.LAST_WEEKDAY
        }

    private companion object {
        const val WEEK = 7
    }
}

/**
 * Words of a day change on an axis, from [left]: the name of the axis's [day], its days counted from the oldest, 0;
 * or, with [day] null, the time of the midnight it is centred on. They name the day change at index [midnight], if
 * any: the name at the view's left edge names the day the view begins in, at no day change.
 */
data class DayMark(
    val left: Float,
    val day: Int?,
    val midnight: Int? = null,
)

/**
 * Where an axis's words go ([TimelineAxis.dayMarks]): those at its right end from [end], today's name where [today],
 * else now's; then those of its [days].
 */
data class AxisWords(
    val end: Float,
    val today: Boolean,
    val days: List<DayMark>,
)

/**
 * An axis's words placed with each day's name chosen ([TimelineAxis.dayNames]): [words], each day named by its name at
 * [names] in its list, by day, oldest first; and which of the right end's words and the days' [shown], in that order.
 */
data class DayNames(
    val words: AxisWords,
    val names: List<Int>,
    val shown: List<Boolean>,
)

/**
 * A tick of a folded lane's strip, from [left] to [right]: [count] marks close together, [unread] when any is, and
 * [quiet] when every one is a removal or files' changes.
 */
data class StripTick(
    val left: Float,
    val right: Float,
    val count: Int,
    val unread: Boolean,
    val quiet: Boolean,
)

/**
 * How far a mark's words reach past its symbol, the pill's end and all: all of them, [whole]; cut with an ellipsis to
 * the room there is, down to [cut]; else [bare]: none for a mark alone, and for a count mark its '+4', which it always
 * keeps, so it always reads as a count.
 */
data class Words(
    val whole: Float,
    val cut: Float = whole,
    val bare: Float = 0f,
)

/**
 * A mark on a lane, as [TimelineAxis.place] puts it: the [members] it stands for, indices of the marks given, oldest
 * first, one or, merged into a count mark, more; its [row], 0 the lowest; its newest member's symbol from [at], at that
 * member's time; its pill from [left] to [right]: the symbol alone, or its words after it or before it; and the words
 * it always keeps, [bare], a count mark's '+4'.
 */
data class Slot(
    val members: List<Int>,
    val row: Int,
    val at: Float,
    val left: Float,
    val right: Float,
    val bare: Float = 0f,
) {
    /** Whether it is a count mark, marks close in time merged. */
    val merged: Boolean get() = members.size > 1

    /** Its newest member. */
    val newest: Int get() = members.last()

    /** Whether its words run before its symbol, right-aligned to it. */
    val before: Boolean get() = left < at

    /** The least of it a view shows, from its left to its right edge: its symbol, [symbol] wide, and its [bare] words. */
    fun least(symbol: Float): Pair<Float, Float> = if (before) (at - bare) to (at + symbol) else at to (at + symbol + bare)
}

/**
 * How much of a mark a view shows: all of it, its least, its symbol and a count mark's '+4', or none of it, so none is
 * ever cut and a count always reads as a count.
 */
enum class Showing { WHOLE, LEAST, NONE }

/** What a mark of a feed's lane stands for: one [entry] of its timeline at [at], or else the hour's [files] changes. */
data class FeedMark(
    val at: Long,
    val entry: TimelineEntry?,
    val files: Int = 0,
) {
    override fun toString(): String = "FeedMark(${entry?.kind}, $files)"
}

/**
 * A span of Direct's window, [from] to [to] epoch milliseconds, in which nothing is known: a [gap] of the seen log,
 * gaps close together joined, or, with none, the time before this phone began to watch.
 */
data class Unseen(
    val from: Long,
    val to: Long,
    val gap: GapKind? = null,
)

/**
 * Timelines on one axis: the [window] before [now], 7 days unless Timeline history is shorter, left to right, older on
 * the left and now at the right end, [hourPx] pixels an hour after [lead] pixels and before [trail]. Its hours and days
 * are the phone's own, as its [clock] tells them at each instant, across a summer time change too. Times are epoch
 * milliseconds and positions pixels from the axis's left end.
 */
class TimelineAxis(
    val now: Long,
    private val clock: LocalClock,
    val hourPx: Float,
    private val lead: Float,
    private val trail: Float,
    val window: Long = TimelineHours.WINDOW_MS,
) {
    /** The oldest time on the axis. */
    val from: Long = now - window

    /** Where [time] lies; a time outside the window lies beyond an end. */
    fun x(time: Long): Float = lead + ((time - from).toDouble() * hourPx / TimelineHours.HOUR_MS).toFloat()

    /** The time that lies at [x], the inverse of [x]: e.g. the time at the lanes' right edge as the phone turns. */
    fun time(x: Float): Long = from + ((x - lead).toDouble() * TimelineHours.HOUR_MS / hourPx).toLong()

    /** The axis from end to end. */
    val width: Float get() = x(now) + trail

    /**
     * Where the span a view shows begins, its left edge at [left]: [lead] in, past the room for the oldest marks'
     * symbols, so at the right end it is now less that span, not the older time at the edge itself.
     */
    fun begins(left: Float): Long = time(left + lead)

    /** Where the days change, oldest first: each local midnight after [from], today's at now itself at the latest. */
    val midnights: List<Long> = clock.every(TimelineHours.DAY_MS, from, now).map { it.first }

    /** The days on the axis, oldest first: the one [from] lies in, then the one each of [midnights] begins, today last. */
    val days: List<AxisDay> get() = (listOf(from) + midnights).map { day(it, now, clock) }

    /**
     * A tick each [step] milliseconds of local time, which divides a day, within the window, oldest first, labelled by
     * the clock at its instant: an hour the clock went back over has its ticks twice, one it skipped none.
     */
    fun ticks(step: Long = TimelineHours.HOUR_MS): List<Tick> =
        clock.every(step, from, now).map { (t, local) ->
            val minutes = (local / MINUTE_MS) % DAY_MINUTES
            Tick(t, x(t), (minutes / HOUR_MINUTES).toInt(), (minutes % HOUR_MINUTES).toInt())
        }

    companion object {
        private const val MINUTE_MS = 60_000L
        private const val HOUR_MINUTES = 60L
        private const val DAY_MINUTES = 24 * HOUR_MINUTES
        private const val HALF_HOUR_MS = 30 * MINUTE_MS

        /** The longest short name a mark shows. */
        const val MAX_NAME = 14

        /** The widest step whose labels keep their minutes, `1300`: beyond it, they lose them so they stay dense. */
        const val MAX_FULL_MS = 3 * TimelineHours.HOUR_MS

        /** The shortest span the lanes' width shows: zoomed in all the way. */
        const val MIN_SPAN_MS = TimelineHours.HOUR_MS

        /** The longest: zoomed out all the way, the whole window, unless Timeline history is shorter. */
        const val MAX_SPAN_MS = TimelineHours.WINDOW_MS

        // Between a day's labels, a tick each 6 hours.
        private const val QUARTER_DAY_MS = 6 * TimelineHours.HOUR_MS
        private const val WEEK_DAYS = 7
        private const val THURSDAY = 3 // 1970-01-01, the epoch's first day, from Monday 0
        private const val EPOCH_FROM_MARCH = 719_468L // days from 0000-03-01 to 1970-01-01
        private const val ERA_DAYS = 146_097L // 400 years
        private const val CENTURY = 36_524L
        private const val FOUR_YEARS = 1_460L
        private const val YEAR_DAYS = 365L
        private const val MONTHS_DAYS = 153L // March to July, a run of 31, 30, 31, 30, 31 days

        /** The ticks an axis takes, the finest first: half hours, hours, every 2, 3 or 6 hours, and days. */
        val STEPS: List<Long> = listOf(HALF_HOUR_MS) + listOf(1L, 2L, 3L, 6L, 24L).map { it * TimelineHours.HOUR_MS }

        // The steps of short labels, an hour at least.
        private val HOURS = STEPS.filter { it >= TimelineHours.HOUR_MS }

        /**
         * [name] as a mark shows it: without a leading date-time group, `DDHHMMZMONYYYY`, the older `DDHHMMMONYY` or
         * another client's, then `-` or a space, in any case, since the axis shows the time ([splitStamp]); cut to [max]
         * with an ellipsis. A name that is only a stamp stays whole. The card keeps it all.
         */
        fun short(
            name: String,
            max: Int = MAX_NAME,
        ): String {
            val rest = splitStamp(name, loose = true).second.trimStart().ifEmpty { name }
            return Display.ellipsised(rest, max)
        }

        /**
         * The span the lanes' width shows as Timelines open: the last 24 h, ending at [now], fitted from the oldest of
         * the changes at [times] in them, never under [MIN_SPAN_MS]; all 24 h with none there.
         */
        fun span(
            times: Iterable<Long>,
            now: Long,
        ): Long {
            val oldest = times.filter { it in now - TimelineHours.DAY_MS..now }.minOrNull() ?: (now - TimelineHours.DAY_MS)
            return (now - oldest).coerceIn(MIN_SPAN_MS, TimelineHours.DAY_MS)
        }

        /** [span] zoomed one step, [inward] to half of it, else out to twice it, within [MIN_SPAN_MS] and [max]. */
        fun zoom(
            span: Long,
            inward: Boolean,
            max: Long = MAX_SPAN_MS,
        ): Long = (if (inward) span / 2 else span * 2).coerceIn(MIN_SPAN_MS, max)

        /** [span] pinched by [factor], over 1 as the fingers part, which zooms in: within [MIN_SPAN_MS] and [max]. */
        fun pinch(
            span: Long,
            factor: Float,
            max: Long = MAX_SPAN_MS,
        ): Long {
            require(factor > 0f) { "fingers apart" }
            return (span / factor.toDouble()).toLong().coerceIn(MIN_SPAN_MS, max)
        }

        /**
         * How words name the days of a span from [from] to [to]: its start's as [AxisDay.word] does; its end's not on the
         * same day, else its own, today's too, so a span that ends today never reads as one within the day it began.
         */
        fun spanWords(
            from: AxisDay,
            to: AxisDay,
        ): Pair<DayWord, DayWord> = from.word() to if (to.back == from.back) DayWord.NONE else to.word(today = true)

        /** The local day of [time] as an axis ending at [now] names it ([AxisDay]), by the [clock] at each. */
        fun day(
            time: Long,
            now: Long,
            clock: LocalClock,
        ): AxisDay {
            val date = clock.date(time)
            return AxisDay((clock.date(now) - date).toInt(), ((date + THURSDAY) % WEEK_DAYS).toInt() + 1, dayOfMonth(date))
        }

        /** The day of its month, 1 to 31, of the [epochDay], days since 1970-01-01, on the Gregorian calendar. */
        fun dayOfMonth(epochDay: Long): Int {
            // Days since 0000-03-01, in 400-year eras, so a leap day ends its year.
            val z = epochDay + EPOCH_FROM_MARCH
            val era = (if (z >= 0) z else z - ERA_DAYS + 1) / ERA_DAYS
            val inEra = z - era * ERA_DAYS
            val year = (inEra - inEra / FOUR_YEARS + inEra / CENTURY - inEra / (ERA_DAYS - 1)) / YEAR_DAYS
            val inYear = inEra - (YEAR_DAYS * year + year / 4 - year / 100)
            val month = (5 * inYear + 2) / MONTHS_DAYS
            return (inYear - (MONTHS_DAYS * month + 2) / 5 + 1).toInt()
        }

        /** Pixels an hour that show [span] across [room] pixels. */
        fun hourPx(
            span: Long,
            room: Float,
        ): Float = (room.toDouble() * TimelineHours.HOUR_MS / span).toFloat()

        /** The finest of [STEPS] whose ticks lie at least [apart] pixels apart at [hourPx], so their labels never crowd. */
        fun step(
            hourPx: Float,
            apart: Float,
        ): Long = STEPS.firstOrNull { it.toDouble() * hourPx / TimelineHours.HOUR_MS >= apart } ?: STEPS.last()

        /**
         * How an axis at [hourPx] marks its time: labels with their minutes, `1300`, [apart] pixels apart at least,
         * where those lie [MAX_FULL_MS] apart or less; else the hour alone, `13`, [shortApart] apart, never under an
         * hour, so the labels stay dense; else the days alone. Between days, a tick each 6 hours, between labels hours
         * apart, a tick each hour, and between hourly ones each half hour, where those lie [minorApart] apart.
         */
        fun scale(
            hourPx: Float,
            apart: Float,
            shortApart: Float,
            minorApart: Float,
        ): Scale {
            fun px(step: Long) = step.toDouble() * hourPx / TimelineHours.HOUR_MS
            val full = step(hourPx, apart)
            val short = full > MAX_FULL_MS
            val step = if (short) HOURS.firstOrNull { px(it) >= shortApart } ?: HOURS.last() else full
            val minor =
                when {
                    step >= TimelineHours.DAY_MS -> QUARTER_DAY_MS
                    step > TimelineHours.HOUR_MS -> TimelineHours.HOUR_MS
                    step == TimelineHours.HOUR_MS -> HALF_HOUR_MS
                    else -> null
                }
            return Scale(step, short, minor?.takeIf { px(it) >= minorApart })
        }

        /**
         * Where each mark goes on a lane, in [maxRows] rows at most. A mark is its symbol, [symbol] pixels wide and
         * centred on its time at [xs], then its [words]; nothing passes 0 or [limit], now, so a symbol near either end
         * moves in. None overlaps another: they lie [gap] apart at least.
         *
         * The newest are placed first, since they matter most. Each takes the lowest row where its words fit whole after
         * its symbol, up to the mark after it in its row, else the row with the most room there, and its words cut to
         * that room, else none. A row's newest at now, with no room after its symbol, takes them before it, right-aligned
         * to it, and gives them up, as far as it must, to an older mark's symbol.
         *
         * With no row free, a mark merges with a row's oldest mark into a count mark only where its symbol touches that
         * mark's symbol, or its '+4', a count mark first, else the nearest; else a row's oldest gives up words before its
         * symbol for it, the one keeping the most, else the older. So a count mark holds only changes close in time,
         * under its own pill, never a chain of them hours long to now, and a mark under the words of one at now keeps
         * its own place. It lies at its newest member's symbol and always keeps its [counted] words' bare '+4', after its
         * symbol, else before it; where neither has room, it merges with the mark after it in its row.
         *
         * Last, each mark whose words do not fit after its symbol, not even cut, takes them before it, right-aligned to
         * it, where the room on its left is free.
         */
        fun place(
            xs: List<Float>,
            words: List<Words>,
            symbol: Float,
            limit: Float,
            gap: Float,
            maxRows: Int = Int.MAX_VALUE,
            counted: (List<Int>) -> Words = { Words(0f) },
        ): List<Slot> {
            require(xs.size == words.size) { "words for each mark" }
            require(maxRows >= 1) { "a row at least" }
            val placing = Placing(xs, words, symbol, limit, gap, counted)
            val rows = ArrayList<ArrayList<Building>>() // each row's slots, the newest first
            for (i in xs.indices.sortedByDescending { xs[it] }) {
                val at = placing.at(i)
                val end = at + symbol + gap // where the mark after it in its row may begin
                val free = rows.indices.filter { end <= placing.left(rows[it].last()) } + listOfNotNull(rows.size.takeIf { it < maxRows })
                if (free.isNotEmpty()) {
                    fun ceiling(row: Int) = rows.getOrNull(row)?.last()?.let { placing.left(it) - gap } ?: limit
                    val row = free.firstOrNull { placing.whole(i, at, ceiling(it)) } ?: free.maxBy { ceiling(it) }
                    val slot = Building(arrayListOf(i), at, ceiling(row))
                    if (row == rows.size) rows.add(ArrayList())
                    placing.add(rows[row], slot)
                    continue
                }
                val heads = rows.map { it.last() } // each row's oldest
                val target =
                    heads
                        .filter { end > placing.floor(it) }
                        .minWithOrNull(compareBy({ it.members.size == 1 }, { placing.floor(it) }))
                if (target != null) {
                    placing.merge(rows[heads.indexOf(target)], i)
                    continue
                }
                val give = heads.maxWith(compareBy<Building> { placing.kept(it, end) }.thenByDescending { it.at })
                placing.fit(give, end)
                placing.add(rows[heads.indexOf(give)], Building(arrayListOf(i), at, placing.left(give) - gap))
            }
            rows.forEach(placing::loosen)
            return rows.flatMapIndexed { r, row ->
                row.map { Slot(it.members.toList(), r, it.at, placing.left(it), placing.right(it), placing.words(it).bare) }
            }
        }

        // A slot as [place] builds it: its members, oldest first, its newest symbol's left edge, and where the mark after
        // it in its row begins, less the gap, or now; its words so far, after its symbol or [before] it.
        private class Building(
            val members: MutableList<Int>,
            val at: Float,
            val ceiling: Float,
        ) {
            var words = 0f
            var before = false
        }

        // The sizes [place] works with.
        private class Placing(
            private val xs: List<Float>,
            private val words: List<Words>,
            private val symbol: Float,
            private val limit: Float,
            private val gap: Float,
            private val counted: (List<Int>) -> Words,
        ) {
            // Mark [i]'s symbol's left edge: centred on its time, never before 0 or past now.
            fun at(i: Int): Float = maxOf(0f, minOf(xs[i] - symbol / 2, limit - symbol))

            fun words(slot: Building): Words = if (slot.members.size > 1) counted(slot.members) else words[slot.members.single()]

            fun left(slot: Building): Float = if (slot.before) slot.at - slot.words else slot.at

            fun right(slot: Building): Float = slot.at + symbol + if (slot.before) 0f else slot.words

            // How far left [slot] still reaches with as few words before its symbol as it keeps: a count mark's '+4'.
            fun floor(slot: Building): Float = if (slot.before) slot.at - words(slot).bare else slot.at

            // Whether mark [i], its symbol from [at], has room for all its words by [ceiling]: after its symbol, or
            // where [ceiling] is now, before it.
            fun whole(
                i: Int,
                at: Float,
                ceiling: Float,
            ): Boolean = words[i].whole <= ceiling - at - symbol || (ceiling >= limit && words[i].whole <= at)

            // [slot], its words fitted, added to [row] as its oldest.
            fun add(
                row: MutableList<Building>,
                slot: Building,
            ) {
                fit(slot, 0f)
                row.add(slot)
            }

            // Mark [i] merged into [row]'s oldest; where that count mark has no room for its '+4', into the mark after
            // it, as often as it takes.
            fun merge(
                row: MutableList<Building>,
                i: Int,
            ) {
                row.last().members.add(0, i)
                while (!fit(row.last(), 0f) && row.size > 1) {
                    val oldest = row.removeAt(row.lastIndex)
                    row.last().members.addAll(0, oldest.members)
                }
            }

            // How much of its words before its symbol [slot] keeps beginning from [from].
            fun kept(
                slot: Building,
                from: Float,
            ): Float = best(words(slot), Float.NEGATIVE_INFINITY, slot.at - from, now = true)?.first ?: 0f

            // Sets [slot]'s words: after its symbol by its ceiling; before it from [from] where it is at now, else only a
            // count mark's '+4' with no room after it. False where a count mark's '+4' fits neither, which leaves it none.
            fun fit(
                slot: Building,
                from: Float,
            ): Boolean {
                val words = words(slot)
                val after = slot.ceiling - slot.at - symbol
                val before = slot.at - from
                val fitted =
                    best(words, after, if (slot.ceiling >= limit) before else Float.NEGATIVE_INFINITY, slot.ceiling >= limit)
                        ?: (words.bare to true).takeIf { words.bare <= before }
                slot.words = fitted?.first ?: 0f
                slot.before = fitted?.second ?: false
                return fitted != null
            }

            // [row]'s marks, oldest first, whose words are not whole take them before their symbols instead, from the
            // mark before them, where they fit better there.
            fun loosen(row: List<Building>) {
                var from = 0f
                for (k in row.size - 1 downTo 0) {
                    val slot = row[k]
                    val ceiling = row.getOrNull(k - 1)?.let { left(it) - gap } ?: limit
                    val words = words(slot)
                    if (slot.before || slot.words < words.whole) {
                        best(words, ceiling - slot.at - symbol, slot.at - from, ceiling >= limit)?.let { (w, before) ->
                            slot.words = w
                            slot.before = before
                        }
                    }
                    from = right(slot) + gap
                }
            }

            // The words [words] take with [after] pixels after the symbol and [before] before it, and whether before: all
            // of them after it; else, at [now], all of them before it, then cut to the wider room; else cut after it, so
            // they read as the symbol's and stay in view with it, then all or cut before it; else bare, after, else
            // before; null where not even those fit.
            private fun best(
                words: Words,
                after: Float,
                before: Float,
                now: Boolean,
            ): Pair<Float, Boolean>? =
                when {
                    words.whole <= after -> words.whole to false
                    now && words.whole <= before -> words.whole to true
                    words.cut <= after && (!now || after >= before) -> after to false
                    words.whole <= before -> words.whole to true
                    words.cut <= before -> before to true
                    words.bare <= after -> words.bare to false
                    words.bare <= before -> words.bare to true
                    else -> null
                }
        }

        /**
         * How many rows of marks each lane gets: as many as its marks [need], 0 for none, up to [cap]; and where [window]
         * lanes with marks, with the lines between them, each [fixed] pixels tall besides its rows of [pitch], would not
         * fit in [room] pixels, less [peek] for the top of the next where more follow, the lane among them with the most
         * rows gives one up, the first of those tied, down to one each. A lane with none, a folded lane's line or one
         * with no change, never counts toward the window, so lines leave the lanes with marks their rows.
         */
        fun rows(
            need: List<Int>,
            fixed: List<Float>,
            cap: Int,
            pitch: Float,
            room: Float,
            window: Int,
            peek: Float = 0f,
        ): List<Int> {
            require(need.size == fixed.size && cap >= 1 && window >= 1) { "a height for each lane, a row and a lane" }
            val rows = need.map { it.coerceIn(0, cap) }.toMutableList()
            val marked = rows.indices.filter { rows[it] > 0 }
            val k = minOf(window, marked.size)
            if (k == 0) return rows
            while (true) {
                val over =
                    (0..marked.size - k).firstOrNull { s ->
                        val (a, b) = marked[s] to marked[s + k - 1]
                        val fits = if (need.size > b - a + 1) room - peek else room
                        (a..b).sumOf { (fixed[it] + rows[it] * pitch).toDouble() } > fits
                    }
                val give =
                    over?.let { s -> (marked[s]..marked[s + k - 1]).filter { rows[it] > 1 }.maxByOrNull { rows[it] } } ?: return rows
                rows[give]--
            }
        }

        /**
         * Where a tap takes each of a row's marks, drawn from the left to the right of each of [spans], left to right:
         * each widened evenly to [least] at least, a gloved finger's width, but never past the middle of the room
         * between it and a neighbour.
         */
        fun targets(
            spans: List<Pair<Float, Float>>,
            least: Float,
        ): List<Pair<Float, Float>> =
            spans.mapIndexed { i, (l, r) ->
                val grow = maxOf(0f, (least - (r - l)) / 2)
                val from = spans.getOrNull(i - 1)?.let { maxOf(l - grow, (it.second + l) / 2) } ?: (l - grow)
                val to = spans.getOrNull(i + 1)?.let { minOf(r + grow, (r + it.first) / 2) } ?: (r + grow)
                from to to
            }

        /**
         * Which labels on an axis show in a view from [left] to [right], each from its left to its right edge, in the
         * order given, the first first: each shows when it lies wholly in the view and clears every label shown before it
         * by [gap].
         */
        fun shown(
            spans: List<Pair<Float, Float>>,
            gap: Float,
            left: Float = Float.NEGATIVE_INFINITY,
            right: Float = Float.POSITIVE_INFINITY,
        ): List<Boolean> {
            val kept = ArrayList<Pair<Float, Float>>()
            return spans.map { s ->
                val clear = s.first >= left && s.second <= right && kept.none { s.first < it.second + gap && it.first < s.second + gap }
                if (clear) kept.add(s)
                clear
            }
        }

        /**
         * Where the words of an axis's right end and of its day changes go in a view from [left] to [right] ([AxisWords]),
         * so every day change in view is named: its [midnights], oldest first, begin the axis's days after the one at its
         * left end, today last, their names [names] wide; now's label, [nowWidth] wide, is centred on [now], within the
         * axis's [end].
         *
         * - **Hours.** Today's midnight shows its time, [timeWidth] wide, centred on it. Where that would crowd now's
         *   label in view, the right end names today instead of now: just after its midnight, or ending at the axis's end
         *   where it has no room there.
         * - **Days alone**, [timeWidth] null: the right end names today, so the day before has room for its name;
         *   where the end is out of view, today is named as any day is.
         * - The day the view begins in, but today, is named at its left edge, [pad] in, pushed out by the next day
         *   change's words; where it has no room and that change is today's, today is named just after its midnight in
         *   place of its time, or by the right end where that would crowd now's label. Each other day change in view is
         *   named [gap] after it.
         */
        fun dayMarks(
            midnights: List<Float>,
            names: List<Float>,
            timeWidth: Float?,
            now: Float,
            nowWidth: Float,
            end: Float,
            left: Float,
            right: Float,
            pad: Float,
            gap: Float,
        ): AxisWords {
            require(names.size == midnights.size + 1) { "a name for each day" }
            val today = midnights.size
            val nowLeft = minOf(now - nowWidth / 2, end - nowWidth)
            val tm = midnights.lastOrNull() ?: return AxisWords(nowLeft, false, emptyList())
            val todayWidth = names[today]
            val todayLeft = minOf(tm + gap, end - todayWidth)

            fun shows(
                at: Float,
                width: Float,
            ) = at >= left && at + width <= right
            var endsToday = timeWidth == null && shows(todayLeft, todayWidth)
            var time: Float? = null
            if (timeWidth != null) {
                val t = tm - timeWidth / 2
                val crowds = shows(nowLeft, nowWidth) && t + timeWidth + gap > nowLeft
                endsToday = crowds && shows(todayLeft, todayWidth)
                time = t.takeUnless { crowds }
            }
            val marks = ArrayList<DayMark>()
            val first = midnights.count { it <= left } // the day the view begins in
            if (first < today) {
                val next = midnights[first]
                val words =
                    when {
                        first + 1 < today -> next
                        endsToday -> minOf(next, todayLeft)
                        else -> time ?: next
                    }
                val at = minOf(left + pad, words - gap - names[first])
                if (at >= left) {
                    marks.add(DayMark(at, first))
                } else if (first + 1 == today && time != null) {
                    time = null // today's name after its midnight, in place of its time, unless that crowds now's
                    endsToday = shows(nowLeft, nowWidth) && tm + gap + todayWidth + gap > nowLeft && shows(todayLeft, todayWidth)
                }
            }
            for (k in first until today) {
                val m = midnights[k]
                if (m > right) break
                val day = k + 1
                when {
                    day < today -> marks.add(DayMark(m + gap, day, k))

                    endsToday -> Unit

                    // the right end names it
                    time != null -> marks.add(DayMark(time, null, k))

                    else -> marks.add(DayMark(m + gap, day, k))
                }
            }
            return AxisWords(if (endsToday) todayLeft else nowLeft, endsToday, marks)
        }

        /**
         * Where the words of an axis's right end and of its day changes go, as [dayMarks] places them, with each day
         * named by the first of its [names] that fits: their widths, widest first, e.g. its name, its weekday, then the
         * day of its month. A day starts at the first that ends within its day, [day] pixels wide, after the [gap] its
         * words start at, so it never reaches the next day change; where its words do not show whole in the view, clear
         * by [gap] of those named before it, and by [clear], an em, of the right end's words, which no day change's
         * rhythm sets apart from the day before, so the two never read as one ([apart]), it takes its next name, until
         * each day the view names shows, or has no narrower name. Its other arguments are [dayMarks]'s.
         */
        fun dayNames(
            midnights: List<Float>,
            names: List<List<Float>>,
            day: Float,
            timeWidth: Float?,
            now: Float,
            nowWidth: Float,
            end: Float,
            left: Float,
            right: Float,
            pad: Float,
            gap: Float,
            clear: Float = gap,
        ): DayNames {
            require(names.size == midnights.size + 1 && names.all { it.isNotEmpty() }) { "names for each day" }
            val chosen = names.map { n -> n.indexOfFirst { it + gap <= day }.takeIf { it >= 0 } ?: n.lastIndex }.toMutableList()
            while (true) {
                val widths = names.mapIndexed { i, n -> n[chosen[i]] }
                val words = dayMarks(midnights, widths, timeWidth, now, nowWidth, end, left, right, pad, gap)
                val spans =
                    listOf(words.end to words.end + if (words.today) widths.last() else nowWidth) +
                        words.days.map { d -> d.left to d.left + (d.day?.let(widths::get) ?: timeWidth ?: 0f) }
                val named = listOf(true) + words.days.map { it.day != null }
                val shown = apart(spans, named, gap, maxOf(gap, clear), left, right)
                val narrower = unnamed(words, shown, midnights, left, right).filter { chosen[it] < names[it].lastIndex }
                if (narrower.isEmpty()) return DayNames(words, chosen, shown)
                narrower.forEach { chosen[it]++ }
            }
        }

        // Which of [spans] show, as [shown] does, each clear by [gap] of those shown before it, but the right end's
        // words, the first, and a [named] day's by [clear].
        private fun apart(
            spans: List<Pair<Float, Float>>,
            named: List<Boolean>,
            gap: Float,
            clear: Float,
            left: Float,
            right: Float,
        ): List<Boolean> {
            val kept = ArrayList<Int>()
            return spans.indices.map { i ->
                val (l, r) = spans[i]
                val clearOf = { k: Int -> if (named[i] && named[k] && (i == 0 || k == 0)) clear else gap }
                val shows =
                    l >= left && r <= right && kept.none { k -> l < spans[k].second + clearOf(k) && spans[k].first < r + clearOf(k) }
                if (shows) kept.add(i)
                shows
            }
        }

        // The days the view should name but does not show the name of, as [words] places them and [shown] says: the one
        // it begins in, but today; and each beginning at a midnight in view, but today where the right end names it or
        // its midnight shows its time.
        private fun unnamed(
            words: AxisWords,
            shown: List<Boolean>,
            midnights: List<Float>,
            left: Float,
            right: Float,
        ): List<Int> {
            val today = midnights.size
            val first = midnights.count { it <= left }
            val due = ArrayList<Int>()
            if (first < today) due.add(first)
            for (k in first until today) {
                if (midnights[k] > right) break
                val timed = words.days.any { it.day == null && it.midnight == k }
                if (k + 1 < today || !(words.today || timed)) due.add(k + 1)
            }
            return due.filter { d -> words.days.indices.none { words.days[it].day == d && shown[1 + it] } }
        }

        /**
         * A folded lane's strip: a tick [width] wide centred on each of [xs], left to right, [unread] and [quiet] as
         * each mark is; ticks less than [gap] apart are one, from the first's left to the last's right ([StripTick]).
         */
        fun strip(
            xs: List<Float>,
            unread: List<Boolean>,
            quiet: List<Boolean>,
            width: Float,
            gap: Float,
        ): List<StripTick> {
            require(xs.size == unread.size && xs.size == quiet.size) { "a state for each mark" }
            val ticks = ArrayList<StripTick>()
            for (i in xs.indices) {
                val l = xs[i] - width / 2
                val last = ticks.lastOrNull()
                if (last != null && l - last.right < gap) {
                    ticks[ticks.lastIndex] =
                        StripTick(last.left, maxOf(last.right, l + width), last.count + 1, last.unread || unread[i], last.quiet && quiet[i])
                } else {
                    ticks.add(StripTick(l, l + width, 1, unread[i], quiet[i]))
                }
            }
            return ticks
        }

        /**
         * How much of a mark from [left] to [right], its least from [leastLeft] to [leastRight] ([Slot.least]), shows in a
         * view from [viewLeft] to [viewRight]: all of it where it fits; its least where only that does; else none of it.
         */
        fun showing(
            left: Float,
            right: Float,
            leastLeft: Float,
            leastRight: Float,
            viewLeft: Float,
            viewRight: Float,
        ): Showing =
            when {
                left >= viewLeft && right <= viewRight -> Showing.WHOLE
                leastLeft >= viewLeft && leastRight <= viewRight -> Showing.LEAST
                else -> Showing.NONE
            }

        /**
         * Whether a lane from [top] to [bottom] has been on a screen from [viewTop] to [viewBottom]: as much of it as
         * [need], or all of a shorter one.
         */
        fun seen(
            top: Float,
            bottom: Float,
            viewTop: Float,
            viewBottom: Float,
            need: Float,
        ): Boolean = minOf(bottom, viewBottom) - maxOf(top, viewTop) >= minOf(need, bottom - top)
    }
}

/** What a lane of the Timelines axis holds, from a feed's timeline or the seen log. */
object TimelineLanes {
    /** Gaps of the seen log shorter than this are left off Direct's lane: e.g. a quick restart. */
    const val MIN_UNSEEN_MS = 5 * 60_000L

    /** Gaps of the seen log closer together than this, with nothing seen between them, are one span. */
    const val JOIN_UNSEEN_MS = 10 * 60_000L

    /**
     * The order lanes show in, indices of [busy], how many marks each holds in the span Timelines open on: the busiest
     * first, so the lane with the most is never below the screen as they open; those as busy in the order given.
     */
    fun order(busy: List<Int>): List<Int> = busy.indices.sortedByDescending { busy[it] }

    /** Which of a lane's marks at [times], oldest first, lie from [from] to [to], by index: e.g. those in view. */
    fun within(
        times: List<Long>,
        from: Long,
        to: Long,
    ): IntRange {
        fun first(t: Long): Int { // the first index at [t] or later
            var lo = 0
            var hi = times.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (times[mid] < t) lo = mid + 1 else hi = mid
            }
            return lo
        }
        return if (to < from) 0 until 0 else first(from) until first(to + 1)
    }

    /**
     * How many changes a lane's marks at [times], oldest first, each standing for [changes] of them, '×3' or an hour's
     * files, hold from [from] to [to]: e.g. a folded lane's in view.
     */
    fun count(
        times: List<Long>,
        changes: List<Int>,
        from: Long,
        to: Long,
    ): Int {
        require(times.size == changes.size) { "changes for each mark" }
        return within(times, from, to).sumOf { changes[it] }
    }

    /**
     * The member a count mark shows, of its [members], oldest first: its newest item that was not [removed], so a count
     * of new arrivals never reads as a removal; where every one was, its newest. An hour's [files] changes only where it
     * holds no item.
     */
    fun face(
        members: List<Int>,
        removed: (Int) -> Boolean,
        files: (Int) -> Boolean,
    ): Int {
        require(members.isNotEmpty()) { "a member at least" }
        val items = members.filterNot(files).ifEmpty { members }
        return items.lastOrNull { !removed(it) } ?: items.last()
    }

    /**
     * [timeline]'s marks of the [window] before [now], oldest first, as [TimelineHours.of] makes its entries: an item's
     * changes in an hour with nothing else of it between are one, and an hour's files' changes are one, at their newest.
     * A [carrier]'s changes are left out: a fire request's or an answer's point, or a card a family plugin hides.
     */
    fun feed(
        timeline: FeedTimeline,
        clock: LocalClock,
        now: Long,
        window: Long = TimelineHours.WINDOW_MS,
        carrier: (String) -> Boolean = { false },
    ): List<FeedMark> =
        TimelineHours
            .of(timeline, clock, now, window)
            .flatMap { hour ->
                hour.entries.filterNot { carrier(it.row.change.uid) }.map { FeedMark(it.row.serverTime, it) } +
                    listOfNotNull(hour.files.firstOrNull()?.let { FeedMark(it, null, hour.files.size) })
            }.sortedBy { it.at }

    /** What came directly in the [window] before [now], as the seen [log] holds it, oldest first. */
    fun direct(
        log: SeenLog,
        now: Long,
        window: Long = TimelineHours.WINDOW_MS,
    ): List<SeenEntry> = log.entries.filter { it.at >= now - window }

    /**
     * Each lane's newest change as my [feeds] stand, then Direct's from the seen [log]: a sheet built on them sees a new
     * change arrive where the list differs from the one it kept. A feed's counts only from the time [froms] holds for
     * its guid: how far back its timeline reached as the sheet was built. So an older read, whose changes lie before it,
     * is none.
     */
    fun newest(
        feeds: List<FeedState>,
        froms: Map<String, Long?>,
        log: SeenLog,
    ): List<Long?> = feeds.map { f -> f.timeline?.newest(froms[f.feed.guid] ?: Long.MIN_VALUE) } + log.entries.maxOfOrNull { it.at }

    /**
     * The spans of the [window] before [now] in which the seen [log] knows nothing that came, oldest first: before it
     * began to watch, and its gaps, from their start or the window's. Gaps less than [join] apart with nothing seen
     * between them are one span, of the later's kind; then a gap shorter than [min] is left off.
     */
    fun unseen(
        log: SeenLog,
        now: Long,
        min: Long = 0,
        join: Long = 0,
        window: Long = TimelineHours.WINDOW_MS,
    ): List<Unseen> {
        val from = now - window
        val before = listOfNotNull(Unseen(from, log.since).takeIf { log.since > from })
        val joined = ArrayList<Unseen>()
        for (g in log.gaps.filter { it.to > from }.sortedBy { it.from }) {
            val last = joined.lastOrNull()
            val between = last != null && log.entries.any { it.at >= last.to && it.at <= g.from }
            if (last != null && g.from - last.to < join && !between) {
                joined[joined.size - 1] = Unseen(last.from, g.to, g.kind)
            } else {
                joined.add(Unseen(maxOf(g.from, from), g.to, g.kind))
            }
        }
        return (before + joined.filter { it.to - it.from >= min }).sortedBy { it.from }
    }
}
