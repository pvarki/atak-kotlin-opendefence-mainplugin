package fi.opendefence.atak.main.inbox

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import fi.opendefence.atak.main.core.inbox.Showing
import fi.opendefence.atak.main.core.inbox.Slot
import fi.opendefence.atak.main.core.inbox.StripTick
import fi.opendefence.atak.main.core.inbox.TimelineAxis
import fi.opendefence.atak.main.core.inbox.TimelineLanes
import fi.opendefence.atak.main.core.inbox.Words
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * A lane of the Timelines axis, drawn for what of it is in [port]: a hairline above it but for the first ([ruled]), its
 * line pinned to the view's edges: a chevron that shows whether it is [folded], its name, its unread dot and its
 * status, and a small ⓘ at the right end; then its marks in the rows it keeps as the lanes move. Folded, it is that
 * line alone, with how many changes are in view and a strip of small ticks along the axis where its changes are, those
 * unread in accent, hatched before what is known of it ([Lane.known]), which its line names where no change of it is in
 * view; so is a lane with no change, without a chevron, since it has nothing to fold, but one that [Lane.readsBack],
 * which unfolds to read further back, and one this phone keeps unfolded, which folds. Every mark is the same pill: the
 * item's symbol at its time, then its name, cut to the room it has, or its name before the symbol where there is room
 * only there; or the symbol alone. Under the name, very small and grey, who added the item, cut to the same room, or
 * left off where so little would fit. What became of the item shows on the symbol's corner, with or without words: a
 * new one's small accent dot, a removed one's grey '−', its symbol and words muted, the words struck through; '+' only
 * ever means more. A count mark is the same pill: the symbol and name of its face, its newest item not removed, the
 * name cut or left off as room allows, who added it under the name, and always '+4' for the others; no sign of a
 * removal, which its list shows; muted and struck through only where all were removed. An hour's files' changes are a
 * small muted chip, merged or not. A mark the view's edge would cut shows as its least, its symbol and a count mark's
 * '+4', or not at all, so a bare symbol is only ever a single change. Each day change the axis names is dashed while
 * the axis shows hours, and now is a thin accent line.
 *
 * A tap on a mark that opens something, on a count mark, which [group]s its marks, on its line, which [fold]s or
 * unfolds it, or on its ⓘ, its info, sets [take] and clicks, so the tap is guarded as any ODMain control's; what is
 * under the finger shows pressed. Each target is a gloved finger wide: a mark's, wider than a symbol alone, split
 * midway to a neighbour; the ⓘ's a gloved finger square where no mark is; a folded line's all of it. TalkBack reads the
 * lane's line, each mark in view and the ⓘ, once each, as one of its own, and opens each as a tap does. Its line, its ⓘ
 * and its hatch follow the lane as it stands ([restate]); its marks and rows stay as built.
 */
