package fi.opendefence.atak.main.inbox

import android.content.Context
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.TypedValue
import fi.opendefence.atak.main.core.inbox.Words
import fi.opendefence.atak.main.marker.Look

/**
 * What of the lanes is in view: from [left], [width] wide, in the axis's pixels; and where the lanes dash the day
 * changes the axis names in it, [dashes].
 */
internal class Port {
    var left = 0f
    var width = 0f
    val right: Float get() = left + width
    var dashes: List<Float> = emptyList()
}

/**
 * The sizes and paints the Timelines axis and lanes share, in pixels, text in scaled pixels as the phone's font size
 * sets. Every mark is one pill: its symbol, [symbol] wide with the pill's ends, centred on its time, then its words, or
 * near now its words, then its symbol: its name, and under it, very small and grey, who added it. An hour's files'
 * changes are a smaller muted chip of the same shape.
 */
internal class Ink(
    context: Context,
) {
    private val metrics = context.resources.displayMetrics

    fun dp(value: Float) = value * metrics.density

    private fun sp(value: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, metrics)

    val name = text(NAME_SP, Color.WHITE, Look.MEDIUM)
    val gone = text(NAME_SP, Look.MUTED, Look.MEDIUM)
    val times = text(NAME_SP, Look.MUTED)

    /** Who added a mark's item, the pill's second line: very small and grey, so the pill grows only a little. */
    val by = text(BY_SP, Look.MUTED)
    val files = text(FILES_SP, Look.MUTED)
    val lane = text(LANE_SP, Color.WHITE, Look.MEDIUM)
    val dot = text(LANE_SP, Look.ACCENT)
    val status = text(STATUS_SP, Look.MUTED)
    val label = text(LABEL_SP, Look.MUTED)
    val day = text(LABEL_SP, Color.WHITE, Look.MEDIUM)
    val now = text(LABEL_SP, Look.ACCENT, Look.MEDIUM)

    /**
     * A pill's two lines, its name over who added it, tucked under the name's descent: from the first's top to the
     * second's bottom.
     */
    val tuck = dp(LINE_TUCK_DP)
    val lines = name.descent() - name.ascent() + by.descent() - by.ascent() - tuck

    /** A mark's pill, a row of marks a gloved finger's height, and a files' chip, smaller. */
    val pill = maxOf(dp(PILL_DP), lines + dp(LINES_PAD_DP))
    val pitch = maxOf(dp(TARGET_DP), pill + dp(ROW_GAP_DP))
    val chip = maxOf(dp(CHIP_DP), files.descent() - files.ascent() + dp(TEXT_PAD_DP))
    val icon = dp(ICON_DP)
    val start = dp(START_DP)
    val end = dp(END_DP)
    val gap = dp(GAP_DP)

    /** A gloved finger's target, and the least room between two marks, so each mark's target is that wide. */
    val target = dp(TARGET_DP)
    val space = maxOf(gap, target - (start + icon + start))

    /** A mark's symbol with the pill's ends around it: a mark at its narrowest, centred on its time. */
    val symbol = start + icon + start

    /** From a mark's symbol's left edge to its middle, where its time is. */
    val anchor = symbol / 2

    /** Room before the oldest time on the axis, so its mark starts in view, and after now, for its symbol. */
    val edge = anchor + dp(EDGE_DP)
    val trail = dp(TRAIL_DP)

    /** A lane's name line, the room above it and below its rows, and a lane with no change in view, that line alone. */
    val header = maxOf(dp(HEADER_DP), lane.descent() - lane.ascent() + dp(HEADER_PAD_DP))
    val top = dp(LANE_TOP_DP)
    val foot = dp(LANE_FOOT_DP)
    val thin = maxOf(dp(TARGET_DP), header + top + foot)

    /** How much of the lane after the last on screen shows, its name and a little more, so more lanes read as there. */
    val peek = top + header + dp(PEEK_DP)
    val inset = dp(INSET_DP)
    val rule = maxOf(1f, dp(RULE_DP))
    val radius = pill / 2

    /** A lane line's chevron, the room after it, and its ⓘ's radius and dot. */
    val chevron = dp(CHEVRON_DP)
    val chevronGap = dp(CHEVRON_GAP_DP)
    val info = dp(INFO_DP) / 2
    val infoDot = dp(INFO_DOT_DP) / 2

    /**
     * A folded lane, its line alone: its words' middle, then its strip of ticks, [stripTick] wide and [stripGap] apart
     * at least, else one; each day change and now reach a little past it.
     */
    val foldMiddle = dp(FOLD_MIDDLE_DP)
    val stripTop = dp(STRIP_TOP_DP)
    val stripHeight = dp(STRIP_DP)
    val stripReach = dp(STRIP_REACH_DP)
    val stripTick = dp(TICK_W_DP)
    val stripGap = dp(TICK_GAP_DP)

    /** The axis row's height, the least room between two labels, with their minutes and in short, and between ticks. */
    val axisHeight = maxOf(dp(AXIS_DP), (label.descent() - label.ascent()) + dp(TICK_DP) + dp(AXIS_GAP_DP))
    val apart = label.measureText("00:00") + dp(APART_DP)
    val shortApart = label.measureText("00") + dp(APART_DP)
    val minorApart = dp(MINOR_APART_DP)

    val line = stroke(Look.HAIRLINE, 1f)
    val tick = stroke(Look.MUTED, 1f)
    val minor = stroke(seeThrough(Look.MUTED, MINOR_ALPHA), 1f)
    val nowLine = stroke(seeThrough(Look.ACCENT, NOW_ALPHA), 1f)
    val nowTick = stroke(Look.ACCENT, 2f)
    val dash = stroke(Look.MUTED, 1f).apply { pathEffect = DashPathEffect(floatArrayOf(dp(3f), dp(3f)), 0f) }
    val outline = stroke(Look.ACCENT, OUTLINE_DP)
    val strike = stroke(Look.MUTED, 1f)
    val chipEdge = stroke(Look.HAIRLINE, 1f)
    val glyph = stroke(Look.MUTED, GLYPH_DP)
    val fill = solid(Look.SURFACE)
    val faint = solid(seeThrough(Look.SURFACE, FAINT_ALPHA))
    val focus = solid(seeThrough(Look.ACCENT, FOCUS_ALPHA))
    val press = solid(Look.RIPPLE)
    val hollow = solid(Look.MUTED)
    val chevronInk =
        stroke(Look.MUTED, CHEVRON_STROKE_DP).apply {
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    val infoRing = stroke(Look.MUTED, INFO_STROKE_DP)
    val infoInk = stroke(Look.MUTED, INFO_STEM_DP).apply { strokeCap = Paint.Cap.ROUND }
    val infoFill = solid(Look.MUTED)
    val tickRead = solid(seeThrough(Color.WHITE, TICK_ALPHA))
    val tickUnread = solid(Look.ACCENT)
    val tickQuiet = solid(seeThrough(Look.MUTED, QUIET_ALPHA))

    /** Time no change is known of: faint hatching, [hatch] apart. */
    val hatch = dp(HATCH_DP)
    val hatchInk = stroke(seeThrough(Look.MUTED, HATCH_ALPHA), 1f)

    /** What became of an item, on its symbol's corner: a new one's small accent dot, a removed one's grey disc and '−'. */
    val added = solid(Look.ACCENT)
    val removed = solid(Look.MUTED)
    val sign = stroke(Color.WHITE, SIGN_DP).apply { strokeCap = Paint.Cap.ROUND }
    val disc = dp(DISC_DP) / 2
    val fresh = dp(FRESH_DP) / 2
    val ring = dp(RING_DP)

    /**
     * How far a mark's words reach past its symbol: its name, and '×3' after one changed 3 times, or who added it under
     * them where that is wider; cut, down to the least a cut name keeps, '×3' and all, who added it cut to the same room.
     * An hour's files' words are never cut.
     */
    fun words(m: Mark): Words =
        when (m.became) {
            Became.FILES -> Words(reach(files.measureText(m.name)))
            else -> Words(reach(maxOf(name.measureText(m.name) + times(m), byWidth(m.by))), reach(least(m.name) + times(m)))
        }

    /** The room a mark reaching [tail] past its symbol leaves its words. */
    fun room(tail: Float): Float = tail - gap - end + start

    /**
     * How far a count mark's words reach past its symbol: its face's [name], then [plus], '+4', or who added the face,
     * [by], under them where that is wider; the name cut, down to the least a cut name keeps; else '+4' alone, which it
     * always keeps.
     */
    fun count(
        name: String,
        plus: String,
        by: String?,
    ): Words {
        val tail = times.measureText(" $plus")
        val whole = maxOf(this.name.measureText(name) + tail, byWidth(by))
        return Words(reach(whole), reach(least(name) + tail), reach(this.name.measureText(plus)))
    }

    /** Who added a mark's item, [by], cut to [room], or none where so little of it fits that it would not read. */
    fun byLine(
        by: String?,
        room: Float,
    ): String? = by?.let { fit(it, this.by, room) }?.takeIf { it == by || it.length >= LEAST_LETTERS + 2 }

    // How wide who added an item, [by], is; 0 for none.
    private fun byWidth(by: String?): Float = by?.let(this.by::measureText) ?: 0f

    /** The name a count mark with [plus], '+4', shows in [room]: its face's [name], cut to fit, else none, '+4' alone. */
    fun countName(
        name: String,
        plus: String,
        room: Float,
    ): String? {
        val tail = times.measureText(" $plus")
        return when {
            this.name.measureText(name) + tail <= room -> name
            least(name) + tail <= room -> fit(name, this.name, room - tail)
            else -> null
        }
    }

    // The least of [name] a cut keeps: its first few letters and an ellipsis, never wider than all of it.
    private fun least(name: String): Float {
        val all = this.name.measureText(name)
        if (name.length <= LEAST_LETTERS) return all
        return minOf(all, this.name.measureText(name.substring(0, LEAST_LETTERS).trimEnd() + ELLIPSIS))
    }

    /** How far a files' count mark's words reach past its symbol: [text], '5 files', always. */
    fun filesCount(text: String): Words = reach(files.measureText(text)).let { Words(it, it, it) }

    // How far words [width] wide reach past a symbol, the pill's end and all.
    private fun reach(width: Float) = gap + width + end - start

    // How wide '×3' is after a mark changed 3 times; 0 for one change.
    private fun times(m: Mark): Float = if (m.count > 1 && m.became == Became.CHANGED) times.measureText(times(m.count)) else 0f

    /** [text] cut with an ellipsis to fit [room] pixels in [paint]. */
    fun fit(
        text: String,
        paint: Paint,
        room: Float,
    ): String {
        if (paint.measureText(text) <= room) return text
        var n = text.length
        while (n > 0 && paint.measureText(text, 0, n) + paint.measureText(ELLIPSIS) > room) n--
        return if (n == 0) "" else text.substring(0, n).trimEnd() + ELLIPSIS
    }

    /** A page with a folded corner, an hour's files' symbol, centred on ([x], [y]), into [path]. */
    fun page(
        path: Path,
        x: Float,
        y: Float,
    ) {
        val w = dp(PAGE_W_DP) / 2
        val h = dp(PAGE_H_DP) / 2
        val f = dp(PAGE_FOLD_DP)
        path.rewind()
        path.moveTo(x - w, y - h)
        path.lineTo(x + w - f, y - h)
        path.lineTo(x + w, y - h + f)
        path.lineTo(x + w, y + h)
        path.lineTo(x - w, y + h)
        path.close()
        path.moveTo(x + w - f, y - h)
        path.lineTo(x + w - f, y - h + f)
        path.lineTo(x + w, y - h + f)
    }

    // [colour] at [alpha], 0 to 255.
    private fun seeThrough(
        colour: Int,
        alpha: Int,
    ) = (alpha shl ALPHA_SHIFT) or (colour and RGB)

    private fun dp(value: Int) = dp(value.toFloat())

    private fun text(
        sp: Float,
        colour: Int,
        face: Typeface? = null,
    ) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(sp)
        color = colour
        face?.let { typeface = it }
    }

    private fun stroke(
        colour: Int,
        widthDp: Float,
    ) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colour
        style = Paint.Style.STROKE
        strokeWidth = maxOf(1f, dp(widthDp))
    }

    private fun solid(colour: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colour }

    companion object {
        const val ELLIPSIS = "…"

        /** A removed item's symbol, at half its weight. */
        const val MUTED_SYMBOL = 0x80

        fun times(n: Int) = " ×$n"

        private const val LEAST_LETTERS = 4 // a cut name keeps about this many, else it is left off
        private const val NAME_SP = 13f
        private const val BY_SP = 9.5f // very small
        private const val FILES_SP = 11f
        private const val LANE_SP = 13f
        private const val STATUS_SP = 12f
        private const val LABEL_SP = 12f
        private const val PILL_DP = 30
        private const val CHIP_DP = 20
        private const val TEXT_PAD_DP = 8
        private const val LINES_PAD_DP = 3 // the two lines nearly fill the pill, so it grows only a little
        private const val LINE_TUCK_DP = 2f // the second line tucked under the first's descent
        private const val TARGET_DP = 44 // gloves
        private const val ROW_GAP_DP = 6
        private const val ICON_DP = 22f
        private const val START_DP = 5f
        private const val END_DP = 10f
        private const val GAP_DP = 6f
        private const val EDGE_DP = 8f
        private const val TRAIL_DP = 24f
        private const val HEADER_DP = 20
        private const val HEADER_PAD_DP = 2 // slim, so on its side the next lane's name peeks under three
        private const val LANE_TOP_DP = 2f
        private const val LANE_FOOT_DP = 0f
        private const val PEEK_DP = 10f
        private const val INSET_DP = 4f
        private const val RULE_DP = 1f
        private const val AXIS_DP = 26
        private const val TICK_DP = 5
        private const val AXIS_GAP_DP = 6
        private const val APART_DP = 12f
        private const val MINOR_APART_DP = 6f
        private const val OUTLINE_DP = 1.5f
        private const val GLYPH_DP = 1.2f
        private const val DISC_DP = 10f
        private const val FRESH_DP = 7f
        private const val RING_DP = 1.5f
        private const val SIGN_DP = 1.5f
        private const val PAGE_W_DP = 11f
        private const val PAGE_H_DP = 14f
        private const val PAGE_FOLD_DP = 3.5f
        private const val CHEVRON_DP = 9f
        private const val CHEVRON_GAP_DP = 7f
        private const val CHEVRON_STROKE_DP = 1.6f
        private const val INFO_DP = 17f
        private const val INFO_DOT_DP = 2.2f
        private const val INFO_STROKE_DP = 1.2f
        private const val INFO_STEM_DP = 1.6f
        private const val FOLD_MIDDLE_DP = 16f
        private const val STRIP_TOP_DP = 29f
        private const val STRIP_DP = 8f
        private const val STRIP_REACH_DP = 2f
        private const val TICK_W_DP = 2f
        private const val TICK_GAP_DP = 2f
        private const val HATCH_DP = 5f
        private const val HATCH_ALPHA = 0x66
        private const val TICK_ALPHA = 0xB3
        private const val QUIET_ALPHA = 0x99
        private const val NOW_ALPHA = 0x99
        private const val MINOR_ALPHA = 0x80
        private const val FOCUS_ALPHA = 0x59
        private const val FAINT_ALPHA = 0x80
        private const val ALPHA_SHIFT = 24
        private const val RGB = 0xFFFFFF
    }
}
