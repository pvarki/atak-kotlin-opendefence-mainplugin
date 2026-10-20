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
 * 8 dp apart, and the banner at the top, under ATAK's toolbar. The layer around them lets every other touch through to
 * the map, so pans and zooms leave them in place. Each slot holds one view at a time; the layer is on the map only
 * while one does.
 */
internal class MapDock(
    private val context: Context,
    private val look: Look,
) {
    /** The dock's places, top to bottom; [top] is the banner's, under ATAK's toolbar. */
    enum class Slot(
        val top: Boolean = false,
    ) {
        BANNER(top = true),
        CARD,
        ITEM,
        MARK,
        SIGHT,
    }

    private val views = mutableMapOf<Slot, View>()
    private val widths = mutableMapOf<Slot, Int>()

    // Made on first use, on the view thread, and kept: the layer goes on and off the map.
    private var column: LinearLayout? = null
    private var banner: LinearLayout? = null
    private var layer: FrameLayout? = null

    // The map's width changed, as on a rotation: each wide card takes the new width.
    private val rewiden =
        object : Runnable {
            override fun run() {
                if (widths.isEmpty()) return
                for (slot in widths.keys.toList()) widths[slot] = cardWidth()
                render()
            }
        }

    /** Puts [view] in [slot], in place of what was there; [wide] makes it a map card as wide as the screen allows. */
    fun show(
        slot: Slot,
        view: View,
        wide: Boolean = false,
    ) {
        views[slot] = view
        if (wide) widths[slot] = cardWidth() else widths.remove(slot)
        render()
    }

    fun clear(slot: Slot) {
        widths.remove(slot)
        if (views.remove(slot) != null) render()
    }

    /** A map card's width: the screen less a margin, at most [CARD_DP]. */
    fun cardWidth(): Int =
        minOf(
            look.dp(CARD_DP),
            (look.mapHost()?.width ?: 0).takeIf { it > 0 }?.minus(look.dp(EDGE_DP)) ?: look.dp(CARD_DP),
        )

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
        listOf(column to false, banner to true).forEach { (box, top) ->
            box?.removeAllViews()
            Slot.entries.filter { it.top == top && it in views }.forEachIndexed { index, slot ->
                val view = views.getValue(slot)
                (view.parent as? ViewGroup)?.removeView(view)
                val params =
                    LinearLayout
                        .LayoutParams(
                            widths[slot] ?: ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply {
                            gravity = Gravity.CENTER_HORIZONTAL
                            if (index > 0) topMargin = look.dp(GAP_DP)
                        }
                box?.addView(view, params)
            }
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
        val banner = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        this.banner = banner
        layer =
            object : FrameLayout(context) {
                override fun onSizeChanged(
                    w: Int,
                    h: Int,
                    oldw: Int,
                    oldh: Int,
                ) {
                    super.onSizeChanged(w, h, oldw, oldh)
                    if (oldw != 0 && w != oldw) post(rewiden) // after this layout pass
                }
            }.apply {
                val bottom =
                    FrameLayout
                        .LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
                        ).apply {
                            bottomMargin = look.dp(MARGIN_DP)
                            topMargin = look.dp(TOOLBAR_DP) // a card taller than the map stays under ATAK's toolbar
                        }
                addView(column, bottom)
                val top =
                    FrameLayout
                        .LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            Gravity.TOP or Gravity.CENTER_HORIZONTAL,
                        ).apply { topMargin = look.dp(TOOLBAR_DP) }
                addView(banner, top)
            }
    }

    private companion object {
        const val MARGIN_DP = 96 // above the scale bar and the self-marker box
        const val TOOLBAR_DP = 72 // under ATAK's toolbar
        const val GAP_DP = 8
        const val TARGET_DP = 44 // gloves
        const val CARD_DP = 400
        const val EDGE_DP = 24
    }
}