@SuppressLint("ViewConstructor") // the chart builds it with its shared ink; never inflated from XML
internal class LaneView(
    context: Context,
    private val ink: Ink,
    private val port: Port,
    private val words: ChartWords,
    lane: Lane,
    private val ruled: Boolean,
    folded: Boolean,
    private val fold: () -> Unit,
    private val group: (List<LaneMark>) -> Unit,
) : View(context) {
    private var lane = lane // as it stands: its line, its ⓘ and its hatch
    private val marks = lane.marks // as built

    // Whether it folds: a lane with changes, one that may read older ones, or one this phone keeps unfolded.
    private val foldable = marks.isNotEmpty() || lane.readsBack || !folded

    /** Whether it is folded, one line with its strip: its marks are not shown, so not read. */
    val closed = folded && foldable
    private val times = marks.map(LaneMark::at)
    private var strip = emptyList<StripTick>()
    private var lineRight = 0f // where its line's words end, as last drawn
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val rect = RectF()
    private val path = Path()
    private val access = Access()
    private var axis: TimelineAxis? = null
    private var xs = emptyList<Float>()
    private var measured: List<Words>? = null // each mark's words, measured once: a zoom moves them, never changes them
    private var slots = emptyList<Slot>()
    private var shown = 0 // its rows of marks, as many as it keeps; none, a thin line
    private var downX = 0f
    private var downY = 0f
    private var pressed: Any? = null // a Slot or a Part
    private var pending: (() -> Unit)? = null

    /** The rows its marks would take with no cap; 0 when it has none. */
    var need = 0
        private set

    /** Its height but for its rows of marks. */
    val fixed: Float get() = if (marks.isEmpty() || closed) ink.thin else ink.top + ink.header + ink.foot

    init {
        marks.filter { it.became == Became.REMOVED }.forEach { it.icon?.mutate()?.alpha = Ink.MUTED_SYMBOL }
    }

    // Each mark's words, measured the first time they are placed.
    private fun words(): List<Words> = measured ?: marks.map(ink::words).also { measured = it }

    // Whether [members] are all hours' files' changes, so their mark is a files' chip, not a pill.
    private fun allFiles(members: List<Int>): Boolean = members.all { marks[it].became == Became.FILES }

    /** Its marks' places on [axis], and the rows they would take. */
    fun set(axis: TimelineAxis) {
        this.axis = axis
        xs = marks.map { axis.x(it.at) }
        if (closed) {
            val quiet = marks.map { it.became == Became.REMOVED || it.became == Became.FILES }
            strip = TimelineAxis.strip(xs, marks.map(LaneMark::unread), quiet, ink.stripTick, ink.stripGap)
            need = 0
            requestLayout()
            return
        }
        need = if (xs.isEmpty()) 0 else place(Int.MAX_VALUE).maxOf { it.row } + 1
        slots = emptyList()
        requestLayout()
    }

    /**
     * Its marks in [rows] rows, its height, which it keeps as the lanes scroll and zoom, so nothing under it moves:
     * they give up words, then merge, to fit; with none, a thin line.
     */
    fun arrange(rows: Int) {
        val keep = if (xs.isEmpty() || closed) 0 else maxOf(1, rows)
        slots = if (keep == 0) emptyList() else place(keep)
        if (keep != shown) {
            shown = keep
            requestLayout()
        }
        invalidate()
    }

    /** Where its newest focused mark's time is, if it has one. */
    fun focusedX(): Float? =
        marks
            .indexOfLast { it.focused }
            .takeIf { it >= 0 }
            ?.let { xs.getOrNull(it) }

    /** What the last tap opens, once: the lane's ⓘ for a tap from TalkBack on the lane itself. */
    fun take(): () -> Unit = (pending ?: lane.info).also { pending = null }

    /** The lane's key: a feed's guid or Direct's. */
    val key: String get() = lane.key

    /**
     * Its line, its ⓘ and its hatch as [next], the same lane as it stands now, says them, drawn again in place: its
     * marks and rows stay as built, so nothing under a finger moves.
     */
    fun restate(next: Lane) {
        lane = next
        invalidate()
    }

    private fun place(maxRows: Int): List<Slot> {
        val axis = axis ?: return emptyList()
        return TimelineAxis.place(xs, words(), ink.symbol, axis.x(axis.now) - ink.rule, ink.space, maxRows, ::counted)
    }

    // A count mark's words: '5 files' for files' changes alone, else its face's name and '+4'.
    private fun counted(members: List<Int>): Words =
        if (allFiles(members)) {
            ink.filesCount(filesWords(members))
        } else {
            marks[face(members)].let { ink.count(it.name, countWords(members), it.by) }
        }

    // A count mark's words: '+4' for the others than its face.
    private fun countWords(members: List<Int>): String = "+${members.size - 1}"

    // A files' count mark's words: '5 files', all of them.
    private fun filesWords(members: List<Int>): String = words.files(members.sumOf { marks[it].count })

    // The member a count mark shows: its newest item not removed, else its newest; files' changes only where it has none.
    private fun face(members: List<Int>): Int =
        TimelineLanes.face(members, { marks[it].became == Became.REMOVED }, { marks[it].became == Became.FILES })

    override fun onMeasure(
        widthSpec: Int,
        heightSpec: Int,
    ) {
        val h = if (shown == 0) ink.thin else ink.top + ink.header + shown * ink.pitch + ink.foot
        setMeasuredDimension(ceil(axis?.width ?: 0f).toInt(), ceil(h).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val axis = axis ?: return
        val h = height.toFloat()
        if (ruled) canvas.drawLine(port.left, ink.rule / 2, port.right, ink.rule / 2, ink.line)
        val tails = tails()
        val tail = tail(tails)
        if (closed) strip(canvas, axis, tail == tails.lastOrNull())
        header(canvas, tail)
        if (shown == 0) return
        val body = ink.top + ink.header
        path.rewind()
        for (m in port.dashes) {
            path.moveTo(m, body)
            path.lineTo(m, h)
        }
        canvas.drawPath(path, ink.dash)
        val nowX = axis.x(axis.now)
        canvas.drawLine(nowX, body, nowX, h, ink.nowLine)
        for (s in slots) slot(canvas, s, s === pressed)
    }

    // The lane's line, pinned to the view's edges and cut to fit them: its chevron, name, dot and [tail], its words
    // after them; its ⓘ at the right end.
    private fun header(
        canvas: Canvas,
        tail: String?,
    ) {
        val middle = middle()
        val baseline = middle - (ink.lane.ascent() + ink.lane.descent()) / 2
        var x = port.left + ink.inset
        if (foldable) chevron(canvas, x, middle)
        x += ink.chevron + ink.chevronGap
        val end = port.right - ink.target // the ⓘ's
        val room = end - x
        val dot = if (lane.unread) " $UNREAD_DOT" else ""
        val after = ink.dot.measureText(dot) + (tail?.let { ink.status.measureText(it) } ?: 0f)
        val name = ink.fit(lane.name, ink.lane, maxOf(room / 2, room - after))
        canvas.drawText(name, x, baseline, ink.lane)
        x += ink.lane.measureText(name)
        if (dot.isNotEmpty()) {
            canvas.drawText(dot, x, baseline, ink.dot)
            x += ink.dot.measureText(dot)
        }
        tail?.let {
            val fitted = ink.fit(it, ink.status, end - x)
            canvas.drawText(fitted, x, baseline, ink.status)
            x += ink.status.measureText(fitted)
        }
        lineRight = x
        info(canvas, middle)
        if (pressed === Part.LINE) {
            line(rect)
            canvas.drawRoundRect(rect, ink.radius, ink.radius, ink.press)
        }
    }

    // The words after its name and dot, the fullest first: its status, then its brief status; folded, each after how
    // many changes are in view, but one that says just that, 'No changes', the brief one after their number alone too,
    // '7 · Older not shown', and last how many alone, which it always keeps, as a folded line always reads. With no
    // change in view and some of it hatched, what it does not know takes the place of 'No changes': after its status,
    // 'Offline · Not loaded yet', then its status alone; or its brief status, which says it, 'Older not shown'.
    private fun tails(): List<String> {
        val statuses = listOfNotNull(lane.status, lane.brief).distinct()
        if (!closed) return statuses.map { "$LANE_SEPARATOR$it" }
        val n = changes()
        val count = words.changes(n)
        lane.unknown?.takeIf { n == 0 && hatched() }?.let { unknown ->
            val said = statuses.filter { it != count }
            val tails = if (unknown in said) said else said.map { "$it$LANE_SEPARATOR$unknown" } + said.ifEmpty { listOf(unknown) }
            return tails.map { "$LANE_SEPARATOR$it" }
        }
        val tight = lane.brief?.takeIf { n > 0 }?.let { "$n$LANE_SEPARATOR$it" }
        val more = statuses.filter { it != count }.map { "$count$LANE_SEPARATOR$it" }
        return (more + listOfNotNull(tight) + count).map { "$LANE_SEPARATOR$it" }
    }

    // Of [tails], the first that fits whole on the line after its name and dot, else the last, cut to fit.
    private fun tail(tails: List<String>): String? {
        val dot = if (lane.unread) " $UNREAD_DOT" else ""
        val room = port.width - ink.inset - ink.chevron - ink.chevronGap - ink.target
        val before = ink.lane.measureText(lane.name) + ink.dot.measureText(dot)
        return tails.firstOrNull { before + ink.status.measureText(it) <= room } ?: tails.lastOrNull()
    }

    // How many of its changes are in view, a mark changed 3 times as 3.
    private fun changes(): Int = inView().sumOf { marks[it].count }

    // Whether some of what is in view lies before what is known of it, on the axis.
    private fun hatched(): Boolean {
        val axis = axis ?: return false
        val known = lane.known?.takeIf { it > axis.from } ?: return false
        return axis.time(port.left) < known
    }

    // Its marks in view, by index.
    private fun inView(): IntRange = axis?.let { TimelineLanes.within(times, it.time(port.left), it.time(port.right)) } ?: (0 until 0)

    // The middle of its line's words: on a folded line above its strip, on a line alone in its middle, else in its
    // header.
    private fun middle(): Float =
        when {
            closed -> ink.foldMiddle
            shown == 0 -> height / 2f
            else -> ink.top + ink.header / 2
        }

    // Its chevron at [left], centred on [middle]: pointing right while folded, down while unfolded.
    private fun chevron(
        canvas: Canvas,
        left: Float,
        middle: Float,
    ) {
        val a = ink.chevron / 2
        val cx = left + a
        path.rewind()
        if (closed) {
            path.moveTo(cx - a / 2, middle - a)
            path.lineTo(cx + a / 2, middle)
            path.lineTo(cx - a / 2, middle + a)
        } else {
            path.moveTo(cx - a, middle - a / 2)
            path.lineTo(cx, middle + a / 2)
            path.lineTo(cx + a, middle - a / 2)
        }
        canvas.drawPath(path, ink.chevronInk)
    }

    // Its ⓘ, centred in its target at the line's right end on [middle]; pressed while the finger is on it.
    private fun info(
        canvas: Canvas,
        middle: Float,
    ) {
        val cx = port.right - ink.target / 2
        if (pressed === Part.INFO) canvas.drawCircle(cx, middle, minOf(ink.target / 2 - ink.inset, middle), ink.press)
        canvas.drawCircle(cx, middle, ink.info, ink.infoRing)
        val stem = ink.info * INFO_STEM
        canvas.drawLine(cx, middle - stem / 3, cx, middle + stem, ink.infoInk)
        canvas.drawCircle(cx, middle - stem, ink.infoDot, ink.infoFill)
    }

    // A folded lane's strip under its line: a tick at each change, those that crowd one, unread in accent, removals and
    // files' changes muted; now in accent across it. The axis alone marks the day changes, so no tick reads as one.
    // Before what is known of it, the strip is hatched, as time no change is known of, with its brief status there where
    // the line has no room for it, [alone].
    private fun strip(
        canvas: Canvas,
        axis: TimelineAxis,
        alone: Boolean,
    ) {
        val top = ink.stripTop
        val bottom = top + ink.stripHeight
        lane.known?.let { unknown(canvas, axis.x(axis.from), axis.x(it), top - ink.stripReach, bottom + ink.stripReach, alone) }
        val nowX = axis.x(axis.now)
        canvas.drawLine(nowX, top - ink.stripReach, nowX, bottom + ink.stripReach, ink.nowLine)
        for (t in strip) {
            if (t.right < port.left || t.left > port.right) continue
            rect.set(t.left, top, t.right, bottom)
            val paint =
                when {
                    t.unread -> ink.tickUnread
                    t.quiet -> ink.tickQuiet
                    else -> ink.tickRead
                }
            canvas.drawRoundRect(rect, ink.stripTick / 2, ink.stripTick / 2, paint)
        }
    }

    // Time no change is known of, from [left] to [right] of the axis, between [top] and [bottom]: hatched, clear of a
    // tick at [right], with the lane's brief status at its right end where [words] asks and it fits in view.
    private fun unknown(
        canvas: Canvas,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        words: Boolean,
    ) {
        val from = maxOf(left, port.left)
        val to = minOf(right - ink.stripTick - ink.stripGap, port.right)
        if (to <= from) return
        var hatched = to
        lane.brief?.takeIf { words }?.let { brief ->
            val at = to - ink.gap - ink.files.measureText(brief)
            if (at - ink.gap < from) return@let
            val baseline = (top + bottom) / 2 - (ink.files.ascent() + ink.files.descent()) / 2
            canvas.drawText(brief, at, baseline, ink.files)
            hatched = at - ink.gap
        }
        // Lines at 45 degrees on a grid of the axis, so they stay put as the lanes scroll.
        val h = bottom - top
        var x = ((from - h) / ink.hatch).toInt() * ink.hatch
        while (x < hatched) {
            val sx = maxOf(x, from)
            val ex = minOf(x + h, hatched)
            if (ex > sx) canvas.drawLine(sx, bottom - (sx - x), ex, bottom - (ex - x), ink.hatchInk)
            x += ink.hatch
        }
    }

    // Where the line's fold target is, into [into]: folded, all of the line but the ⓘ; else its words, a gloved
    // finger's height from the lane's top, a gloved finger wide at least.
    private fun line(into: RectF) {
        val right = if (closed) port.right - ink.target else maxOf(port.left + ink.target, lineRight + ink.inset)
        into.set(port.left, 0f, minOf(right, port.right - ink.target), nameBottom())
    }

    // Where the ⓘ's target is, into [into]: a gloved finger square at the line's right end.
    private fun infoBox(into: RectF) {
        into.set(port.right - ink.target, 0f, port.right, minOf(ink.target, height.toFloat()))
    }

    // Where the line's targets end: a gloved finger's height from the lane's top, or the whole of a thin lane.
    private fun nameBottom(): Float = if (shown == 0) height.toFloat() else minOf(ink.thin, height.toFloat())

    // A row's top, 0 the lowest row.
    private fun rowTop(row: Int): Float = height - ink.foot - (row + 1) * ink.pitch

    // How much of [s] is in view.
    private fun showing(s: Slot): Showing =
        s.least(ink.symbol).let { (l, r) -> TimelineAxis.showing(s.left, s.right, l, r, port.left, port.right) }

    // Where [s] is drawn, as much of it as is in view, and its row, into [into]; false when none of it is.
    private fun box(
        s: Slot,
        into: RectF,
    ): Boolean {
        val showing = showing(s)
        if (showing == Showing.NONE || s.row >= shown) return false
        val top = rowTop(s.row)
        val (l, r) = if (showing == Showing.WHOLE) s.left to s.right else s.least(ink.symbol)
        into.set(l, top, r, top + ink.pitch)
        return true
    }

    // Slot [s]: one pill, whole or its least as the view's edges allow, or a files' chip.
    private fun slot(
        canvas: Canvas,
        s: Slot,
        pressed: Boolean,
    ) {
        if (!box(s, rect)) return
        val middle = rect.centerY()
        val left = rect.left
        val right = rect.right
        val tail = right - left - ink.symbol // its words' reach, all of them or its least
        val start = if (s.before) left + ink.end else s.at + ink.symbol - ink.start + ink.gap
        val members = s.members.map { marks[it] }
        if (allFiles(s.members)) {
            val text = if (s.merged) filesWords(s.members) else members.single().name
            return files(canvas, s, text.takeIf { tail > 0f }, start, left, right, middle, pressed)
        }
        val m = marks[face(s.members)]
        rect.set(left, middle - ink.pill / 2, right, middle + ink.pill / 2)
        val fill =
            when {
                members.any { it.focused } -> ink.focus
                m.became == Became.REMOVED -> ink.faint
                else -> ink.fill
            }
        canvas.drawRoundRect(rect, ink.radius, ink.radius, fill)
        symbol(canvas, m.icon, s.at + ink.start, middle)
        if (!s.merged || m.became != Became.REMOVED) became(canvas, m.became, s.at, middle, fill)
        if (tail > 0f) {
            val room = ink.room(tail)
            if (s.merged) count(canvas, s, m, start, room, middle) else words(canvas, m, start, room, middle)
        }
        rect.set(left, middle - ink.pill / 2, right, middle + ink.pill / 2)
        if (members.any { it.unread }) canvas.drawRoundRect(rect, ink.radius, ink.radius, ink.outline)
        if (pressed) canvas.drawRoundRect(rect, ink.radius, ink.radius, ink.press)
    }

    // A mark's words from [start], in [room]: its name, ' ×3' after one changed three times, its name cut to keep that
    // where it has no room for all of it, and who added it under them. A removed one's name muted and struck through.
    private fun words(
        canvas: Canvas,
        m: LaneMark,
        start: Float,
        room: Float,
        middle: Float,
    ) {
        val (mid, baseline) = nameLine(canvas, m.by, start, room, middle)
        val removed = m.became == Became.REMOVED
        val times = if (m.count > 1 && m.became == Became.CHANGED) Ink.times(m.count) else ""
        val name = ink.fit(m.name, ink.name, room + ROUNDING - ink.times.measureText(times))
        canvas.drawText(name, start, baseline, if (removed) ink.gone else ink.name)
        val w = ink.name.measureText(name)
        if (removed) canvas.drawLine(start, mid, start + w, mid, ink.strike)
        if (times.isNotEmpty()) canvas.drawText(times, start + w, baseline, ink.times)
    }

    // Where a pill's name goes, its middle and baseline, from [start] in [room] about the pill's [middle]: in the
    // middle, or, where who added its item, [by], fits under it, above that, which is drawn here.
    private fun nameLine(
        canvas: Canvas,
        by: String?,
        start: Float,
        room: Float,
        middle: Float,
    ): Pair<Float, Float> {
        val shown = ink.byLine(by, room + ROUNDING) ?: return middle to middle - (ink.name.ascent() + ink.name.descent()) / 2
        val top = middle - ink.lines / 2
        val nameBottom = top + ink.name.descent() - ink.name.ascent()
        canvas.drawText(shown, start, nameBottom - ink.tuck - ink.by.ascent(), ink.by)
        return (top + nameBottom) / 2 to top - ink.name.ascent()
    }

    // A count mark's words from [start], in [room]: the name of [m], its face, as a mark's, cut to fit, then ' +4',
    // muted, and who added it under them; where not even a cut name fits, '+4' alone.
    private fun count(
        canvas: Canvas,
        s: Slot,
        m: LaneMark,
        start: Float,
        room: Float,
        middle: Float,
    ) {
        val plus = countWords(s.members)
        val name = ink.countName(m.name, plus, room + ROUNDING)
        if (name == null) {
            canvas.drawText(plus, start, middle - (ink.name.ascent() + ink.name.descent()) / 2, ink.name)
            return
        }
        val (mid, baseline) = nameLine(canvas, m.by, start, room, middle)
        val removed = m.became == Became.REMOVED
        val w = ink.name.measureText(name)
        canvas.drawText(name, start, baseline, if (removed) ink.gone else ink.name)
        if (removed) canvas.drawLine(start, mid, start + w, mid, ink.strike)
        canvas.drawText(" $plus", start + w, baseline, ink.times)
    }

    // What became of an item, on the corner of its symbol from [at], ringed in the pill's [fill]: a new one's small
    // accent dot, a removed one's grey disc with a white '−'; nothing for a change. '+' only ever means more.
    private fun became(
        canvas: Canvas,
        became: Became,
        at: Float,
        middle: Float,
        fill: Paint,
    ) {
        if (became != Became.NEW && became != Became.REMOVED) return
        val x = at + ink.start + ink.icon - ink.disc / 2
        val y = middle + ink.icon / 2 - ink.disc / 2
        val r = if (became == Became.NEW) ink.fresh else ink.disc
        canvas.drawCircle(x, y, r + ink.ring, if (fill === ink.focus) ink.fill else fill)
        if (became == Became.NEW) {
            canvas.drawCircle(x, y, r, ink.added)
            return
        }
        canvas.drawCircle(x, y, r, ink.removed)
        val arm = r * SIGN_ARM
        canvas.drawLine(x - arm, y, x + arm, y, ink.sign)
    }

    // An hour's files' changes, or a count of them: a small muted chip, a page at its time, and [text], '3 files', if
    // given, from [start]; never filled, unread or new.
    private fun files(
        canvas: Canvas,
        s: Slot,
        text: String?,
        start: Float,
        left: Float,
        right: Float,
        middle: Float,
        pressed: Boolean,
    ) {
        rect.set(left, middle - ink.chip / 2, right, middle + ink.chip / 2)
        canvas.drawRoundRect(rect, ink.chip / 2, ink.chip / 2, ink.chipEdge)
        if (pressed) canvas.drawRoundRect(rect, ink.chip / 2, ink.chip / 2, ink.press)
        ink.page(path, s.at + ink.anchor, middle)
        canvas.drawPath(path, ink.glyph)
        if (text == null) return
        val baseline = middle - (ink.files.ascent() + ink.files.descent()) / 2
        canvas.drawText(text, start, baseline, ink.files)
    }

    // A mark's symbol, fitted in its square at [left], centred on [middle]; with none, a small dot where its time is.
    private fun symbol(
        canvas: Canvas,
        icon: Drawable?,
        left: Float,
        middle: Float,
    ) {
        if (icon == null) {
            canvas.drawCircle(left + ink.icon / 2, middle, ink.dp(DOT_DP) / 2, ink.hollow)
            return
        }
        val iw = icon.intrinsicWidth.takeIf { it > 0 }?.toFloat() ?: ink.icon
        val ih = icon.intrinsicHeight.takeIf { it > 0 }?.toFloat() ?: ink.icon
        val scale = minOf(ink.icon / iw, ink.icon / ih)
        val cx = left + ink.icon / 2
        val hw = iw * scale / 2
        val hh = ih * scale / 2
        icon.setBounds((cx - hw).roundToInt(), (middle - hh).roundToInt(), (cx + hw).roundToInt(), (middle + hh).roundToInt())
        icon.draw(canvas)
    }

    // Where a tap takes each slot in view: its box widened to a gloved finger's width, but never past the middle to a
    // neighbour in its row.
    private fun targets(): Map<Slot, RectF> {
        val out = LinkedHashMap<Slot, RectF>()
        for (row in slots.groupBy { it.row }.values) {
            val shown = row.mapNotNull { s -> RectF().takeIf { box(s, it) }?.let { s to it } }.sortedBy { it.second.left }
            val spans = TimelineAxis.targets(shown.map { it.second.left to it.second.right }, ink.target)
            for ((p, span) in shown.zip(spans)) out[p.first] = RectF(span.first, p.second.top, span.second, p.second.bottom)
        }
        return out
    }

    // What lies under ([x], [y]) that a tap opens: a mark that opens something or a count mark, nothing on a mark that
    // opens nothing; else the ⓘ; else the line, where the lane folds.
    private fun hit(
        x: Float,
        y: Float,
    ): Any? {
        targets().entries.firstOrNull { it.value.contains(x, y) }?.let { return it.key.takeIf(::opens) }
        infoBox(rect)
        if (rect.contains(x, y)) return Part.INFO
        line(rect)
        return Part.LINE.takeIf { foldable && rect.contains(x, y) }
    }

    private fun opens(s: Slot): Boolean = s.merged || marks[s.newest].tap != null

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                pressed = hit(event.x, event.y)
                invalidate()
            }

            MotionEvent.ACTION_MOVE -> {
                if (pressed != null && (abs(event.x - downX) > slop || abs(event.y - downY) > slop)) release()
            }

            MotionEvent.ACTION_UP -> {
                val was = pressed
                release()
                if (was != null && hit(event.x, event.y) === was) {
                    pending = action(was)
                    performClick()
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                release()
            }
        }
        return true
    }

    // What a tap on [target] opens.
    private fun action(target: Any): () -> Unit {
        if (target === Part.LINE) return fold
        if (target !is Slot) return lane.info
        if (target.merged) return { group(target.members.map { marks[it] }) }
        return marks[target.newest].tap ?: lane.info
    }

    override fun performClick(): Boolean = super.performClick()

    private fun release() {
        pressed = null
        invalidate()
    }

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = access

    // Explore by touch: the virtual view under the finger, the lane's name or a mark, is entered and left.
    override fun dispatchHoverEvent(event: MotionEvent): Boolean {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        if (manager?.isEnabled != true || !manager.isTouchExplorationEnabled) return super.dispatchHoverEvent(event)
        val id = if (event.actionMasked == MotionEvent.ACTION_HOVER_EXIT) NONE else access.at(event.x, event.y)
        access.hover(id)
        return id != NONE || super.dispatchHoverEvent(event)
    }

    /**
     * The lane's line, its marks in view and its ⓘ as virtual views for TalkBack, by id: [LINE_ID] the line, each slot
     * its index and one, [INFO_ID] the ⓘ; each read as its words and opened as its tap.
     */
    private inner class Access : AccessibilityNodeProvider() {
        private var focused = NONE
        private var hovered = NONE
        private val screen = IntArray(2)
        private val bounds = RectF()
        private val visible = Rect()

        // The virtual view at ([x], [y]), a mark that opens nothing too, else none.
        fun at(
            x: Float,
            y: Float,
        ): Int {
            targets().entries.firstOrNull { it.value.contains(x, y) }?.let { return slots.indexOf(it.key) + 1 }
            infoBox(bounds)
            if (bounds.contains(x, y)) return INFO_ID
            line(bounds)
            return if (bounds.contains(x, y)) LINE_ID else NONE
        }

        fun hover(id: Int) {
            if (id == hovered) return
            if (hovered != NONE) send(hovered, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT)
            hovered = id
            if (id != NONE) send(id, AccessibilityEvent.TYPE_VIEW_HOVER_ENTER)
        }

        // The node info objects' own factories are kept for API 21 to 29, where the constructors are missing.
        @Suppress("DEPRECATION")
        override fun createAccessibilityNodeInfo(id: Int): AccessibilityNodeInfo? {
            if (id == HOST_VIEW_ID) {
                val info = AccessibilityNodeInfo.obtain(this@LaneView)
                onInitializeAccessibilityNodeInfo(info)
                // Only a holder of its name and marks, read one by one: never itself, so none is read twice.
                info.isClickable = false
                info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
                info.addChild(this@LaneView, LINE_ID)
                val shown = targets()
                slots.forEachIndexed { k, s -> if (s in shown) info.addChild(this@LaneView, k + 1) }
                info.addChild(this@LaneView, INFO_ID)
                return info
            }
            val target = target(id) ?: return null
            if (!bounds(target, bounds)) return null
            val info = AccessibilityNodeInfo.obtain()
            info.setSource(this@LaneView, id)
            info.setParent(this@LaneView)
            info.packageName = context.packageName
            info.className = BUTTON
            info.contentDescription = describe(target)
            getLocationOnScreen(screen)
            visible.set(
                screen[0] + bounds.left.roundToInt(),
                screen[1] + bounds.top.roundToInt(),
                screen[0] + bounds.right.roundToInt(),
                screen[1] + bounds.bottom.roundToInt(),
            )
            info.setBoundsInScreen(visible)
            info.isVisibleToUser = true
            info.isEnabled = true
            info.isFocusable = true
            val clicks = target !== Part.LINE || foldable
            info.isClickable = clicks
            if (clicks) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
            info.isAccessibilityFocused = focused == id
            info.addAction(
                if (focused == id) {
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_ACCESSIBILITY_FOCUS
                } else {
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS
                },
            )
            return info
        }

        override fun performAction(
            id: Int,
            action: Int,
            arguments: Bundle?,
        ): Boolean {
            if (id == HOST_VIEW_ID) return performAccessibilityAction(action, arguments)
            val target = target(id) ?: return false
            when (action) {
                AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> {
                    if (focused == id) return false
                    focused = id
                    send(id, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
                }

                AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS -> {
                    if (focused != id) return false
                    focused = NONE
                    send(id, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
                }

                AccessibilityNodeInfo.ACTION_CLICK -> {
                    if (target === Part.LINE && !foldable) return false
                    pending = action(target)
                    performClick()
                    send(id, AccessibilityEvent.TYPE_VIEW_CLICKED)
                }

                else -> {
                    return false
                }
            }
            return true
        }

        // The lane's line, its ⓘ or a slot, by id.
        private fun target(id: Int): Any? =
            when (id) {
                LINE_ID -> Part.LINE
                INFO_ID -> Part.INFO
                else -> slots.getOrNull(id - 1)
            }

        // Where a tap takes [target], into [into]; false when it is not in view.
        private fun bounds(
            target: Any,
            into: RectF,
        ): Boolean {
            if (target is Slot) return targets()[target]?.let { into.set(it) } != null
            if (target === Part.INFO) infoBox(into) else line(into)
            return true
        }

        private fun describe(target: Any): String {
            if (target === Part.INFO) return words.info(lane)
            if (target !is Slot) {
                val shown = inView().map { marks[it] }
                val unknown = lane.unknown?.takeIf { closed && shown.isEmpty() && hatched() }
                return words.line(lane, shown, closed.takeIf { foldable }, unknown)
            }
            val members = target.members.map { marks[it] }
            return if (target.merged) words.group(members) else words.mark(members.single())
        }

        // Tells TalkBack of [type] on the virtual view [id].
        @Suppress("DEPRECATION") // AccessibilityEvent's constructor is missing below API 30
        private fun send(
            id: Int,
            type: Int,
        ) {
            val target = target(id) ?: return
            val event = AccessibilityEvent.obtain(type)
            event.packageName = context.packageName
            event.className = BUTTON
            event.setSource(this@LaneView, id)
            event.contentDescription = describe(target)
            parent?.requestSendAccessibilityEvent(this@LaneView, event)
        }
    }

    private companion object {
        const val LINE_ID = 0
        const val INFO_ID = Int.MAX_VALUE // after every slot's
        const val NONE = Int.MIN_VALUE
        const val BUTTON = "android.widget.Button"
        const val SIGN_ARM = 0.5f // how far a sign's arms reach from its middle, of the disc's radius
        const val DOT_DP = 6f
        const val ROUNDING = 0.5f // a measure's sum a hair over the room it was made for
        const val INFO_STEM = 0.45f // how far the ⓘ's stem and dot reach from its middle, of its radius
        const val LANE_SEPARATOR = "  ·  "
        const val UNREAD_DOT = "●"
    }
}

// What a tap on a lane may land on besides a mark's slot.
private enum class Part {
    /** The lane's line, under a finger. */
    LINE,

    /** Its ⓘ. */
    INFO,
}
