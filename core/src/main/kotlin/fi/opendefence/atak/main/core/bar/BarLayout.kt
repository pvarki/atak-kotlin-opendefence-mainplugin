package fi.opendefence.atak.main.core.bar

import fi.opendefence.atak.main.core.inbox.BadgeCount

/** A box on the map in px: from [left] to [right] of the map's left edge, from [bottom] to [top] above its bottom edge. */
data class Box(
    val left: Int,
    val bottom: Int,
    val right: Int,
    val top: Int,
)

/**
 * A group of buttons on the thumb bar's bottom row, in px: its [buttons] as wide as they need, and the narrowest each may
 * get with its name still at its full size ([least]).
 */
data class BarGroup(
    val buttons: List<Int>,
    val least: List<Int>,
)

/**
 * The thumb bar's parts as they measure, in px: the [inbox] in its tile, [tile] tall with the tile's edges, and at the
 * bottom row's size ([inboxInRow]); the [groups] of the bottom row, which is [row] tall with its edges; the first
 * [family] of the bottom row's buttons are the family plugins'.
 */
data class BarParts(
    val inbox: BarGroup,
    val inboxInRow: BarGroup,
    val groups: List<BarGroup>,
    val row: Int,
    val tile: Int,
    /** How many of the bottom row's buttons, from its left end, are the family plugins': the compact row leaves them out first. */
    val family: Int = 0,
)

/**
 * Where the thumb bar and the cards above it go on the map, in px. The bar sits at the map's left edge, [bottom] above
 * its bottom edge, its bottom row [width] wide; the cards' column is centred, [cards] above it. With no bar, the cards
 * sit [BarLayout.CARDS_DP] dp above the map's bottom edge.
 */
data class BarPlace(
    /** From the map's bottom edge to the bar's: 0, flush, unless ATAK keeps something there that the bar would cover. */
    val bottom: Int,
    /** The bottom row's width with its edges: as its buttons need, or less where they share a narrower room. */
    val width: Int,
    /** From the map's bottom edge to the cards' column. */
    val cards: Int,
    /** Each button's width on the bottom row, left to right: the Inbox's first in one row; only those the compact row keeps. */
    val widths: List<Int> = emptyList(),
    /** Whether the bar has one row, the Inbox at its left end: where two rows cannot sit flush. */
    val oneRow: Boolean = false,
    /**
     * In two rows, the width of the Inbox and of the bottom row's first button under it, alike, so the two stand on one
     * axis; 0 in one row, or with no bar.
     */
    val column: Int = 0,
    /** In two rows, from the bottom row's top edge to the Inbox's tile, a small gap; 0 in one row, or with no bar. */
    val rise: Int = 0,
    /** From the map's left edge to the bar's: 0, unless a short map would put the bar under ATAK's zoom buttons. */
    val left: Int = 0,
    /** In the compact row, how many of the family plugins' buttons it leaves out, the last first; 0 otherwise. */
    val dropped: Int = 0,
    /** Whether there is no bar: a compact row with no room beside the pane's handle for two buttons. */
    val hidden: Boolean = false,
)

/**
 * Where the cards' column goes on the map, in px: [bottom] above the map's bottom edge, its [left] edge from the map's
 * left edge and its wide cards [width] wide. [short] tells that the column did not fit between ATAK's toolbar and the
 * cards' usual place, so it stands lower and beside ATAK's left column instead of centred.
 */
data class ColumnPlace(
    val bottom: Int,
    val left: Int,
    val width: Int,
    val short: Boolean,
)

