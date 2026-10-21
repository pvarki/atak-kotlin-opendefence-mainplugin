package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import fi.opendefence.atak.main.core.bar.BarLayout
import fi.opendefence.atak.main.core.bar.BarPlace

/**
 * One column of chips and cards at the bottom centre of the map, above ATAK's own bottom corners, in [Slot] order and
 * 8 dp apart, and the banner at the top, under ATAK's toolbar. The thumb bar goes under the column, or on its side at
 * the right edge, where [BarLayout] places it; while it is on the map, shown or hidden, the column stacks just above
 * a row, and the column and banner keep to the room beside a rail, so nothing moves as it hides. The layer around them
 * lets every other touch through to the map, so pans and zooms leave them in place. Each slot holds one view at a time;
 * the layer is on the map only while one does, or the bar is.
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
    private var bar: Bar? = null

    /**
     * The thumb bar: its [box] of buttons, which it shows and hides itself. [selfBoxInCorner] tells whether ATAK's self
     * box is in the map's bottom-right corner, which the bar keeps clear of, read at each layout; [laidOut] runs after
     * each, for the bar to show which of its buttons is open.
     */
    class Bar(
        val box: LinearLayout,
        val selfBoxInCorner: () -> Boolean,
        val laidOut: () -> Unit,
    )

    // The map's size changed, as on a rotation or with an ATAK pane open, or the bar came or went: each wide card takes
    // the new width, and the bar its new place.
    private val relay =
        object : Runnable {
            override fun run() {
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

    /** A map card's width: the map less a margin, at most 400 dp, and clear of the bar on its side. */
    fun cardWidth(): Int = look.dp(layout().card)

    /** Puts the thumb [bar] on the map, in place of the one there; null takes it off. */
    fun bar(bar: Bar?) {
        this.bar?.box?.let { (it.parent as? ViewGroup)?.removeView(it) }
        this.bar = bar
        relay.run()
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
        bar(null)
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
        val empty = views.isEmpty() && bar == null
        val column = column ?: if (empty) return else LinearLayout(context).also(::build)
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
        place(shown, column)
        if (empty) {
            (shown.parent as? ViewGroup)?.removeView(shown)
        } else if (shown.parent == null) {
            look.mapHost()?.addView(shown, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        bar?.laidOut?.invoke()
    }

    // Where BarLayout puts the bar and the cards on the map as it is now, with the bar's buttons as tall as they are.
    private fun layout(): BarPlace {
        val host = look.mapHost()
        val box = bar?.box
        val content =
            box?.let { buttons ->
                (0 until buttons.childCount).maxOfOrNull {
                    val button = buttons.getChildAt(it)
                    button.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
                    look.dpToHold(button.measuredHeight)
                }
            } ?: 0
        return BarLayout.place(
            look.dpOf(host?.width ?: 0),
            look.dpOf(host?.height ?: 0),
            box?.childCount ?: 0,
            content,
            look.landscape(),
            bar?.selfBoxInCorner?.invoke() ?: true,
        )
    }

    // The bar in its place, its buttons in a row or a rail; the column and banner where its place leaves them.
    private fun place(
        layer: FrameLayout,
        column: LinearLayout,
    ) {
        val place = layout()
        margins(column, look.dp(place.cards), look.dp(place.cardsEnd))
        banner?.let { margins(it, null, look.dp(place.cardsEnd)) }
        val bar = bar?.box ?: return
        bar.orientation = if (place.rail) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        val button = look.dp(place.button)
        for (i in 0 until bar.childCount) {
            bar.getChildAt(i).layoutParams =
                if (place.rail) {
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, button)
                } else {
                    LinearLayout.LayoutParams(0, button, 1f)
                }
        }
        val params =
            FrameLayout
                .LayoutParams(
                    look.dp(place.width),
                    look.dp(place.height),
                    Gravity.BOTTOM or if (place.rail) Gravity.END else Gravity.CENTER_HORIZONTAL,
                ).apply {
                    bottomMargin = look.dp(place.bottom)
                    if (place.rail) marginEnd = look.dp(place.side)
                }
        if (bar.parent == null) layer.addView(bar, params) else bar.layoutParams = params
    }

    // [view]'s margins from the layer's [bottom], if set, and end edges, changed only when they differ.
    private fun margins(
        view: View,
        bottom: Int?,
        end: Int,
    ) {
        val params = view.layoutParams as? FrameLayout.LayoutParams ?: return
        if (params.marginEnd == end && (bottom == null || params.bottomMargin == bottom)) return
        params.marginEnd = end
        bottom?.let { params.bottomMargin = it }
        view.layoutParams = params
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
                    post(relay) // after this layout pass
                }
            }.apply {
                val bottom =
                    FrameLayout
                        .LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
                        ).apply {
                            bottomMargin = look.dp(BarLayout.CARDS_DP)
                            topMargin = look.dp(BarLayout.TOOLBAR_DP) // a card taller than the map stays under ATAK's toolbar
                        }
                addView(column, bottom)
                val top =
                    FrameLayout
                        .LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            Gravity.TOP or Gravity.CENTER_HORIZONTAL,
                        ).apply { topMargin = look.dp(BarLayout.TOOLBAR_DP) }
                addView(banner, top)
            }
    }

    private companion object {
        const val GAP_DP = 8
        const val TARGET_DP = 44 // gloves
    }
}
