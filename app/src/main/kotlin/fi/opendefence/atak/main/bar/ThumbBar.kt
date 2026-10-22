package fi.opendefence.atak.main.bar

import android.content.Context
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import fi.opendefence.atak.main.core.bar.BarLayout
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MapDock
import fi.opendefence.atak.main.marker.MarkerEngine

/**
 * ODMain's thumb bar: ODMain's tools within a thumb's reach, as a modern app's bottom bar rather than
 * in ATAK's toolbar style, each an icon over its name. It is on the map at all times, except while draw mode, the pen,
 * the fire editor or a sheet has the screen ([busy]). Each button does what its toolbar button does, and the one whose
 * tool is open on the map shows in the accent colour. The Inbox is alone on the top row; the bottom row starts with the
 * family plugins' buttons ([providers]), then ODMain's groups, each under its caption, if it has one. Where the bar
 * cannot sit flush, the Inbox joins the bottom row's left end. The dock places it; it reads nothing and sends nothing.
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
        internal val parts = engine.look.barButton(name, icon) { if (SystemClock.uptimeMillis() - shownAt >= Look.TAP_GUARD_MS) tap() }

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
            background = engine.look.bar()
            isClickable = true
            setPadding(inset, inset, inset, 0)
        }
    private val upper = FrameLayout(context)
    private val box =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(upper)
            addView(row)
        }
    private var inbox: Button? = null
    private var own: List<Group> = emptyList()
    private var providers: List<Button> = emptyList()
    private var buttons: List<Button> = emptyList()
    private var started = false
    private var shownAt = 0L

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

    // Each button as wide as it needs, all narrower alike where the dock gives the bottom row less room; laid out again
    // by the dock.
    private fun fill() {
        val inbox = inbox ?: return
        val groups = (listOf(Group(null, providers)) + own).filter { it.buttons.isNotEmpty() }
        buttons = listOf(inbox) + groups.flatMap { it.buttons }
        row.removeAllViews()
        upper.removeAllViews()
        upper.addView(tile, corner())
        groups.forEach { group ->
            group.buttons.forEach { row.addView(it.parts.view, cell()) }
            group.label?.let { upper.addView(it, corner().apply { bottomMargin = engine.look.dp(BarLayout.CAPTION_RISE_DP) }) }
        }
        refresh()
        val docked = groups.map { group -> MapDock.Group(group.buttons.map { it.parts.view }, group.label) }
        engine.dock.bar(MapDock.Bar(box, inbox.parts.view, row, docked, selfBoxInCorner, ::rows, ::tint))
    }

    // The Inbox alone in its tile on the top row, or at the bottom row's left end where the bar has [one] row.
    private fun rows(one: Boolean) {
        tile.visibility = if (one) View.GONE else View.VISIBLE
        val view = inbox?.parts?.view ?: return
        if (view.parent === (if (one) row else tile)) return
        (view.parent as? ViewGroup)?.removeView(view)
        if (one) row.addView(view, 0, cell()) else tile.addView(view, corner())
    }

    // A button's place on the bottom row; a view's in the bottom-left corner of the top row or of the tile.
    private fun cell() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, 1f)

    private fun corner() =
        FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START)

    private fun tint() = buttons.forEach { it.tint() }
}
