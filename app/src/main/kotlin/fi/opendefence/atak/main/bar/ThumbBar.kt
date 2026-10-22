package fi.opendefence.atak.main.bar

import android.content.Context
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import fi.opendefence.atak.main.core.bar.BarLayout
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.marker.MapDock
import fi.opendefence.atak.main.marker.MarkerEngine

/**
 * ODMain's thumb bar: ODMain's tools within a thumb's reach, as a modern app's bottom bar rather than
 * in ATAK's toolbar style, each an icon over its name. It is on the map at all times, except while draw mode, the pen,
 * the fire editor or a sheet has the screen ([busy]). Each button does what its toolbar button does, and the one whose
 * tool is open on the map shows in the accent colour. After ODMain's own come the family plugins' ([providers]). The
 * dock places it; it reads nothing and sends nothing.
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

    private val box =
        LinearLayout(context).apply {
            background = engine.look.bar()
            isBaselineAligned = false
            isClickable = true // a modern bar takes every touch on it, its edge too, so none reaches the map under it
            val inset = engine.look.dp(BarLayout.INSET_DP)
            setPadding(inset, inset, inset, inset)
        }
    private val docked = MapDock.Bar(box, selfBoxInCorner, ::tint)
    private var own: List<Button> = emptyList()
    private var providers: List<Button> = emptyList()
    private var buttons: List<Button> = emptyList()
    private var started = false
    private var shownAt = 0L

    /** Puts the bar on the map with ODMain's own [buttons], left to right. */
    fun start(buttons: List<Button>) {
        own = buttons
        started = true
        fill()
    }

    /** The family plugins' [buttons], after ODMain's own in the order they came: the bar takes them in its place. */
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

    // At most BarLayout.MAX_BUTTONS, each as wide as it needs, all narrower alike where the dock gives the bar less room;
    // laid out again by the dock.
    private fun fill() {
        buttons = (own + providers).take(BarLayout.MAX_BUTTONS)
        box.removeAllViews()
        buttons.forEach {
            box.addView(
                it.parts.view,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, 1f),
            )
        }
        refresh()
        engine.dock.bar(docked)
    }

    private fun tint() = buttons.forEach { it.tint() }
}
