package fi.opendefence.atak.main.inbox

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import fi.opendefence.atak.main.core.inbox.AxisWords
import fi.opendefence.atak.main.core.inbox.Scale
import fi.opendefence.atak.main.core.inbox.TimelineAxis
import fi.opendefence.atak.main.core.inbox.TimelineHours
import kotlin.math.ceil

/**
 * The Timelines axis, drawn for what of it is in [port]: labels over short ticks, the hour alone where they lie hours
 * apart, a fainter unlabelled tick between them, and a hairline under them; now at the right end in accent; each day
 * change a dashed line under its words, every one named. The day the view begins in is named at the left edge, each
 * later day just after its midnight, Yesterday or its weekday; today's midnight shows its time. Where that time would
 * crowd now's label, and zoomed out to days, where the days alone are named, the right end names today in accent in
 * place of now. A day's name that would be cut at an edge, crowd another day's, or come within an em of the right
 * end's words, gives way to its weekday, then to the day of its month ([TimelineAxis.dayNames]); only where even that
 * has no room is it left out with its dashed line, as an hour's label that would is with its tick. The lanes dash the
 * day changes it names ([laneDashes]).
 */
@SuppressLint("ViewConstructor") // the chart builds it with its shared ink; never inflated from XML
internal class AxisView(
    context: Context,
    private val ink: Ink,
    private val port: Port,
    private val words: ChartWords,
) : View(context) {
    private var axis: TimelineAxis? = null
    private val labels = ArrayList<AxisLabel>() // each labelled tick's
    private var minors = emptyList<Float>()
    private var time: String? = MIDNIGHT // midnight's label; none where the days are named alone
    private var names = emptyList<List<String>>() // each day's on the axis, oldest first, widest first
    private var widths = emptyList<List<Float>>()
    private var day = 0f // a day's width
    private var midnights = emptyList<Float>()
    private val spans = ArrayList<Pair<Float, Float>>()
    private val path = Path()

    /** The axis it draws, its labels as [scale] says. */
    fun set(
        axis: TimelineAxis,
        scale: Scale,
    ) {
        this.axis = axis
        time =
            when {
                scale.days -> null
                scale.short -> MIDNIGHT_SHORT
                else -> MIDNIGHT
            }
        day = TimelineHours.DAY_MS * axis.hourPx / TimelineHours.HOUR_MS
        names = axis.days.map(words.day)
        widths = names.map { n -> n.map(ink.day::measureText) }
        midnights = axis.midnights.map(axis::x)
        val ticks = axis.ticks(scale.step)
        labels.clear()
        ticks.filter { !it.midnight }.forEach {
            val text = if (scale.short) it.short else it.label
            labels.add(AxisLabel(text, it.x - ink.label.measureText(text) / 2, ink.label, it.x))
        }
        val labelled = ticks.mapTo(HashSet()) { it.time }
        minors = scale.minor?.let { m -> axis.ticks(m).filter { it.time !in labelled && !it.midnight }.map { it.x } }.orEmpty()
        requestLayout()
    }

    override fun onMeasure(
        widthSpec: Int,
        heightSpec: Int,
    ) = setMeasuredDimension(ceil(axis?.width ?: 0f).toInt(), ceil(ink.axisHeight).toInt())

    /** Where the lanes dash the day changes: those it names, none where it names the days alone, whose dashes it keeps. */
    fun laneDashes(): List<Float> = if (time == null) emptyList() else placed(false)?.let(::named).orEmpty()

    override fun onDraw(canvas: Canvas) {
        val axis = axis ?: return
        val placed = placed(true) ?: return
        val h = height.toFloat()
        val baseline = h - ink.dp(TICK_DP + LABEL_GAP_DP) - ink.label.descent()
        canvas.drawLine(port.left, h - ink.rule / 2f, port.right, h - ink.rule / 2f, ink.line)
        for (x in minors) if (x >= port.left && x <= port.right) canvas.drawLine(x, h - ink.dp(MINOR_DP), x, h, ink.minor)
        val shown = placed.shown
        if (shown[0]) canvas.drawText(placed.end, placed.words.end, baseline, ink.now)
        placed.words.days.forEachIndexed { i, d ->
            val text = d.day?.let { placed.names[it] } ?: time
            if (shown[1 + i] && text != null) canvas.drawText(text, d.left, baseline, ink.day)
        }
        val first = 1 + placed.words.days.size
        labels.forEachIndexed { i, l ->
            if (!shown[first + i]) return@forEachIndexed
            canvas.drawText(l.text, l.left, baseline, l.paint)
            canvas.drawLine(l.x, h - ink.dp(TICK_DP), l.x, h, ink.tick)
        }
        // Each day change it names under its words, as a tick is.
        path.rewind()
        for (m in named(placed)) {
            path.moveTo(m, baseline + ink.label.descent() + ink.dp(LABEL_GAP_DP / 2))
            path.lineTo(m, h)
        }
        canvas.drawPath(path, ink.dash)
        val nowX = axis.x(axis.now)
        canvas.drawLine(nowX, h - ink.dp(TICK_DP + 2), nowX, h, ink.nowTick)
    }

    // The right end's words, now's or today's name, and the days' as they go in the view, each day by the widest of its
    // names that shows, an em clear of the right end's, then the hours' [labels] if asked for; which show, each whole
    // and clear of those before it, the right end's first.
    private fun placed(labels: Boolean): Placed? {
        val axis = axis ?: return null
        val time = time
        val timeWidth = time?.let(ink.day::measureText)
        val nowWidth = ink.now.measureText(words.now)
        val gap = ink.dp(DAY_GAP_DP)
        val named =
            TimelineAxis.dayNames(
                midnights,
                widths,
                day,
                timeWidth,
                axis.x(axis.now),
                nowWidth,
                axis.width,
                port.left,
                port.right,
                ink.inset,
                gap,
                ink.day.textSize, // an em
            )
        val placed = named.words
        val chosen = names.mapIndexed { d, n -> n[named.names[d]] }
        val end = if (placed.today) chosen.last() else words.now
        spans.clear()
        spans.add(placed.end to placed.end + ink.now.measureText(end))
        placed.days.forEach { d -> spans.add(d.left to d.left + (d.day?.let { widths[it][named.names[it]] } ?: timeWidth ?: 0f)) }
        val words = named.shown
        val kept = spans.filterIndexed { i, _ -> words[i] }
        if (labels) this.labels.forEach { spans.add(it.left to it.right) }
        val hours = TimelineAxis.shown(kept + spans.drop(words.size), ink.dp(LABEL_GAP_DP), port.left, port.right).drop(kept.size)
        return Placed(placed, end, chosen, words + hours)
    }

    // Where the day changes it names are, those whose words show.
    private fun named(placed: Placed): List<Float> {
        val out = ArrayList<Float>()
        placed.words.days.forEachIndexed { i, d -> if (placed.shown[1 + i]) d.midnight?.let { out.add(midnights[it]) } }
        if (placed.words.today && placed.shown[0]) midnights.lastOrNull()?.let(out::add)
        return out
    }

    /**
     * The words placed: the right end's, [end], from [AxisWords.end], then the days', each day by its name in [names];
     * which of them, and more, are [shown].
     */
    private class Placed(
        val words: AxisWords,
        val end: String,
        val names: List<String>,
        val shown: List<Boolean>,
    )

    private companion object {
        const val TICK_DP = 5f
        const val MINOR_DP = 3f
        const val LABEL_GAP_DP = 4f
        const val DAY_GAP_DP = 8f
        const val MIDNIGHT = "00:00"
        const val MIDNIGHT_SHORT = "00"
    }
}

/** A label of the axis: its [text] from [left], in [paint], for the time at [x]. */
private class AxisLabel(
    val text: String,
    val left: Float,
    val paint: Paint,
    val x: Float,
) {
    val right: Float = left + paint.measureText(text)
}
