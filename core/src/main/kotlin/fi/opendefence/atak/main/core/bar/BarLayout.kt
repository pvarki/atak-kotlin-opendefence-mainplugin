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
 * A caption's view, [width] × [height] px, and its text's ink in it, the pixels its letters cover: from [inkLeft] to
 * [inkRight] of the view's left edge, from [inkTop] below its top edge down to the text's [baseline].
 */
data class BarCaption(
    val width: Int,
    val height: Int,
    val inkLeft: Int,
    val inkTop: Int,
    val inkRight: Int,
    val baseline: Int,
)

/**
 * A group of buttons on the thumb bar's bottom row, in px: its [buttons] as wide as they need, the narrowest each may
 * get with its name still at its full size ([least]), and its [caption] on the line above the row, if it has one.
 */
data class BarGroup(
    val buttons: List<Int>,
    val least: List<Int>,
    val caption: BarCaption? = null,
)

/**
 * The thumb bar's parts as they measure, in px: the [inbox] in its tile, [tile] tall with the tile's edges, and at the
 * bottom row's size ([inboxInRow]); the [groups] of the bottom row, which is [row] tall with its edges, its buttons'
 * icons [icons] below its top edge.
 */
data class BarParts(
    val inbox: BarGroup,
    val inboxInRow: BarGroup,
    val groups: List<BarGroup>,
    val row: Int,
    val tile: Int,
    val icons: Int,
)

/** A point on the bar in px, from the bottom row's top-left corner: [y] is negative above the row. */
data class BarPoint(
    val x: Int,
    val y: Int,
)

/** One line of a caption's bracket: from [start], beside the caption's text, along to [bend] and curving down to [end]. */
data class BarArm(
    val start: BarPoint,
    val bend: BarPoint,
    val end: BarPoint,
)

/** The bracket that joins a caption to its group's buttons: a [left] line out to the first and a [right] to the last. */
data class BarBracket(
    val left: BarArm,
    val right: BarArm,
)

/** A caption's place, in px: its view's [left] edge from the bar's, and its bottom edge [rise] above the bottom row's. */
data class BarLabel(
    val left: Int,
    val rise: Int,
)

/**
 * Where the thumb bar and the cards above it go on the map, in px. The bar sits at the map's left edge, [bottom] above
 * its bottom edge, its bottom row [width] wide; the cards' column is centred, [cards] above it. With no bar, the cards
 * keep the place they had before it.
 */
data class BarPlace(
    /** From the map's bottom edge to the bar's: 0, flush, unless ATAK keeps something there that the bar would cover. */
    val bottom: Int,
    /** The bottom row's width with its edges: as its buttons need, or less where they share a narrower room. */
    val width: Int,
    /** From the map's bottom edge to the cards' column. */
    val cards: Int,
    /** A wide card's width: 400 dp, or the map less 12 dp each side. */
    val card: Int,
    /** Each button's width on the bottom row, left to right: the Inbox's first in one row. */
    val widths: List<Int> = emptyList(),
    /** Each group's caption, centred over its buttons; null for a group with none. */
    val captions: List<BarLabel?> = emptyList(),
    /** Each group's bracket, from its caption to its first and last buttons; null where none fits or shows. */
    val brackets: List<BarBracket?> = emptyList(),
    /** Whether the bar has one row, the Inbox at its left end: where two rows cannot sit flush. */
    val oneRow: Boolean = false,
    /**
     * In two rows, the width of the Inbox and of the bottom row's first button under it, alike, so the two stand on one
     * axis; 0 in one row, or with no bar.
     */
    val column: Int = 0,
    /**
     * In two rows, from the bottom row's top edge to the Inbox's tile: a small gap, or just past a caption the tile would
     * cover; 0 in one row, or with no bar.
     */
    val rise: Int = 0,
)

