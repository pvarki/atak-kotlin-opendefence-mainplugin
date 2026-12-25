package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.core.bar.BannerLayout
import fi.opendefence.atak.main.core.bar.BarLayout
import fi.opendefence.atak.main.core.bar.BarParts
import fi.opendefence.atak.main.core.bar.BarPlace
import fi.opendefence.atak.main.core.bar.Box
import fi.opendefence.atak.main.core.bar.ColumnPlace
import java.lang.ref.WeakReference

/**
 * One column of chips and cards at the bottom centre of the map, above ATAK's own bottom corners, in [Slot] order and
 * 8 dp apart, and the banner at the top, under ATAK's toolbar and clear of ATAK's column of compass, lock-on-self and
 * zoom buttons at the map's left edge, where [BannerLayout] places it. The thumb bar goes in the map's bottom-left
 * corner, where [BarLayout] places it, clear of the ATAK views passed to it as they are now; upright, while an ATAK
 * pane sits under the map or its handle shows, as one compact row beside the handle; while it is on the map, shown or
 * hidden, the column stacks just above it where they would overlap, so nothing moves as it hides. The layer around them
 * lets every other touch through to the map, so pans and zooms leave them in place. Each slot holds one view at a time;
 * the layer is on the map only while one does, or the bar is. A column too tall for the room between ATAK's toolbar and
 * its usual place, as on a map a pane open leaves short, stands lower and to the right of ATAK's left column, its wide
 * cards as wide as that leaves them, and in front of the bar, where [BarLayout.column] places it.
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

    // The width the column's wide cards have while the column stands beside ATAK's left column; null at their own width.
    private var narrow: Int? = null

    // Made on first use, on the view thread, and kept: the layer goes on and off the map.
    private var column: LinearLayout? = null
    private var banner: LinearLayout? = null
    private var layer: FrameLayout? = null
    private var bar: Bar? = null

    /**
     * The thumb bar, its [box], which it shows and hides itself: its [parts] as they measure now, read at each layout
     * and changing nothing on it. [selfBoxInCorner] tells whether ATAK's self box is in the map's bottom-right corner,
     * which the bar keeps clear of, read at each layout; [placed] is told after each where BarLayout put its parts, for
     * the bar to lay them out so and show which of its buttons is open.
     */
    class Bar(
        val box: View,
        val parts: () -> BarParts?,
        val selfBoxInCorner: () -> Boolean,
        val placed: (BarPlace) -> Unit,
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

    // ATAK's location-source line, zoom buttons and left column where the bar and the banner were last placed, to place
    // them again when ATAK shows, moves or hides them.
    private var atak: List<Box?> = emptyList()
    private val source = Found(com.atakmap.app.R.id.gps_source)
    private val zoom = Found(com.atakmap.app.R.id.tak_nav_zoom)
    private val side = Found(com.atakmap.app.R.id.side_layout)
    private val parent = Found(com.atakmap.app.R.id.map_parent)

    // The handle of a pane open under the map, or pulled down, where the bar was last placed, to place it again when it
    // goes: closing a pulled-down pane takes the handle away without the map changing size.
    private var handled: Box? = null

    // After each layout of ATAK's window: the location-source line, the zoom buttons and a pane's handle come and go
    // without the map changing size.
    private val watch =
        object : ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                val host = look.mapHost() ?: return
                if ((bar != null || views.keys.any { it.top }) && (atak(host) != atak || handle(host) != handled)) layer?.post(relay)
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
    fun cardWidth(): Int = BarLayout.card(look.mapHost()?.width ?: 0, look.density)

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
        layer?.removeCallbacks(relay) // a relay queued before the stop never runs
        views.clear()
        bar(null)
    }

    /** A card, as the pen's hint: [text], on up to three lines, and a button [action] when there is one. */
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
                    maxLines = 3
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
                // A wide banner as wide as its place, which BannerLayout sets.
                val width = widths[slot]?.let { if (top) ViewGroup.LayoutParams.MATCH_PARENT else narrow ?: it }
                val params =
                    LinearLayout
                        .LayoutParams(
                            width ?: ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply {
                            gravity = Gravity.CENTER_HORIZONTAL
                            if (index > 0) topMargin = look.dp(GAP_DP)
                        }
                box?.addView(view, params)
            }
        }
        val shown = layer ?: return
        val place = place(shown, column)
        if (empty) {
            (shown.parent as? ViewGroup)?.removeView(shown)
        } else if (shown.parent == null) {
            look.mapHost()?.addView(shown, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        bar?.placed?.invoke(place)
    }

    // Where BarLayout puts the bar and the cards on the map as it is now, with ATAK's [atak] views where they are and
    // the [handle] of a pane under the map: the bar's parts and the column as big as they need. It changes nothing on the
    // screen.
    private fun layout(
        atak: List<Box?>,
        handle: Box?,
    ): BarPlace {
        val host = look.mapHost()
        // Upright the bar keeps clear of ATAK's widgets in the bottom-right corner, in one row where two cannot sit beside
        // them. While an ATAK pane sits under the map, or its handle shows, it is one compact row on the map's bottom
        // edge, beside the handle: ATAK shrinks the map to the pane's top edge. Upright it stays where it is over the
        // location-source line in ATAK's bottom strip. Only on its side, where the map is short, does it keep clear of
        // that line and of a pane's handle by lifting, and keep under the zoom buttons. On its side is the phone's, not
        // the map's: a pane open upright leaves the map wider than tall. Upright on a short map, where its rows would lie
        // under the zoom buttons, it starts beside them.
        val screen = MapView.getMapView()?.resources?.configuration
        val turned = screen != null && screen.screenWidthDp > screen.smallestScreenWidthDp
        val compact = !turned && host != null && (handle != null || paneUnder(host))
        return BarLayout.place(
            host?.width ?: 0,
            bar?.parts?.invoke(),
            across(),
            bar?.selfBoxInCorner?.invoke() ?: true,
            handle,
            atak.getOrNull(0)?.takeIf { turned },
            atak.getOrNull(1)?.takeIf { turned },
            look.density,
            atak.getOrNull(1)?.takeUnless { turned },
            compact = compact,
        )
    }

    // What ATAK shows on the map that the bar and the banner keep clear of, read from ATAK's layout as it is: its
    // location-source line, e.g. "Network Signal Derived", which ATAK shows on its side in the map's bottom-left corner
    // while the position is not from GPS; its zoom buttons at the map's left edge; and its column there, the compass,
    // the lock-on-self button and the zoom buttons as ATAK shows them. Each its whole touch area, and null while ATAK
    // does not show it.
    private fun atak(host: ViewGroup): List<Box?> = listOf(source, zoom, side).map { it.box(host) }

    // An ATAK view the bar or the banner keeps clear of, by its [id]: found once in ATAK's window and held loosely, found
    // again only when ATAK has let it go or taken it off the window. `map_parent` is the exception: nothing keeps clear
    // of it, and [paneUnder] only reads its bottom edge to detect a pane.
    private inner class Found(
        private val id: Int,
    ) {
        private var found: WeakReference<View>? = null

        // The view in px from the map's left and bottom edges, while it is on the screen.
        fun box(host: ViewGroup): Box? {
            val view =
                found?.get()?.takeIf { it.isAttachedToWindow }
                    ?: host.rootView.findViewById<View>(id)?.also { found = WeakReference(it) }
                    ?: return null
            if (!view.isShown || view.width <= 0 || view.height <= 0) return null
            val map = IntArray(2).also(host::getLocationInWindow)
            val at = IntArray(2).also(view::getLocationInWindow)
            val left = at[0] - map[0]
            val top = at[1] - map[1]
            return Box(left, host.height - top - view.height, left + view.width, host.height - top)
        }
    }

    // The handle of an ATAK pane open under the map, which ATAK shows at the middle of the map's bottom edge.
    private fun handle(host: ViewGroup): Box? {
        val handle = host.findViewById<View>(com.atakmap.app.R.id.sidepanehandle_background_portrait) ?: return null
        if (handle.visibility != View.VISIBLE || handle.parent !== host) return null
        return Box(handle.left, host.height - handle.bottom, handle.right, host.height - handle.top)
    }

    // Whether an ATAK pane sits under the map: upright, ATAK shrinks the map to the pane's top edge inside its map_parent,
    // which keeps its height, so map_parent reaches below the map's bottom edge.
    private fun paneUnder(host: ViewGroup): Boolean = (parent.box(host)?.bottom ?: 0) < 0

    // The bar in its place, the column where its place leaves it and the banner in its own; where the bar is.
    private fun place(
        layer: FrameLayout,
        column: LinearLayout,
    ): BarPlace {
        val host = look.mapHost()
        val atak = host?.let(::atak).orEmpty()
        this.atak = atak
        val handle = host?.let(::handle)
        handled = handle
        val place = layout(atak, handle)
        if (host != null) banner?.let { placeBanner(it, host, atak, place.cards) }
        val spot = host?.let { fitColumn(it, column, place.cards, atak.getOrNull(2)) }
        val params = column.layoutParams as? FrameLayout.LayoutParams
        val lower = spot != null && spot.short
        val bottom = spot?.bottom ?: place.cards
        val gravity = Gravity.BOTTOM or if (lower) Gravity.START else Gravity.CENTER_HORIZONTAL
        val start = if (spot != null && lower) spot.left else 0
        if (params != null && (params.bottomMargin != bottom || params.gravity != gravity || params.marginStart != start)) {
            params.bottomMargin = bottom
            params.gravity = gravity
            params.marginStart = start
            column.layoutParams = params
        }
        val box = bar?.box ?: return place
        val corner =
            FrameLayout
                .LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START)
                .apply {
                    bottomMargin = place.bottom
                    marginStart = place.left
                }
        val now = box.layoutParams as? FrameLayout.LayoutParams
        if (box.parent == null) {
            layer.addView(box, corner)
        } else if (now?.bottomMargin != place.bottom || now.marginStart != place.left) {
            box.layoutParams = corner
        }
        // A column that stands lower can lie over the bar: its chips are in front of the bar, never under it.
        val over = layer.indexOfChild(column) > layer.indexOfChild(box)
        if (lower && !over) {
            column.bringToFront()
        } else if (!lower && over) {
            banner?.bringToFront()
            box.bringToFront()
        }
        return place
    }

    // How wide the column is across, at the cards' own width: the widest of its wide cards, and of the views that take what
    // they need.
    private fun across(): Int =
        Slot.entries.filter { !it.top && it in views }.maxOfOrNull { slot ->
            val view = views.getValue(slot)
            if (slot in widths) {
                cardWidth()
            } else {
                view.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
                view.measuredWidth
            }
        } ?: 0

    // How tall the column is with its wide cards [wide] px wide.
    private fun tall(wide: Int): Int =
        Slot.entries
            .filter { !it.top && it in views }
            .mapIndexed { index, slot ->
                val view = views.getValue(slot)
                val open = View.MeasureSpec.UNSPECIFIED
                view.measure(if (slot in widths) View.MeasureSpec.makeMeasureSpec(wide, View.MeasureSpec.EXACTLY) else open, open)
                view.measuredHeight + if (index > 0) look.dp(GAP_DP) else 0
            }.sum()

    // Where the column goes, [cards] px above the map's bottom edge if it fits there, else lower and beside ATAK's [side]
    // column; and its wide cards at the width that place gives them, now.
    private fun fitColumn(
        host: ViewGroup,
        column: LinearLayout,
        cards: Int,
        side: Box?,
    ): ColumnPlace {
        var spot = BarLayout.column(host.width, host.height, tall(cardWidth()), cards, side, look.density)
        // Lower, the cards are narrower and so taller; where they stand and how wide does not depend on that.
        if (spot.short) spot = BarLayout.column(host.width, host.height, tall(spot.width), cards, side, look.density)
        val width = spot.width.takeIf { spot.short }
        narrow = width
        for ((slot, wide) in widths) {
            val view = views[slot]?.takeIf { it.parent === column } ?: continue
            val params = view.layoutParams as? LinearLayout.LayoutParams ?: continue
            if (params.width != (width ?: wide)) {
                params.width = width ?: wide
                view.layoutParams = params
            }
        }
        return spot
    }

    // The banner, as tall as it is at a wide card's width, under ATAK's toolbar and clear of ATAK's left column and of
    // the cards' column, which ends [cards] px above the map's bottom edge, where BannerLayout puts it.
    private fun placeBanner(
        banner: LinearLayout,
        host: ViewGroup,
        atak: List<Box?>,
        cards: Int,
    ) {
        if (banner.childCount == 0) return
        banner.measure(View.MeasureSpec.makeMeasureSpec(cardWidth(), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        val controls = listOfNotNull(atak.getOrNull(2))
        val spot = BannerLayout.place(host.width, host.height, banner.measuredHeight, controls, cards, look.density)
        val params = banner.layoutParams as? FrameLayout.LayoutParams ?: return
        if (params.width != spot.width || params.marginStart != spot.left || params.topMargin != spot.top) {
            params.width = spot.width
            params.marginStart = spot.left
            params.topMargin = spot.top
            banner.layoutParams = params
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
                    post(relay) // after this layout pass
                }

                override fun onAttachedToWindow() {
                    super.onAttachedToWindow()
                    viewTreeObserver.addOnGlobalLayoutListener(watch)
                }

                override fun onDetachedFromWindow() {
                    viewTreeObserver.removeOnGlobalLayoutListener(watch)
                    super.onDetachedFromWindow()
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
                            Gravity.TOP or Gravity.START,
                        ).apply { topMargin = look.dp(BarLayout.TOOLBAR_DP) } // BannerLayout places it once it holds a view
                addView(banner, top)
            }
    }

    private companion object {
        const val GAP_DP = 8
        const val TARGET_DP = 44 // gloves
    }
}
