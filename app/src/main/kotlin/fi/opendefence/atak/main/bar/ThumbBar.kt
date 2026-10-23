package fi.opendefence.atak.main.bar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import fi.opendefence.atak.main.core.bar.BarArm
import fi.opendefence.atak.main.core.bar.BarBracket
import fi.opendefence.atak.main.core.bar.BarCaption
import fi.opendefence.atak.main.core.bar.BarGroup
import fi.opendefence.atak.main.core.bar.BarLayout
import fi.opendefence.atak.main.core.bar.BarParts
import fi.opendefence.atak.main.core.bar.BarPlace
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MapDock
import fi.opendefence.atak.main.marker.MarkerEngine

/**
 * ODMain's thumb bar: ODMain's tools within a thumb's reach, as a modern app's bottom bar rather than
 * in ATAK's toolbar style, each an icon over its name. It is on the map at all times, except while draw mode, the pen,
 * the fire editor or a sheet has the screen ([busy]). Each button does what its toolbar button does, and the one whose
 * tool is open on the map shows in the accent colour. The Inbox is alone on the top row, on a see-through tile and a
 * little smaller ([INBOX]); the bottom row starts with the family plugins' buttons ([providers]), then ODMain's groups,
 * each under its caption, if it has one, which a thin bracket joins to the group's buttons. Where the bar cannot sit
 * flush, the Inbox joins the bottom row's left end, at its size. The dock places it; it reads nothing and sends nothing.
 */
