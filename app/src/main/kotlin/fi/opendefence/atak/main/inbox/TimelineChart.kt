package fi.opendefence.atak.main.inbox

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import fi.opendefence.atak.main.core.inbox.AxisDay
import fi.opendefence.atak.main.core.inbox.LocalClock
import fi.opendefence.atak.main.core.inbox.Stillness
import fi.opendefence.atak.main.core.inbox.TimelineAxis
import fi.opendefence.atak.main.marker.Look
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/** What became of an item, as its mark shows it; [FILES] is an hour's files' changes, [LaneMark.count] of them. */
internal enum class Became { NEW, CHANGED, REMOVED, FILES }

/**
 * One mark of a lane, at [at] epoch milliseconds: the item's [icon] and short [name], and what [became] of it, [count]
 * times; [what] says that in words, and [title] is the item's whole name, for the list a count mark opens, which takes
 * its own picture by the item's [uid] and CoT [type]; [by] says who added it, if known. Outlined while [unread], filled
 * in accent when [focused]. A tap is [tap], if any: none for an hour's files' changes. Memory only.
 */
internal class LaneMark(
    val at: Long,
    val icon: Drawable?,
    val name: String,
    val title: String,
    val became: Became,
    val what: String,
    val count: Int = 1,
    val unread: Boolean = false,
    val focused: Boolean = false,
    val tap: (() -> Unit)? = null,
    val uid: String? = null,
    val type: String? = null,
    val by: String? = null,
)

/**
 * A lane, by its [key], a feed's guid or Direct's: its [name] on a thin line above its marks, its dot after it while
 * [unread], and a muted [status] after that, if any, e.g. 'No changes' on a lane with none, which is that line alone,
 * or its [brief] form where the line has no room for it. Its [marks] oldest first; none is known before [known], where
 * its reads have not reached yet, a read's cap left older changes out, or this phone did not watch, which its folded
 * line hatches and says in [unknown] words where it shows no change. One of my feeds' that [readsBack] may read older
 * history than it holds, so it folds and unfolds though it has no change. Its ⓘ is [info], which also says what time it
 * knows nothing of; [read] runs once the lane has been on screen unfolded.
 */
internal class Lane(
    val key: String,
    val name: String,
    val unread: Boolean,
    val status: String?,
    val marks: List<LaneMark>,
    val read: (() -> Unit)? = null,
    val brief: String? = null,
    val known: Long? = null,
    val unknown: String? = null,
    val readsBack: Boolean = false,
    val info: () -> Unit,
)

/**
 * The words the chart draws: now's, each day's name, Today, Yesterday or its weekday, the weekday too where [day] is
 * asked for it short, a count of files' changes ('5 files') and of a folded lane's changes in view ('12 changes'); and
 * for TalkBack, a lane's line, with its marks in view, folded or not (null where it has nothing to fold), and what its
 * line says it does not know where that takes the place of 'No changes', its ⓘ's, a mark's and a count mark's.
 */
internal class ChartWords(
    val now: String,
    val day: (AxisDay) -> List<String>,
    val files: (Int) -> String,
    val changes: (Int) -> String,
    val line: (Lane, List<LaneMark>, Boolean?, String?) -> String,
    val info: (Lane) -> String,
    val mark: (LaneMark) -> String,
    val group: (List<LaneMark>) -> String,
)

/**
 * [lanes] on one time axis of the [window] before [now]: the axis on top, then each lane, its name on a line above it, or
 * that line alone where [folded], with a strip of ticks where its changes are, and [below] under them; a tap on a
 * lane's line [fold]s or unfolds it; [laidOut] once it first is. The axis and the lanes scroll sideways together, the
 * lanes and [below] down where they do not fit, the axis staying on top. The lanes' width shows [span] milliseconds.
 * Upright ([wide] false) a lane takes 2 rows of marks at most, on its side 3, fewer where 4 unfolded lanes upright, or
 * 3 on its side, with the lines between them, would not fit on screen with the top of the next one peeking, so a lane
 * unfolded among folded lines keeps its rows; marks that do not fit give up their words, then merge into count marks,
 * which open [group]. A lane keeps the rows it is given, or one thin line with no change, as the lanes scroll and zoom,
 * so the lanes and the sheet keep their height and nothing under them moves. Two fingers pinch the span, about the time
 * between them, as − and + halve and double it about the middle, never past the [window]; at now, the lanes stay at
 * now. [zoomed] runs after each zoom, and [viewed] gets where the span in view begins each time the user moves the
 * lanes, a swipe, a pinch or a zoom, never as they are placed. What must lay them out anew waits until they are still
 * ([whenStill]), and their lines change in place ([restate]), so a swipe, a fling or a pinch is never cut short. Drawn,
 * not built of views, so a busy feed costs no more than a quiet one; nothing is ever cut at an edge. Its hours and days
 * are the phone's [clock]'s.
 */
