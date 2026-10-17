package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * One column of chips and cards at the bottom centre of the map, above ATAK's own bottom corners, in [Slot] order and
 * 8 dp apart. The layer around it lets every other touch through to the map, so pans and zooms leave it in place.
 * Each slot holds one view at a time; the layer is on the map only while one does.
 */
internal class MapDock(
    private val context: Context,
    private val look: Look,
) {
    /** The dock's places, top to bottom. */
    enum class Slot { CARD, HANDOFF, SIGHT }

    private val views = mutableMapOf<Slot, View>()

    // Made on first use, on the view thread, and kept: the layer goes on and off the map.
    private var column: LinearLayout? = null
    private var layer: FrameLayout? = null

    /** Puts [view] in [slot], in place of what was there. */
    fun show(
        slot: Slot,
        view: View,
    ) {
        views[slot] = view
        render()
    }

    fun clear(slot: Slot) {
        if (views.remove(slot) != null) render()
    }

    /** Clears [slot] only while it still holds [view], e.g. when a card's time is up. */
    fun clear(
        slot: Slot,
        view: View,
    ) {
        if (views[slot] === view) clear(slot)
    }

    fun holds(slot: Slot): Boolean = slot in views

    /** Takes the dock off the map: nothing of a stopped plugin stays on it. */
    fun stop() {
        views.clear()
        render()
    }

    /** A one-line card, as the pen's hint: [text], and a button [action] when there is one. */
    fun card(
        text: String,
        action: String? = null,
        onAction: () -> Unit = {},
    ): View =
        LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = look.dp(TARGET_DP)
            background = look.card()
            setPadding(look.dp(14), look.dp(4), look.dp(if (action == null) 14 else 4), look.dp(4))
            addView(
                TextView(context).apply {
                    this.text = text
                    textSize = 15f // sp
                    setTextColor(Color.WHITE)
                    maxLines = 1
                },
            )
            if (action != null) {
                val params =
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginStart = look.dp(GAP_DP)
                    }
                addView(look.chip(action, onAction, Look.Kind.STRONG), params)
            }
        }

    private fun render() {
        val column = column ?: if (views.isEmpty()) return else LinearLayout(context).also(::build)
        column.removeAllViews()
        Slot.entries.mapNotNull { views[it] }.forEachIndexed { index, view ->
            (view.parent as? ViewGroup)?.removeView(view)
            val params =
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    if (index > 0) topMargin = look.dp(GAP_DP)
                }
            column.addView(view, params)
        }
        val shown = layer ?: return
        if (views.isEmpty()) {
            (shown.parent as? ViewGroup)?.removeView(shown)
        } else if (shown.parent == null) {
            look.mapHost()?.addView(shown, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    private fun build(column: LinearLayout) {
        column.orientation = LinearLayout.VERTICAL
        this.column = column
        layer =
            FrameLayout(context).apply {
                val params =
                    FrameLayout
                        .LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
                        ).apply { bottomMargin = look.dp(MARGIN_DP) }
                addView(column, params)
            }
    }

    private companion object {
        const val MARGIN_DP = 96 // above the scale bar and the self-marker box
        const val GAP_DP = 8
        const val TARGET_DP = 44 // gloves
    }
}
