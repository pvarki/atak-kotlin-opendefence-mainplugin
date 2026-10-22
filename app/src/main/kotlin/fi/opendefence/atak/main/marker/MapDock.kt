package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import fi.opendefence.atak.main.core.bar.BarGroup
import fi.opendefence.atak.main.core.bar.BarLayout
import fi.opendefence.atak.main.core.bar.BarPlace
import fi.opendefence.atak.main.core.bar.Box

/**
 * One column of chips and cards at the bottom centre of the map, above ATAK's own bottom corners, in [Slot] order and
 * 8 dp apart, and the banner at the top, under ATAK's toolbar. The thumb bar goes in the map's bottom-left corner, where
 * [BarLayout] places it; while it is on the map, shown or hidden, the column stacks just above it where they would
 * overlap, so nothing moves as it hides. The layer around them lets every other touch through to the map, so pans and
 * zooms leave them in place. Each slot holds one view at a time; the layer is on the map only while one does, or the bar
 * is.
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
     * The thumb bar, its [box], which it shows and hides itself: the [inbox] and the [groups]' captions on its top row,
     * over the groups' buttons on its bottom [row]. [selfBoxInCorner] tells whether ATAK's self box is in the map's
     * bottom-right corner, which the bar keeps clear of, read at each layout; [rows] is told at each whether the bar has
     * one row, the Inbox at its left end, and [laidOut] runs after each, for the bar to show which of its buttons is open.
     */
    class Bar(
        val box: View,
        val inbox: View,
        val row: View,
        val groups: List<Group>,
        val selfBoxInCorner: () -> Boolean,
        val rows: (one: Boolean) -> Unit,
        val laidOut: () -> Unit,
    )

    /** A group of the bar's bottom row: its [buttons], left to right, and its [caption] on the top row, if any. */
    class Group(
        val buttons: List<View>,
        val caption: View?,
    )

    // The map's size changed, as on a rotation or with an ATAK pane open, or the bar came or went: each wide card takes
    // the new width, and the bar and the cards their new places.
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

    /** A map card's width: the map less a margin, at most 400 dp. */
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

    // Where BarLayout puts the bar and the cards on the map as it is now, with the bar's buttons and captions and the
    // column as big as they need.
    private fun layout(): BarPlace {
        val host = look.mapHost()
        val bar = bar
        val captions = bar?.groups?.mapNotNull { it.caption }.orEmpty()
        val parts = listOfNotNull(bar?.row, bar?.inbox, column) + captions
        parts.forEach { it.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED) }

        fun group(
            buttons: List<View>,
            caption: View? = null,
        ) = BarGroup(
            buttons.map { look.dpToHold(it.measuredWidth) },
            buttons.map { BarLayout.least(look.dpToHold(it.minimumWidth)) },
            caption?.let { look.dpToHold(it.measuredWidth) },
        )
        return BarLayout.place(
            look.dpOf(host?.width ?: 0),
            group(listOfNotNull(bar?.inbox)),
            bar?.groups.orEmpty().map { group(it.buttons, it.caption) },
            bar?.row?.let { look.dpToHold(it.measuredHeight) } ?: 0,
            captions.firstOrNull()?.let { look.dpToHold(it.measuredHeight) } ?: 0,
            column?.let { look.dpToHold(it.measuredWidth) } ?: 0,
            bar?.selfBoxInCorner?.invoke() ?: true,
            host?.let(::handle),
        )
    }

    // The handle of an ATAK pane open under the map, which ATAK shows at the middle of the map's bottom edge.
    private fun handle(host: ViewGroup): Box? {
        val handle = host.findViewById<View>(com.atakmap.app.R.id.sidepanehandle_background_portrait) ?: return null
        if (handle.visibility != View.VISIBLE || handle.parent !== host) return null
        return Box(
            look.dpOf(handle.left),
            look.dpOf(host.height - handle.bottom),
            look.dpToHold(handle.right),
            look.dpToHold(host.height - handle.top),
        )
    }

    // The bar in its place; the column where its place leaves it.
    private fun place(
        layer: FrameLayout,
        column: LinearLayout,
    ) {
        val place = layout()
        val params = column.layoutParams as? FrameLayout.LayoutParams
        if (params != null && params.bottomMargin != look.dp(place.cards)) {
            params.bottomMargin = look.dp(place.cards)
            column.layoutParams = params
        }
        val bar = bar ?: return
        bar.rows(place.oneRow)
        bar.row.layoutParams = LinearLayout.LayoutParams(look.dp(place.width), ViewGroup.LayoutParams.WRAP_CONTENT)
        bar.groups.zip(place.captions).forEach { (group, start) ->
            val caption = group.caption ?: return@forEach
            (caption.layoutParams as? FrameLayout.LayoutParams)?.let {
                it.marginStart = look.dp(start ?: 0)
                caption.layoutParams = it
            }
        }
        val corner =
            FrameLayout
                .LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START)
                .apply { bottomMargin = look.dp(place.bottom) }
        if (bar.box.parent == null) layer.addView(bar.box, corner) else bar.box.layoutParams = corner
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