/**
 * The thumb bar's layout, in px as the screen lays it out, so nothing is rounded twice. The bar is fixed to the bottom
 * of the map, flush on its bottom edge and on ATAK's own bottom bar where ATAK shows one, and packed from its left edge,
 * in two rows. The bottom row holds the groups of buttons, left to right, as wide as they need; the top row holds only
 * the Inbox's tile, over the bottom row's first button, the two as wide as the wider. The tile sits just above the bottom
 * row. The rest of the bottom stays map. The same, upright or on its side, apart from the compact row below.
 *
 * It covers ATAK's scale bar in the map's bottom-left corner. It never covers ATAK's widgets in the bottom-right corner,
 * nor the other boxes it is given: the handle of an ATAK pane open under the map and ATAK's location-source line, which
 * the caller passes on its side, and upright only for the compact row, as it does the zoom buttons. It keeps a small
 * gap beside them, where its buttons may get narrower, each by the same amount but none so far that its name gets
 * smaller, so a row keeps one text size. Where two rows cannot sit flush beside them it has one row, the Inbox at its
 * left end, beside them where that row fits and else just above them. It has one row too while it is given a pane's
 * handle, and where the Inbox's tile would reach into the zoom buttons it is given above it, as on a map the phone on
 * its side makes short: a tap there would zoom the map. Upright, where a short map would put the rows under the zoom
 * buttons, the bar keeps its shape and starts to their right. The cards keep their centred place, and lift above a row
 * of the bar only when they would overlap it.
 *
 * Upright, while an ATAK pane sits under the map or its handle shows, the bar is one compact row instead: the Inbox at
 * its left end, flush on the map's bottom edge, which is then the pane's top edge, ending a gap before the handle and
 * never above or over it. Where its buttons do not all fit there with no name smaller, it leaves out the family plugins'
 * buttons, the last first; the Inbox and ODMain's own stay. Where even those do not fit, there is no bar until the pane
 * goes: a row never holds one button alone.
 *
 * Measured on two screens, 1080 × 2340 at 450 dpi with font scale 1.15, and 1080 × 2400 at 420 dpi:
 * - ATAK's self box in the corner, `bottom_right` (ATAK's default), is 58 dp tall with its 4 lines, and with an MGRS
 *   position and a short callsign 118 dp wide, its margin included;
 * - in `bottom_bar` and `none`, the self box is off the map, which ends above ATAK's bottom bar; ATAK's server icon
 *   takes the map's bottom-right corner, 20 dp;
 * - with an ATAK pane open under the map, ATAK lifts its corner widgets by about half its handle's height.
 *
 * ATAK's location-source line ("Network Signal Derived"), its zoom buttons and the pane's handle are not measured here:
 * the caller reads them from ATAK's layout as it is.
 *
 * Not covered: a self box much wider than the measured one, from a long callsign or another position format; the bar's
 * last button may then cover its left edge. A map so short that even one row reaches ATAK's zoom buttons, as at a much
 * larger font.
 */
object BarLayout {
    /** The band at the top of the map that ATAK's toolbar takes. */
    const val TOOLBAR_DP = 72

    /** Where the cards' column sits with no bar in its way: above the scale bar and the self box. */
    const val CARDS_DP = 96

    /** Between the bar's edge and its buttons. */
    const val INSET_DP = 2

    /** Between the Inbox's tile and the bottom row under it. */
    const val TILE_GAP_DP = 4

    // ATAK's self box in the map's bottom-right corner, `bottom_right`; `bottom_bar` and `none` keep it off the map.
    private const val SELF_BOX_DP = 58
    private const val SELF_BOX_WIDE_DP = 150 // the measured 118, with room for a longer callsign
    private const val SERVER_DP = 20 // ATAK's server icon in the bottom-right corner, with the self box off the map
    private const val CLEAR_DP = 6 // above and beside them
    private const val CARD_GAP_DP = 8
    private const val SIDE_GAP_DP = 8 // between ATAK's left column and a column that stands beside it
    private const val SIDE_EDGE_DP = 12 // between that column and the map's right edge
    private const val CARD_DP = 400
    private const val EDGES_DP = 24 // beside a card, both sides together
    private val OFF_THE_MAP = setOf("bottom_bar", "none")