internal class ThumbBar(
    context: Context,
    private val engine: MarkerEngine,
    private val busy: () -> Boolean,
    /** Whether ATAK's self box sits in the map's bottom-right corner, which the bar keeps clear of. */
    private val selfBoxInCorner: () -> Boolean,
) {
    /** One button: [name] under [icon]. [showing] tells whether what it opens is up; a tap runs [tap]. */
    inner class Button(
        name: String,
        icon: Drawable?,
        private val showing: () -> Boolean = { false },
        tap: () -> Unit,
    ) {
        // A tap just after the bar came back is dropped: the second tap of a double tap that closed a sheet, or ended
        // draw mode, where the bar now is.
        internal val parts =
            engine.look.barButton(name, icon, Look.BAR_ROW) { if (SystemClock.uptimeMillis() - shownAt >= Look.TAP_GUARD_MS) tap() }

        /** The badge: [count] in the red pill, none for 0, and [picture] in the icon's other corner, if any. */
        fun badge(
            count: Int,
            picture: Drawable?,
        ) = parts.badge(BarLayout.badge(count), picture)

        internal fun tint() = parts.accent(showing())
    }

    /** Buttons on the bottom row, left to right, with their [caption] above them, if any. */
    inner class Group(
        caption: String?,
        internal val buttons: List<Button>,
    ) {
        internal val label = caption?.let(engine.look::barCaption)
    }

    private val inset = engine.look.dp(BarLayout.INSET_DP)

    // The bottom row and the Inbox's tile: a modern bar takes every touch on them, their edges too, so none reaches the
    // map under them. The rest of the top row, its captions included, is map and takes none.
    private val row =
        LinearLayout(context).apply {
            background = engine.look.bar()
            isBaselineAligned = false
            isClickable = true
            setPadding(inset, inset, inset, inset)
        }
    private val tile =
        FrameLayout(context).apply {
            background = engine.look.barTile()
            isClickable = true
            setPadding(inset, inset, inset, inset)
        }
    private val upper = FrameLayout(context)
    private val brackets = Brackets(engine.look)
    private val box =
        object : LinearLayout(context) {
            // The brackets over the rows, from the captions down to their buttons.
            override fun dispatchDraw(canvas: Canvas) {
                super.dispatchDraw(canvas)
                brackets.draw(canvas, row)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            // As wide as the wider row: a caption may reach past the bottom row's end.
            addView(upper, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(row)
        }
    private val ink = Rect()
    private var inbox: Button? = null
    private var own: List<Group> = emptyList()
    private var providers: List<Button> = emptyList()
    private var groups: List<Group> = emptyList()
    private var buttons: List<Button> = emptyList()
    private var sizes: InboxSizes? = null
    private var started = false
    private var shownAt = 0L

    // The Inbox as it measures in its [tile], the tile [height] px tall, and at the bottom row's size, in its [row].
    private class InboxSizes(
        val tile: BarGroup,
        val row: BarGroup,
        val height: Int,
    )

    /** Puts the bar on the map: [inbox] alone on the top row, and ODMain's [groups] on the bottom row, left to right. */
    fun start(
        inbox: Button,
        groups: List<Group>,
    ) {
        this.inbox = inbox
        own = groups
        started = true
        fill()
    }

    /** The family plugins' [buttons], ordered by provider id: they start the bottom row, as a group with no caption. */
    fun providers(buttons: List<Button>) {
        providers = buttons
        if (started) fill()
    }

    /** Shows the bar, or hides it while something has the screen: told whenever that may have changed. */
    fun refresh() {
        if (!started) return
        val shown = !busy()
        if (shown && box.visibility != View.VISIBLE) shownAt = SystemClock.uptimeMillis()
        box.visibility = if (shown) View.VISIBLE else View.GONE
        tint()
    }

    /** Takes the bar off the map: nothing of a stopped plugin stays on it. */
    fun stop() {
        started = false
        engine.dock.bar(null)
    }

    // Each button as wide as it needs, the Inbox measured at both its sizes; laid out by the dock.
    private fun fill() {
        val inbox = inbox ?: return
        groups = (listOf(Group(null, providers)) + own).filter { it.buttons.isNotEmpty() }
        buttons = listOf(inbox) + groups.flatMap { it.buttons }
        row.removeAllViews()
        upper.removeAllViews()
        upper.addView(tile, corner().apply { bottomMargin = engine.look.dp(BarLayout.TILE_GAP_DP) })
        groups.forEach { group ->
            group.buttons.forEach { row.addView(it.parts.view, cell()) }
            group.label?.let { label -> upper.addView(label, corner().apply { bottomMargin = engine.look.dp(BarLayout.CAPTION_RISE_DP) }) }
        }
        brackets.lines = emptyList()
        sizes = measure(inbox)
        refresh()
        engine.dock.bar(MapDock.Bar(box, ::parts, selfBoxInCorner, ::placed))
    }

    // The Inbox at both its sizes, then back at the one it has: once for each fill, as nothing in it changes size after.
    private fun measure(inbox: Button): InboxSizes {
        val view = inbox.parts.view
        val now = inbox.parts.sized

        fun at(size: Look.BarSize): BarGroup {
            inbox.parts.size(size)
            view.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            return BarGroup(listOf(view.measuredWidth), listOf(view.minimumWidth))
        }
        val inRow = at(Look.BAR_ROW)
        val inTile = at(INBOX)
        val height = view.measuredHeight + tile.paddingTop + tile.paddingBottom
        now?.let(inbox.parts::size)
        return InboxSizes(inTile, inRow, height)
    }

    // The bar's parts in px as they measure now, for BarLayout: the bottom row's buttons as wide as they need, and the
    // narrowest each gets with its name at its full size; each caption's letters.
    private fun parts(): BarParts? {
        val sizes = sizes ?: return null

        fun measured(view: View) = view.apply { measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED) }
        val shown =
            groups.map { group ->
                val views = group.buttons.map { measured(it.parts.view) }
                BarGroup(views.map { it.measuredWidth }, views.map { it.minimumWidth }, group.label?.let(::letters))
            }
        val height = groups.flatMap { it.buttons }.maxOfOrNull { it.parts.view.measuredHeight } ?: 0
        val icons = row.paddingTop + engine.look.dp(Look.BAR_ROW.above) // every button on the row at its size
        return BarParts(sizes.tile, sizes.row, shown, height + row.paddingTop + row.paddingBottom, sizes.height, icons)
    }

    // A caption's view as it measures, and its letters' ink in it.
    private fun letters(caption: TextView): BarCaption {
        caption.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val text = caption.text.toString()
        caption.paint.getTextBounds(text, 0, text.length, ink)
        val baseline = caption.baseline
        val left = caption.paddingLeft
        return BarCaption(caption.measuredWidth, caption.measuredHeight, left + ink.left, baseline + ink.top, left + ink.right, baseline)
    }

    // Lays the bar out where BarLayout [place]d its parts, then shows which button is open and draws the brackets anew.
    private fun placed(place: BarPlace) {
        rows(place.oneRow, place.column, place.rise)
        if (row.layoutParams?.width != place.width) {
            row.layoutParams = LinearLayout.LayoutParams(place.width, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val laid = listOfNotNull(inbox?.takeIf { place.oneRow }) + groups.flatMap { it.buttons }
        laid.zip(place.widths).forEach { (button, width) ->
            val view = button.parts.view
            if (view.layoutParams?.width != width) view.layoutParams = cell(width)
        }
        groups.zip(place.captions).forEach { (group, label) ->
            val caption = group.label ?: return@forEach
            caption.visibility = if (label == null) View.GONE else View.VISIBLE
            val params = caption.layoutParams as? FrameLayout.LayoutParams ?: return@forEach
            if (label != null && (params.marginStart != label.left || params.bottomMargin != label.rise)) {
                params.marginStart = label.left
                params.bottomMargin = label.rise
                caption.layoutParams = params
            }
        }
        brackets.lines = groups.zip(place.brackets).mapNotNull { (group, bracket) -> group.label?.let { it to bracket } }
        tint()
        box.invalidate()
    }

    // The Inbox alone in its tile on the top row, [rise] px above the bottom row and [column] px wide, as the bottom
    // row's first button under it, so the two stand on one axis; or at the bottom row's left end, at its size, where the
    // bar has [one] row.
    private fun rows(
        one: Boolean,
        column: Int,
        rise: Int,
    ) {
        tile.visibility = if (one) View.GONE else View.VISIBLE
        (tile.layoutParams as? FrameLayout.LayoutParams)?.takeIf { it.bottomMargin != rise }?.let {
            it.bottomMargin = rise
            tile.layoutParams = it
        }
        val inbox = inbox ?: return
        inbox.parts.size(if (one) Look.BAR_ROW else INBOX)
        val view = inbox.parts.view
        if (view.parent !== (if (one) row else tile)) {
            (view.parent as? ViewGroup)?.removeView(view)
            if (one) row.addView(view, 0, cell()) else tile.addView(view, corner())
        }
        if (!one && view.layoutParams?.width != column) view.layoutParams = corner().apply { width = column }
    }

    // A button's place on the bottom row: [width] px wide, or as it needs. A view's in the bottom-left corner of the top
    // row or of the tile.
    private fun cell(width: Int = ViewGroup.LayoutParams.WRAP_CONTENT) =
        LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.MATCH_PARENT)

    private fun corner() =
        FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START)

    private fun tint() = buttons.forEach { it.tint() }

    private companion object {
        /** The Inbox's size in its tile above the bar; the bottom row's is [Look.BAR_ROW]. */
        val INBOX = Look.BAR_TILE
    }
}

/**
 * The brackets that join each caption to its group's buttons, where [BarLayout] put them: two thin curved lines from
 * beside the caption's letters out and down over the group's first and last buttons, just above their icons, each over a
 * wider dark line as its halo. Drawn over the bar; a drawing, it takes no touch. None while a caption is hidden.
 */
private class Brackets(
    look: Look,
) {
    /** Each caption with its bracket, if it has one. */
    var lines: List<Pair<TextView, BarBracket?>> = emptyList()

    private val halo = look.barLine(halo = true)
    private val line = look.barLine()
    private val path = Path()

    /** Draws the brackets on [canvas], the bar's, from its bottom [row]'s top-left corner. */
    fun draw(
        canvas: Canvas,
        row: View,
    ) {
        path.reset()
        val x = row.left.toFloat()
        val y = row.top.toFloat()

        fun arm(arm: BarArm) {
            path.moveTo(x + arm.start.x, y + arm.start.y)
            path.quadTo(x + arm.bend.x, y + arm.bend.y, x + arm.end.x, y + arm.end.y)
        }
        for ((caption, bracket) in lines) {
            if (bracket == null || caption.visibility != View.VISIBLE) continue
            arm(bracket.left)
            arm(bracket.right)
        }
        canvas.drawPath(path, halo)
        canvas.drawPath(path, line)
    }
}
