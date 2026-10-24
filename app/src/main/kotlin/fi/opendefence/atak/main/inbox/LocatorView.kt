package fi.opendefence.atak.main.inbox

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.View
import fi.opendefence.atak.main.core.inbox.Locator
import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.inbox.Px
import fi.opendefence.atak.main.core.inbox.PxBox
import fi.opendefence.atak.main.core.inbox.RingLabel
import fi.opendefence.atak.main.core.inbox.Shape
import fi.opendefence.atak.main.marker.Look
import kotlin.math.roundToInt

/**
 * A small picture of where an item is, ODMain's own, drawn here from [Locator], north up: me in the middle as a blue dot,
 * range rings about me with their distances along a diagonal away from the item, never over the north mark, my dot or
 * the item's symbol ([Locator.labels]), and a faint dashed line to the item at its true bearing and distance: a point
 * as its [icon], a line or an area as its [shape], in its [colour] where known, else white, with a ringed dot at its
 * middle where it is too small to see; one known only by a place, as its icon, its plain glyph for a line or an area;
 * without a fix ([me] null), a line or an area in the middle and the rings about it. A removed item is [muted].
 * [north] is north's letter in the user's language, and [ring] words a ring's distance. It reads nothing from ATAK's
 * map.
 */
@SuppressLint("ViewConstructor") // built in code with what it shows; never inflated from XML
internal class LocatorView(
    context: Context,
    private val shape: Shape,
    private val me: Point?,
    private val icon: Drawable?,
    private val colour: Int?,
    private val muted: Boolean,
    private val north: String,
    private val ring: (Double) -> String,
) : View(context) {
    private val density = context.resources.displayMetrics.density
    private var locator: Locator? = null
    private var placed = emptyList<Pair<RingLabel, String>>() // each ring's distance shown, and its words
    private val box = RectF()
    private val path = Path()
    private val back = solid(Look.SURFACE)
    private val rings = stroke(seeThrough(Look.MUTED, RING_ALPHA), 1f)
    private val label = text(LABEL_SP, Look.MUTED)
    private val northInk = text(LABEL_SP, Color.WHITE).apply { typeface = Look.MEDIUM }
    private val arrow = solid(Color.WHITE)
    private val toward =
        stroke(seeThrough(Look.MUTED, TOWARD_ALPHA), TOWARD_DP).apply {
            pathEffect = DashPathEffect(floatArrayOf(dp(DASH_DP), dp(DASH_DP)), 0f)
        }
    private val outline = stroke(seeThrough(colour ?: Color.WHITE, if (muted) MUTED_ALPHA else OUTLINE_ALPHA), SHAPE_DP)
    private val area = solid(seeThrough(colour ?: Color.WHITE, AREA_ALPHA))
    private val halo = solid(seeThrough(Look.ACCENT, HALO_ALPHA))
    private val dot = solid(Look.ACCENT)
    private val rim = solid(Color.WHITE)
    private val bare = solid(seeThrough(Color.WHITE, if (muted) MUTED_ALPHA else OUTLINE_ALPHA))
    private val bareRing = stroke(seeThrough(Color.WHITE, if (muted) MUTED_ALPHA else OUTLINE_ALPHA), BARE_RING_DP)

    init {
        icon?.mutate()?.alpha = if (muted) MUTED_ALPHA else OPAQUE
    }

    override fun onSizeChanged(
        w: Int,
        h: Int,
        oldw: Int,
        oldh: Int,
    ) {
        super.onSizeChanged(w, h, oldw, oldh)
        val l = Locator.of(shape, me, w.toFloat(), h.toFloat(), dp(MARGIN_DP))
        locator = l
        placed = l?.let(::place).orEmpty()
    }

    override fun onDraw(canvas: Canvas) {
        box.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(box, dp(RADIUS_DP), dp(RADIUS_DP), back)
        val l = locator ?: return
        for (r in l.rings) canvas.drawCircle(l.centre.x, l.centre.y, r.radius, rings)
        north(canvas)
        if (l.fromMe && l.anchor != l.centre) canvas.drawLine(l.centre.x, l.centre.y, l.anchor.x, l.anchor.y, toward)
        item(canvas, l)
        if (l.fromMe) me(canvas, l.centre)
        labels(canvas)
    }

    // North, at the top left: a small arrow up and its letter.
    private fun north(canvas: Canvas) {
        val x = dp(CORNER_DP)
        val top = dp(CORNER_DP)
        val half = dp(ARROW_DP) / 2
        path.rewind()
        path.moveTo(x + half, top)
        path.lineTo(x + 2 * half, top + dp(ARROW_DP) * ARROW_LENGTH)
        path.lineTo(x, top + dp(ARROW_DP) * ARROW_LENGTH)
        path.close()
        canvas.drawPath(path, arrow)
        canvas.drawText(north, x + half - northInk.measureText(north) / 2, northBaseline(), northInk)
    }

    private fun northBaseline() = dp(CORNER_DP) + dp(ARROW_DP) * ARROW_LENGTH + dp(GAP_DP) - northInk.ascent()

    // The north mark's arrow and letter, and a label's padding about them.
    private fun northBox(): PxBox {
        val pad = dp(LABEL_PAD_DP)
        val middle = dp(CORNER_DP) + dp(ARROW_DP) / 2
        val half = maxOf(dp(ARROW_DP), northInk.measureText(north)) / 2
        return PxBox(middle - half - pad, dp(CORNER_DP) - pad, middle + half + pad, northBaseline() + northInk.descent() + pad)
    }

    // Where each ring's distance goes on [l], with its words: clear of the north mark, my dot's halo and the item's
    // symbol, or its ringed dot, each with a label's padding.
    private fun place(l: Locator): List<Pair<RingLabel, String>> {
        val pad = dp(LABEL_PAD_DP)
        val words = l.rings.map { ring(it.metres) }
        val widths = words.map { label.measureText(it) + 2 * pad }
        val height = label.descent() - label.ascent() + pad
        val wide = l.points.maxOf { it.x } - l.points.minOf { it.x }
        val high = l.points.maxOf { it.y } - l.points.minOf { it.y }
        val item =
            when {
                l.points.size == 1 && icon != null -> dp(ICON_DP) / 2
                l.points.size == 1 || maxOf(wide, high) < dp(SMALL_DP) -> dp(BARE_OUT_DP)
                else -> 0f // a line or an area as itself, no symbol
            }
        val halo = dp(HALO_DP) + pad
        val symbol = if (item > 0f) item + pad else 0f
        return l.labels(widths, height, northBox(), halo, symbol, pad).map { it to words[it.ring] }
    }

    // The item: a line or an area as itself, a ringed dot at its middle too where it is too small to see; a point, or a
    // line or an area known only by a place, as its symbol or plain glyph, or where it has none a ringed dot. A shape's
    // symbol, a drawing tool's, would hide it.
    private fun item(
        canvas: Canvas,
        l: Locator,
    ) {
        if (l.points.size > 1) {
            path.rewind()
            path.moveTo(l.points[0].x, l.points[0].y)
            for (p in l.points.drop(1)) path.lineTo(p.x, p.y)
            if (l.closed) {
                path.close()
                canvas.drawPath(path, area)
            }
            canvas.drawPath(path, outline)
            val wide = l.points.maxOf { it.x } - l.points.minOf { it.x }
            val high = l.points.maxOf { it.y } - l.points.minOf { it.y }
            if (maxOf(wide, high) < dp(SMALL_DP)) bare(canvas, l.anchor)
            return
        }
        val size = dp(ICON_DP)
        val i = icon ?: return bare(canvas, l.anchor)
        val iw = i.intrinsicWidth.takeIf { it > 0 }?.toFloat() ?: size
        val ih = i.intrinsicHeight.takeIf { it > 0 }?.toFloat() ?: size
        val scale = minOf(size / iw, size / ih)
        val hw = iw * scale / 2
        val hh = ih * scale / 2
        val (x, y) = l.anchor
        i.setBounds((x - hw).roundToInt(), (y - hh).roundToInt(), (x + hw).roundToInt(), (y + hh).roundToInt())
        i.draw(canvas)
    }

    // A ringed dot at [at], for an item with no symbol of its own.
    private fun bare(
        canvas: Canvas,
        at: Px,
    ) {
        canvas.drawCircle(at.x, at.y, dp(BARE_DP), bare)
        canvas.drawCircle(at.x, at.y, dp(BARE_OUT_DP), bareRing)
    }

    // Me: a blue dot ringed in white, in a faint blue halo.
    private fun me(
        canvas: Canvas,
        at: Px,
    ) {
        canvas.drawCircle(at.x, at.y, dp(HALO_DP), halo)
        canvas.drawCircle(at.x, at.y, dp(DOT_DP) + dp(RIM_DP), rim)
        canvas.drawCircle(at.x, at.y, dp(DOT_DP), dot)
    }

    // Each ring's distance where [place] put it, on the box's colour so the ring breaks under it.
    private fun labels(canvas: Canvas) {
        for ((at, words) in placed) {
            val b = at.box
            box.set(b.left, b.top, b.right, b.bottom)
            canvas.drawRoundRect(box, box.height() / 2, box.height() / 2, back)
            val baseline = (b.top + b.bottom - label.ascent() - label.descent()) / 2
            canvas.drawText(words, (b.left + b.right - label.measureText(words)) / 2, baseline, label)
        }
    }

    private fun dp(value: Float) = value * density

    private fun text(
        sp: Float,
        colour: Int,
    ) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics)
        color = colour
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

    // [colour] at [alpha], 0 to 255.
    private fun seeThrough(
        colour: Int,
        alpha: Int,
    ) = (alpha shl ALPHA_SHIFT) or (colour and RGB)

    private companion object {
        const val MARGIN_DP = 8f
        const val RADIUS_DP = 12f
        const val CORNER_DP = 10f
        const val ARROW_DP = 8f
        const val ARROW_LENGTH = 1.2f
        const val GAP_DP = 2f
        const val LABEL_SP = 10f
        const val LABEL_PAD_DP = 3f
        const val ICON_DP = 26f
        const val BARE_DP = 3.5f
        const val BARE_OUT_DP = 8f
        const val BARE_RING_DP = 1.5f
        const val SMALL_DP = 12f // a line or an area smaller than this also gets a ringed dot
        const val SHAPE_DP = 2f
        const val TOWARD_DP = 1.2f
        const val DASH_DP = 3f
        const val HALO_DP = 13f
        const val DOT_DP = 5f
        const val RIM_DP = 2f
        const val RING_ALPHA = 0x66
        const val TOWARD_ALPHA = 0xB3
        const val OUTLINE_ALPHA = 0xCC
        const val MUTED_ALPHA = 0x80
        const val AREA_ALPHA = 0x1F
        const val HALO_ALPHA = 0x40
        const val OPAQUE = 0xFF
        const val ALPHA_SHIFT = 24
        const val RGB = 0xFFFFFF
    }
}