    /**
     * The bar's place on a map [width] px wide, at [density] px to the dp: its [parts], null for no bar, under a cards'
     * column [column] px wide. [selfBoxInCorner] tells whether ATAK's self box sits in the map's bottom-right corner;
     * [handle] is the handle of an ATAK pane open under the map, [source] ATAK's location-source line and [zoom] its
     * zoom buttons at the map's left edge, their whole touch area, if ATAK shows them; [beside] is the same zoom buttons
     * upright, where the bar starts to their right if the rows would reach them. [compact] tells that, upright, an ATAK
     * pane sits under the map or its handle shows: the bar is then one compact row beside [handle], which the caller
     * passes upright only then.
     */
    fun place(
        width: Int,
        parts: BarParts?,
        column: Int,
        selfBoxInCorner: Boolean,
        handle: Box? = null,
        source: Box? = null,
        zoom: Box? = null,
        density: Float = 1f,
        beside: Box? = null,
        compact: Boolean = false,
    ): BarPlace {
        fun px(dp: Int) = (dp * density).toInt() // as the screen turns a dp into px

        val groups = parts?.groups.orEmpty()
        if (parts == null || width <= 0 || groups.all { it.buttons.isEmpty() }) return BarPlace(0, 0, px(CARDS_DP))
        val inset = px(INSET_DP)
        val lift = handle?.let { (it.top - it.bottom) / 2 } ?: 0
        val corner = if (selfBoxInCorner) px(SELF_BOX_WIDE_DP) to px(SELF_BOX_DP) else px(SERVER_DP) to px(SERVER_DP)
        val keepClear =
            listOfNotNull(Box(width - corner.first, lift, width, lift + corner.second + px(CLEAR_DP)), handle, source)

        // The bottom row's first button as wide as the Inbox, if that is wider, and the tile just above the row, as the row
        // lies at its full width.
        val under = groups.flatMap { it.buttons }
        val wide = listOf(maxOf(under.first(), parts.inbox.buttons.sum())) + under.drop(1)
        val wideLeast = groups.flatMap { it.least }.let { listOf(maxOf(it.first(), parts.inbox.least.sum())) + it.drop(1) }
        val gap = px(TILE_GAP_DP)
        val high = parts.row + gap + parts.tile

        // Upright on a short map, the rows reach ATAK's zoom buttons: the bar starts beside them instead. The compact row
        // reaches them only where its one row does.
        val reach = if (compact) parts.row else high
        val lead = if (compact) parts.inboxInRow.buttons.sum() else wide.first()
        val left = if (beside != null && beside.bottom < reach && beside.left < lead + 2 * inset) beside.right + px(CLEAR_DP) else 0

        // The first thing in the way of a row [height] px tall at [at] px up, the leftmost, and the room for buttons before
        // it, a gap from it.
        fun blocker(
            at: Int,
            height: Int,
        ) = keepClear.filter { it.bottom < at + height && it.top > at }.minByOrNull { it.left }

        fun room(
            at: Int,
            height: Int,
        ) = (blocker(at, height)?.let { it.left - px(CLEAR_DP) } ?: width) - left - 2 * inset

        // A bar [height] tall over the [buttons] of its bottom row: up past the first thing in its way, until the row
        // fits beside whatever is still there, a gap from it; how far up, and the buttons' widths there.
        fun fit(
            buttons: List<Int>,
            least: List<Int>,
            height: Int,
        ): Pair<Int, List<Int>> {
            fun widths(at: Int) = squeeze(buttons, room(at, height))?.takeIf { it.zip(least).all { (button, floor) -> button >= floor } }
            val levels = generateSequence(0) { blocker(it, height)?.top }
            val bottom = levels.firstOrNull { widths(it) != null } ?: levels.last()
            // A map too narrow for it: the bar at the map's width.
            return bottom to (widths(bottom) ?: squeeze(buttons, width - left - 2 * inset) ?: buttons)
        }

        // The bar laid out: its bottom row [bottom] px up with buttons [widths] wide, and the cards above each part of it
        // their column would overlap, the bottom row and the tile.
        fun laid(
            bottom: Int,
            widths: List<Int>,
            oneRow: Boolean,
            dropped: Int,
        ): BarPlace {
            val columnWidth = if (oneRow) 0 else widths.first()
            val rise = if (oneRow) 0 else gap
            val barWidth = widths.sum() + 2 * inset
            val edge = (width - column) / 2
            val rowTop = bottom + parts.row
            val tops =
                listOfNotNull(
                    rowTop.takeIf { left + barWidth > edge },
                    (rowTop + rise + parts.tile).takeIf { !oneRow && left + columnWidth + 2 * inset > edge },
                )
            val cards = maxOf(px(CARDS_DP), (tops.maxOrNull() ?: 0) + px(CARD_GAP_DP))
            return BarPlace(bottom, barWidth, cards, widths, oneRow, columnWidth, rise, left, dropped)
        }

        // Upright with an ATAK pane under the map, or its handle shown: one compact row, flush, ending a gap before the
        // handle, never above it.
        if (compact) {
            val row = listOf(parts.inboxInRow) + groups
            val buttons = row.flatMap { it.buttons }
            val family = parts.family.coerceIn(0, buttons.size - 1)
            val (dropped, widths) =
                compactRow(buttons, row.flatMap { it.least }, family, room(0, parts.row))
                    ?: return BarPlace(0, 0, px(CARDS_DP), hidden = true)
            return laid(0, widths, true, dropped)
        }

        // Two rows where they sit flush, with no pane open and under ATAK's zoom buttons. Else one row.
        val two = fit(wide, wideLeast, high)
        val underZoom = zoom != null && zoom.left < wide.first() + 2 * inset && zoom.bottom < high
        val oneRow = handle != null || two.first > 0 || underZoom
        val row = if (oneRow) listOf(parts.inboxInRow) + groups else groups
        val (bottom, widths) = if (oneRow) fit(row.flatMap { it.buttons }, row.flatMap { it.least }, parts.row) else two
        return laid(bottom, widths, oneRow, 0)
    }