internal class TimelineChart(
    context: Context,
    private val now: Long,
    private val window: Long,
    private val clock: LocalClock,
    private val lanes: List<Lane>,
    below: View,
    private val words: ChartWords,
    private val wide: Boolean,
    span: Long,
    look: Look,
    folded: (Lane) -> Boolean,
    fold: (Lane) -> Unit,
    group: (Lane, List<LaneMark>) -> Unit,
    private val zoomed: () -> Unit,
    private val viewed: (Long) -> Unit,
    private val laidOut: () -> Unit,
) {
    private val ink = Ink(context)
    private val port = Port()
    private val axisView = AxisView(context, ink, port, words)
    private val laneViews =
        lanes.mapIndexed { i, lane ->
            LaneView(context, ink, port, words, lane, i > 0, folded(lane), { fold(lane) }) { group(lane, it) }
        }
    private val lanesScroll = SideScroll(context)
    private val axisScroll = SideScroll(context)
    private val down = DownScroll(context)
    private val seen = BooleanArray(lanes.size)
    private val stillness = Stillness()
    private val settle =
        object : Runnable {
            override fun run() = stillness.settled()
        }

    /** The span the lanes' width shows; what [zoom] changes. */
    var span: Long = span
        private set

    private var axis: TimelineAxis? = null
    private var builtWidth = 0
    private var placedFor = -1
    private var kept: List<Int>? = null // each lane's rows, for the room [keptFor]; a zoom keeps them
    private var keptFor = -1
    private var sideX: Int? = null // where the lanes go sideways at the next layout
    private var first = true // not yet laid out
    private var user = false // the user moved the lanes: a finger on them or the axis, or a zoom; none as they open

    // Where the lanes go once laid out: their right edge at now ([follow]) or at [right]; the time of [anchor] that far
    // in from their left edge, as a zoom left it; down [downY] pixels, or lane [reveal] at the top; lane [focus]'s focused
    // mark in the middle and the lane at the top.
    private var follow = true
    private var right: Long? = null
    private var anchor: Pair<Long, Float>? = null
    private var downY: Int? = null
    private var reveal: Int? = null
    private var focus: Int? = null

    /** The whole of it, for a sheet's body: add it with [listParams], so it takes the height left. */
    val view: LinearLayout = Root(context)

    init {
        for (v in laneViews) look.onTap(v) { v.take()() }
        axisScroll.apply {
            isHorizontalScrollBarEnabled = false
            addView(axisView)
        }
        lanesScroll.apply {
            isHorizontalScrollBarEnabled = false
            addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    laneViews.forEach { addView(it) }
                },
            )
        }
        axisScroll.partner = lanesScroll
        lanesScroll.partner = axisScroll
        down.addView(
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(lanesScroll)
                addView(below)
            },
        )
        val over =
            PinchFrame(context).apply {
                addView(down, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        view.apply {
            orientation = LinearLayout.VERTICAL
            addView(axisScroll)
            addView(over, listParams())
        }
    }

    /** Once laid out: the lanes' right edge at [time], now when null; lane [lane]'s top at the top, else [y] down. */
    fun show(
        time: Long?,
        lane: Int?,
        y: Int?,
    ) {
        follow = time == null
        right = time
        reveal = lane
        downY = y
    }

    /** Once laid out: lane [lane]'s newest focused mark in the middle, and the lane at the top. */
    fun focus(lane: Int) {
        focus = lane
    }

    /** The time at the lanes' right edge as they stand, null at now: e.g. to keep it there as the phone turns. */
    fun rightTime(): Long? = if (follow) null else axis?.time(port.right)

    /** How far down the lanes are scrolled, in pixels. */
    fun down(): Int = down.scrollY

    /** Whether [zoom] would change the span, [inward] or out. */
    fun canZoom(inward: Boolean): Boolean = TimelineAxis.zoom(span, inward, window) != span

    /**
     * Runs [then] once the lanes are still: no finger on them, and no swipe, fling or pinch moved them a moment ago;
     * now where they are. A later one takes its place.
     */
    fun whenStill(then: () -> Unit) = stillness.whenStill(then)

    /** Each lane's line, ⓘ and hatch as [lanes], by key, say them now, drawn again in place: no view laid out anew. */
    fun restate(lanes: List<Lane>) {
        val by = lanes.associateBy { it.key }
        laneViews.forEach { v -> by[v.key]?.let(v::restate) }
    }

    /** The span halved, [inward], or doubled, about the middle of the lanes, or still at now where they were. */
    fun zoom(inward: Boolean) {
        val next = TimelineAxis.zoom(span, inward, window)
        if (next != span) rescale(next, port.width / 2)
    }

    // Two fingers parted by [factor] about [x] pixels in from the lanes' left edge: the span follows, unless too little
    // to lay the lanes out again, which waits for more.
    private fun pinch(
        factor: Float,
        x: Float,
    ): Boolean {
        val next = TimelineAxis.pinch(span, factor, window)
        if (abs(next - span) < span * PINCH_STEP) return false
        rescale(next, x)
        return true
    }

    // The lanes at [next] span, the time [x] pixels in from their left edge kept there, or still at now where they were.
    private fun rescale(
        next: Long,
        x: Float,
    ) {
        anchor = if (follow) null else axis?.let { it.time(port.left + x) to x }
        user = true
        span = next
        axis = null
        view.requestLayout()
        zoomed()
    }

    // The axis and the lanes for a view [width] pixels wide: the span across it after room for the oldest mark's start
    // and now's; the lanes' places, and where they will stand sideways, so each lane is as tall as its marks there.
    private fun build(width: Int) {
        val hourPx = TimelineAxis.hourPx(span, maxOf(1f, width - ink.edge - ink.trail))
        val axis = TimelineAxis(now, clock, hourPx, ink.edge, ink.trail, window)
        this.axis = axis
        builtWidth = width
        placedFor = -1
        axisView.set(axis, TimelineAxis.scale(hourPx, ink.apart, ink.shortApart, ink.minorApart))
        laneViews.forEach { it.set(axis) }
        val x =
            focus?.let { laneViews.getOrNull(it)?.focusedX() }?.let { it - width / 2 }
                ?: anchor?.let { (time, x) -> axis.x(time) - x }
                ?: right?.takeIf { !follow }?.let { axis.x(it) - width }
                ?: (ceil(axis.width) - width) // at now: the axis's whole end, never a fraction short, so its words show
        val left = x.roundToInt().coerceIn(0, maxOf(0, ceil(axis.width).toInt() - width))
        anchor = null
        sideX = left
        port.left = left.toFloat()
        port.width = width.toFloat()
    }

    // Each lane's marks in its rows for [room] pixels of height: the rows set once for a room, so a zoom keeps each
    // lane's height and the sheet's.
    private fun place(room: Int) {
        val rows = kept?.takeIf { keptFor == room } ?: rows(room)
        laneViews.forEachIndexed { i, v -> v.arrange(rows[i]) }
        placedFor = room
    }

    // Each lane's rows for [room] pixels of height: the window of lanes that must fit on screen; kept for that room.
    private fun rows(room: Int): List<Int> {
        val rows =
            TimelineAxis.rows(
                laneViews.map { it.need },
                laneViews.map { it.fixed },
                if (wide) WIDE_ROWS else ROWS,
                ink.pitch,
                room.toFloat(),
                if (wide) WIDE_LANES else LANES,
                ink.peek,
            )
        kept = rows
        keptFor = room
        return rows
    }

    // Laid out: the lanes sideways as built, once.
    private fun sideways() {
        val x = sideX ?: return
        sideX = null
        focus?.let { reveal = it }
        lanesScroll.scrollTo(x, 0)
        moved(lanesScroll.scrollX)
    }

    // Laid out: the lanes down as asked, once; then read those on screen.
    private fun downward() {
        val y = (focus ?: reveal)?.let { laneViews.getOrNull(it)?.let { v -> lanesScroll.top + v.top } } ?: downY
        if (sideX == null) focus = null
        reveal = null
        downY = null
        y?.let { down.scrollTo(0, it) }
        if (first) {
            first = false
            laidOut()
        }
        down.post(
            object : Runnable {
                override fun run() = read()
            },
        )
    }

    // The lanes scrolled sideways to [left]: the axis and the lanes draw what is in view; at the right end, at now. Each
    // lane keeps its height. Once the user moved them, [viewed] gets where the span in view begins, past the room for
    // the oldest marks at the edge: at now, now less the span.
    private fun moved(left: Int) {
        stir()
        port.left = left.toFloat()
        port.width = lanesScroll.width.toFloat()
        port.dashes = axisView.laneDashes()
        axis?.let { follow = left + lanesScroll.width >= ceil(it.width).toInt() - 1 }
        axisView.invalidate()
        laneViews.forEach { it.invalidate() }
        if (user) axis?.let { viewed(it.begins(port.left)) }
    }

    // The lanes moved, or a finger left them: still once a moment goes by with no move.
    private fun stir() {
        stillness.moved()
        down.removeCallbacks(settle)
        down.postDelayed(settle, STILL_MS)
    }

    // Each lane not yet read that has been on screen unfolded is read, once.
    private fun read() {
        val top = down.scrollY.toFloat()
        val bottom = top + down.height
        laneViews.forEachIndexed { i, v ->
            val y = (lanesScroll.top + v.top).toFloat()
            if (!seen[i] && !v.closed && v.height > 0 && TimelineAxis.seen(y, y + v.height, top, bottom, ink.header + ink.pitch)) {
                seen[i] = true
                lanes[i].read?.invoke()
            }
        }
    }

    // The chart's root: builds the axis for its width as it measures; sees each finger on the lanes or the axis come
    // and go, a pinch's too.
    private inner class Root(
        context: Context,
    ) : LinearLayout(context) {
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) stillness.down()
            val handled = super.dispatchTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                stillness.up()
                stir()
            }
            return handled
        }

        override fun onMeasure(
            widthSpec: Int,
            heightSpec: Int,
        ) {
            val w = MeasureSpec.getSize(widthSpec)
            if (w > 0 && (axis == null || w != builtWidth)) build(w)
            super.onMeasure(widthSpec, heightSpec)
        }
    }

    // Around the lanes: two fingers pinch the span, and take the touch from the lanes, which let go of it.
    private inner class PinchFrame(
        context: Context,
    ) : FrameLayout(context) {
        private var pinching = false
        private val detector =
            ScaleGestureDetector(
                context,
                object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    override fun onScale(detector: ScaleGestureDetector): Boolean = pinch(detector.scaleFactor, detector.focusX)
                },
            )

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            detector.onTouchEvent(event)
            if (!pinching && event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                pinching = true
                parent?.requestDisallowInterceptTouchEvent(true)
                val cancel = MotionEvent.obtain(event)
                cancel.action = MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
            }
            if (!pinching) return super.dispatchTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) pinching = false
            return true
        }
    }

    // The lanes' sideways scroll; each keeps its [partner] where it is, so the axis and the lanes move as one. A finger
    // on either is the user's.
    private inner class SideScroll(
        context: Context,
    ) : HorizontalScrollView(context) {
        var partner: SideScroll? = null

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) user = true
            return super.dispatchTouchEvent(event)
        }

        override fun onScrollChanged(
            l: Int,
            t: Int,
            oldl: Int,
            oldt: Int,
        ) {
            super.onScrollChanged(l, t, oldl, oldt)
            partner?.let { if (it.scrollX != l) it.scrollTo(l, 0) }
            if (this === lanesScroll) moved(l)
        }

        override fun onLayout(
            changed: Boolean,
            l: Int,
            t: Int,
            r: Int,
            b: Int,
        ) {
            super.onLayout(changed, l, t, r, b)
            if (this === lanesScroll) sideways()
        }
    }

    // The lanes' scroll down: each lane's rows set for the height it has as it measures; the lanes on screen read.
    private inner class DownScroll(
        context: Context,
    ) : ScrollView(context) {
        override fun onMeasure(
            widthSpec: Int,
            heightSpec: Int,
        ) {
            val h = if (MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else MeasureSpec.getSize(heightSpec)
            if (axis != null && h != placedFor) place(h)
            super.onMeasure(widthSpec, heightSpec)
        }

        override fun onLayout(
            changed: Boolean,
            l: Int,
            t: Int,
            r: Int,
            b: Int,
        ) {
            super.onLayout(changed, l, t, r, b)
            downward()
        }

        override fun onScrollChanged(
            l: Int,
            t: Int,
            oldl: Int,
            oldt: Int,
        ) {
            super.onScrollChanged(l, t, oldl, oldt)
            stir()
            read()
        }
    }

    private companion object {
        const val ROWS = 2
        const val WIDE_ROWS = 3
        const val LANES = 4
        const val WIDE_LANES = 3
        const val PINCH_STEP = 0.03f // a change in span too small to lay the lanes out again for
        const val STILL_MS = 200L // how long the lanes go unmoved before they are still: a fling has ended
    }
}