/**
 * The thumb bar's layout, in px as the screen lays it out, so nothing is rounded twice. The bar is fixed to the bottom
 * of the map, flush on its bottom edge and on ATAK's own bottom bar where ATAK shows one, and packed from its left edge,
 * in two rows. The bottom row holds the groups of buttons, left to right, as wide as they need, each group's caption
 * centred over it, just above the row, with a bracket from the caption down to the group's first and last buttons; the
 * top row holds only the Inbox's tile, over the bottom row's first button, the two as wide as the wider. The tile sits
 * just above the bottom row, or, where it would cover a caption, just above the caption's letters. The rest of the
 * bottom stays map. The same, upright or on its side.
 *
 * It covers ATAK's scale bar in the map's bottom-left corner. It never covers ATAK's widgets in the bottom-right corner,
 * nor the other boxes it is given: the handle of an ATAK pane open under the map and ATAK's location-source line, which
 * the caller passes only on its side, as it does the zoom buttons. It keeps a small gap beside them, where its buttons
 * may get narrower, each by the same amount but none so far that its name gets smaller, so a row keeps one text size.
 * Where two rows cannot sit flush beside them it has one row, the Inbox at its left end, beside them where that row
 * fits and else just above them. It has one row too while it is given a pane's handle, and where the Inbox's tile would
 * reach into the zoom buttons it is given above it, as on a map the phone on its side makes short: a tap there would
 * zoom the map. The cards keep their centred place, and lift
 * above a row or a caption of the bar only when they would overlap it.
 *
 * Measured on a phone profile (1080 × 2340, 450 dpi, font 1.15) and an emulator (1080 × 2400, 420 dpi):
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

    /** Where the cards' column sits with no bar in its way: above the scale bar and the self box, as before the bar. */
    const val CARDS_DP = 96

    /** Between the bar's edge and its buttons. */
    const val INSET_DP = 2

    /** Between the Inbox's tile and the bottom row under it, with no caption in the way. */
    const val TILE_GAP_DP = 4

    /** Between a caption's letters and the bottom row under them. */
    const val CAPTION_RISE_DP = 3

    /** Between a caption's letters and the Inbox's tile lifted over them, as under them. */
    const val CAPTION_CLEAR_DP = CAPTION_RISE_DP

    // ATAK's self box in the map's bottom-right corner, `bottom_right`; `bottom_bar` and `none` keep it off the map.
    private const val SELF_BOX_DP = 58
    private const val SELF_BOX_WIDE_DP = 150 // the measured 118, with room for a longer callsign
    private const val SERVER_DP = 20 // ATAK's server icon in the bottom-right corner, with the self box off the map
    private const val CLEAR_DP = 6 // above and beside them
    private const val CARD_GAP_DP = 8
    private const val CAPTION_GAP_DP = 4 // between the Inbox's tile and a caption beside it
    private const val BRACKET_GAP_DP = 2 // between a caption's letters and its bracket's lines
    private const val BRACKET_RUN_DP = 4 // the least a bracket's line reaches across, so it reads as a curve
    private const val CARD_DP = 400
    private const val EDGES_DP = 24 // beside a card, both sides together
    private val OFF_THE_MAP = setOf("bottom_bar", "none")

    /**
     * The bar's place on a map [width] px wide, at [density] px to the dp: its [parts], null for no bar, under a cards'
     * column [column] px wide. [selfBoxInCorner] tells whether ATAK's self box sits in the map's bottom-right corner;
     * [handle] is the handle of an ATAK pane open under the map, [source] ATAK's location-source line and [zoom] its
     * zoom buttons at the map's left edge, their whole touch area, if ATAK shows them.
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
    ): BarPlace {
        fun px(dp: Int) = (dp * density).toInt() // as the screen turns a dp into px

        val card = card(width, density)
        val groups = parts?.groups.orEmpty()
        if (parts == null || width <= 0 || groups.all { it.buttons.isEmpty() }) return BarPlace(0, 0, px(CARDS_DP), card)
        val inset = px(INSET_DP)
        val lift = handle?.let { (it.top - it.bottom) / 2 } ?: 0
        val corner = if (selfBoxInCorner) px(SELF_BOX_WIDE_DP) to px(SELF_BOX_DP) else px(SERVER_DP) to px(SERVER_DP)
        val keepClear =
            listOfNotNull(Box(width - corner.first, lift, width, lift + corner.second + px(CLEAR_DP)), handle, source)

        // A bar [height] tall over the [buttons] of its bottom row: up past the first thing in its way, until the row
        // fits beside whatever is still there, a gap from it; how far up, and the buttons' widths there.
        fun fit(
            buttons: List<Int>,
            least: List<Int>,
            height: Int,
        ): Pair<Int, List<Int>> {
            fun first(at: Int) = keepClear.filter { it.bottom < at + height && it.top > at }.minByOrNull { it.left }

            fun room(at: Int) = (first(at)?.let { it.left - px(CLEAR_DP) } ?: width) - 2 * inset

            fun widths(at: Int) = squeeze(buttons, room(at))?.takeIf { it.zip(least).all { (button, floor) -> button >= floor } }
            val levels = generateSequence(0) { first(it)?.top }
            val bottom = levels.firstOrNull { widths(it) != null } ?: levels.last()
            // A map too narrow for it: the bar at the map's width.
            return bottom to (widths(bottom) ?: squeeze(buttons, width - 2 * inset) ?: buttons)
        }

        // Two rows where they sit flush, with no pane open and under ATAK's zoom buttons: the bottom row's first button
        // as wide as the Inbox, if that is wider, and the tile just above the row, or above a caption it would cover, as
        // the row lies at its full width. Else one row.
        val under = groups.flatMap { it.buttons }
        val wide = listOf(maxOf(under.first(), parts.inbox.buttons.sum())) + under.drop(1)
        val wideLeast = groups.flatMap { it.least }.let { listOf(maxOf(it.first(), parts.inbox.least.sum())) + it.drop(1) }
        val full = labels(groups, wide, inset, density)
        val high = parts.row + rise(groups, full, wide.first() + 2 * inset, density) + parts.tile
        val two = fit(wide, wideLeast, high)
        val underZoom = zoom != null && zoom.left < wide.first() + 2 * inset && zoom.bottom < high
        val oneRow = handle != null || two.first > 0 || underZoom
        val row = if (oneRow) listOf(parts.inboxInRow) + groups else groups
        val (bottom, widths) = if (oneRow) fit(row.flatMap { it.buttons }, row.flatMap { it.least }, parts.row) else two
        val labels = labels(row, widths, inset, density).let { if (oneRow) it.drop(1) else it }
        val columnWidth = if (oneRow) 0 else widths.first()
        val rise = if (oneRow) 0 else rise(groups, labels, columnWidth + 2 * inset, density)
        val brackets = brackets(row, widths, labels.let { if (oneRow) listOf(null) + it else it }, inset, parts.icons, density)

        // The top of each part of the bar the cards' column would overlap: the bottom row, the tile and the captions.
        val barWidth = widths.sum() + 2 * inset
        val edge = (width - column) / 2
        val rowTop = bottom + parts.row
        val captions = groups.zip(labels).mapNotNull { (group, label) -> group.caption?.let { caption -> label?.to(caption) } }
        val tops =
            listOfNotNull(
                rowTop.takeIf { barWidth > edge },
                (rowTop + rise + parts.tile).takeIf { !oneRow && columnWidth + 2 * inset > edge },
                captions
                    .filter { (label, caption) -> label.left + caption.width > edge }
                    .maxOfOrNull { (label, caption) -> rowTop + label.rise + caption.height },
            )
        val cards = maxOf(px(CARDS_DP), (tops.maxOrNull() ?: 0) + px(CARD_GAP_DP))
        return BarPlace(
            bottom,
            barWidth,
            cards,
            card,
            widths,
            labels,
            if (oneRow) brackets.drop(1) else brackets,
            oneRow,
            columnWidth,
            rise,
        )
    }

    /** A wide card's width on a map [width] px wide, at [density] px to the dp: 400 dp, or the map less 12 dp each side. */
    fun card(
        width: Int,
        density: Float = 1f,
    ): Int {
        val most = (CARD_DP * density).toInt()
        return if (width <= 0) most else (width - (EDGES_DP * density).toInt()).coerceIn(0, most)
    }

    // Each group's caption on a bottom row of buttons these [widths]: its letters centred over the group's buttons, but
    // never past the bar's left edge, and just above the row; null for a group with none.
    private fun labels(
        row: List<BarGroup>,
        widths: List<Int>,
        inset: Int,
        density: Float,
    ): List<BarLabel?> {
        var before = 0
        return row.map { group ->
            val start = inset + widths.take(before).sum()
            val end = start + widths.subList(before, before + group.buttons.size).sum()
            before += group.buttons.size
            group.caption?.takeIf { group.buttons.isNotEmpty() }?.let { caption ->
                val left = maxOf(0, (start + end - caption.inkLeft - caption.inkRight) / 2)
                BarLabel(left, (CAPTION_RISE_DP * density).toInt() - (caption.height - caption.baseline))
            }
        }
    }

    // From the bottom row's top edge to the Inbox's tile, [tile] wide: just past the letters of a caption it would
    // cover, else a small gap.
    private fun rise(
        groups: List<BarGroup>,
        labels: List<BarLabel?>,
        tile: Int,
        density: Float,
    ): Int {
        val covered =
            groups.zip(labels).mapNotNull { (group, label) ->
                group.caption?.takeIf { label != null && label.left + it.inkLeft < tile + (CAPTION_GAP_DP * density).toInt() }
            }
        val letters = covered.maxOfOrNull { it.baseline - it.inkTop } ?: return (TILE_GAP_DP * density).toInt()
        return (CAPTION_RISE_DP * density).toInt() + letters + (CAPTION_CLEAR_DP * density).toInt()
    }

    // Each group's bracket on a bottom row of buttons these [widths], under its caption at [labels]; the buttons' icons
    // [icons] below the row's top edge.
    private fun brackets(
        row: List<BarGroup>,
        widths: List<Int>,
        labels: List<BarLabel?>,
        inset: Int,
        icons: Int,
        density: Float,
    ): List<BarBracket?> {
        var before = 0
        return row.zip(labels).map { (group, label) ->
            val first = before
            before += group.buttons.size
            val caption = group.caption
            if (caption == null || label == null || group.buttons.isEmpty()) return@map null

            fun span(index: Int) = (inset + widths.take(index).sum()).let { it until it + widths[index] }
            val top = -(label.rise + caption.height)
            bracket(
                label.left + caption.inkLeft..label.left + caption.inkRight,
                top + (caption.inkTop + caption.baseline) / 2,
                span(first),
                span(before - 1),
                icons,
                (BRACKET_GAP_DP * density).toInt(),
                (BRACKET_RUN_DP * density).toInt(),
            )
        }
    }

    /**
     * The bracket of a caption whose letters span [text] across, their middle at [middle] down, over its group's [first]
     * and [last] buttons, whose icons start at [icons] down. Each line starts [gap] beside the letters and runs along
     * their middle, then curves down to just above its button's icon. The two end alike far from the caption's centre:
     * as far as the nearer of the two buttons' centres, but at least [run] past their start, and within the middle half
     * of each button. None where that cannot be, as under a caption wider than its buttons. In one unit, down from the
     * row's top edge and across from one edge.
     */
    fun bracket(
        text: IntRange,
        middle: Int,
        first: IntRange,
        last: IntRange,
        icons: Int,
        gap: Int,
        run: Int,
    ): BarBracket? {
        val centre = (text.first + text.last) / 2
        val half = (text.last - text.first) / 2 + gap

        fun quarter(button: IntRange) = (button.last - button.first) / 4
        val nearer = minOf(centre - (first.first + first.last) / 2, (last.first + last.last) / 2 - centre)
        val least = maxOf(half + run, centre - (first.last - quarter(first)), last.first + quarter(last) - centre)
        val most = minOf(centre - (first.first + quarter(first)), last.last - quarter(last) - centre)
        val reach = maxOf(nearer, least).takeIf { it <= most } ?: return null

        fun arm(side: Int) =
            BarArm(
                BarPoint(centre + side * half, middle),
                BarPoint(centre + side * reach, middle),
                BarPoint(centre + side * reach, icons),
            )
        return BarBracket(arm(-1), arm(1))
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

    /** Whether ATAK's `self_coord_info_display` [value] puts its self box in the map's corner; unknown values do. */
    fun selfBoxInCorner(value: String?): Boolean = value !in OFF_THE_MAP

    /** A badge's words for [count]: the count up to the Inbox's most, or none for 0 or less. */
    fun badge(count: Int): String? = if (count > 0) minOf(count, BadgeCount.MAX).toString() else null
}