    /** A wide card's width on a map [width] px wide, at [density] px to the dp: 400 dp, or the map less 12 dp each side. */
    fun card(
        width: Int,
        density: Float = 1f,
    ): Int {
        val most = (CARD_DP * density).toInt()
        return if (width <= 0) most else (width - (EDGES_DP * density).toInt()).coerceIn(0, most)
    }

    /**
     * The cards' column, [tall] px tall, on a map [width] × [height] px at [density] px to the dp, with the thumb bar
     * having put [cards] px above the map's bottom edge as its usual place. When the column fits between ATAK's toolbar
     * and [cards] it stays there, centred, its wide cards as wide as [card] says. When it does not, as on a map a pane
     * open under it leaves short, it stands as low as it must to end under the toolbar, a gap right of ATAK's left
     * column [side] (the compass, lock-on-self and zoom buttons) where ATAK shows it, its wide cards as wide as the map
     * leaves them, at most [card]'s width. Where and how wide do not depend on [tall].
     */
    fun column(
        width: Int,
        height: Int,
        tall: Int,
        cards: Int,
        side: Box?,
        density: Float = 1f,
    ): ColumnPlace {
        fun px(dp: Int) = (dp * density).toInt() // as the screen turns a dp into px

        val most = card(width, density)
        val centred = (width - most) / 2
        val free = height - px(TOOLBAR_DP)
        if (height <= 0 || tall <= free - cards) return ColumnPlace(cards, centred, most, false)
        val left = side?.let { it.right + px(SIDE_GAP_DP) } ?: centred
        val room = width - left - px(SIDE_EDGE_DP)
        return ColumnPlace(maxOf(0, free - tall), left, minOf(most, room).coerceAtLeast(0), true)
    }

    // The buttons narrower alike, the first ones by a pixel more, as a row of buttons of one weight shares a shortfall,
    // to fill [room]; as they are where they fit, and null where they could not get narrow enough to fit at all.
    private fun squeeze(
        buttons: List<Int>,
        room: Int,
    ): List<Int>? {
        val short = buttons.sum() - room
        if (short <= 0) return buttons
        val widths = buttons.mapIndexed { index, button -> button - short / buttons.size - (if (index < short % buttons.size) 1 else 0) }
        return widths.takeIf { it.all { width -> width > 0 } }
    }

    // The compact row's [buttons], the Inbox first, then [family] family plugins' buttons, then ODMain's own, in [room]
    // px: how many of the family's it leaves out, the last first, and the widths of those it keeps, none narrower than
    // its [least]; null where fewer than two would stay.
    private fun compactRow(
        buttons: List<Int>,
        least: List<Int>,
        family: Int,
        room: Int,
    ): Pair<Int, List<Int>>? {
        for (dropped in 0..family) {
            val keep = 1 + family - dropped
            val kept = buttons.take(keep) + buttons.drop(1 + family)
            if (kept.size < 2) return null
            val floors = least.take(keep) + least.drop(1 + family)
            val widths = squeeze(kept, room)?.takeIf { it.zip(floors).all { (button, floor) -> button >= floor } }
            if (widths != null) return dropped to widths
        }
        return null
    }

    /** Whether ATAK's `self_coord_info_display` [value] puts its self box in the map's corner; unknown values do. */
    fun selfBoxInCorner(value: String?): Boolean = value !in OFF_THE_MAP

    /** A badge's words for [count]: the count up to the Inbox's most, or none for 0 or less. */
    fun badge(count: Int): String? = if (count > 0) minOf(count, BadgeCount.MAX).toString() else null
}
