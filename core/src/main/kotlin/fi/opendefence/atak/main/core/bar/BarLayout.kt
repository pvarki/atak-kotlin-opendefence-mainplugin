package fi.opendefence.atak.main.core.bar

import fi.opendefence.atak.main.core.inbox.BadgeCount

/**
 * Where the thumb bar and the cards above it go on the map, in dp from the map's edges (owner, 2026-10-21). [rail] is a
 * column at the right edge, on a phone on its side; otherwise the bar is a row at the bottom. With no bar, its size is
 * 0 and the cards keep the place they had before it.
 */
data class BarPlace(
    val rail: Boolean,
    val width: Int,
    val height: Int,
    /** Each button's height. A row's buttons share its width, and a rail's buttons each take its width. */
    val button: Int,
    /** From the map's bottom edge to the bar's. */
    val bottom: Int,
    /** From the map's sides to a row's ends; from the map's right edge to a rail. */
    val side: Int,
    /** From the map's bottom edge to the cards' column, which stacks above a row and keeps its place beside a rail. */
    val cards: Int,
    /** From the map's right edge to where the cards' room ends: the rail's left edge, else the map's edge. */
    val cardsEnd: Int,
    /** A wide card's width: 400 dp, or the cards' room less 12 dp each side. */
    val card: Int,
)

/**
 * The thumb bar's layout (owner, 2026-10-21). Upright, the bar is a floating row as wide as the map less 16 dp each
 * side, 64 dp tall. It sits as low as ATAK's own widgets allow: just above the scale bar, or above the self box while
 * ATAK draws that in the bottom-right corner. On its side, it is a rail at the right edge at the same height, under ATAK's
 * toolbar band while it fits there; the cards are centred in the room beside it. A button is never shorter than 44 dp
 * nor than its own content, so its icon and name are never cut, and the bar never sits lower than ATAK's widgets.
 *
 * Measured on emulator-5590 (1080 × 2400, 420 dpi) and on the A35 profile (1080 × 2340, 450 dpi, font 1.15):
 * - the self box in the corner is 58 dp tall at both font sizes, with its 4 lines (callsign, position, altitude and
 *   heading, speed and accuracy);
 * - with the self box in the corner, ATAK draws no server icon there, with a TCP server connection up or refused;
 * - the scale bar is 14 dp tall, and ATAK's server icon in the bottom-right corner 20 dp (the A35, `bottom_bar`);
 * - ATAK's bottom bar (`bottom_bar`) lies outside the map, which ends above it.
 *
 * Not covered: a self box of more lines, and ATAK's corner widgets lifted about 24 dp above the handle of an ATAK pane
 * open under the map; the bar covers their top edge then.
 */
object BarLayout {
    /** At most this many buttons (owner, 2026-10-21). */
    const val MAX_BUTTONS = 5

    /** The band at the top of the map that ATAK's toolbar takes. */
    const val TOOLBAR_DP = 72

    /** Where the cards' column sits with no bar under it: above the scale bar and the self box, as before the bar. */
    const val CARDS_DP = 96

    /** Between the bar's edge and its buttons. */
    const val INSET_DP = 4

    // ATAK's self box in the map's bottom-right corner, `bottom_right`, its default; `bottom_bar` and `none` keep it off
    // the map.
    private const val SELF_BOX_DP = 58
    private const val SCALE_DP = 20 // the scale bar, and ATAK's server icon in the bottom-right corner
    private const val CLEAR_DP = 6 // above them
    private const val SIDE_DP = 16
    private const val BAR_DP = 64
    private const val RAIL_DP = 88 // "Observations" whole at 12 sp
    private const val RAIL_BUTTON_DP = 64
    private const val TARGET_DP = 44 // gloves
    private const val CARD_GAP_DP = 8
    private const val CARD_DP = 400
    private const val EDGES_DP = 24 // beside a card, both sides together
    private val OFF_THE_MAP = setOf("bottom_bar", "none")

    /**
     * The bar's place on a map [widthDp] × [heightDp] holding [buttons] buttons, none for no bar, whose tallest content,
     * icon and name, is [contentDp] tall, on a phone held [landscape] or upright. [selfBoxInCorner] tells whether ATAK's
     * self box sits in the map's bottom-right corner.
     */
    fun place(
        widthDp: Int,
        heightDp: Int,
        buttons: Int,
        contentDp: Int,
        landscape: Boolean,
        selfBoxInCorner: Boolean,
    ): BarPlace {
        if (buttons <= 0) return BarPlace(false, 0, 0, 0, 0, 0, CARDS_DP, 0, card(widthDp, 0))
        val clear = (if (selfBoxInCorner) SELF_BOX_DP else SCALE_DP) + CLEAR_DP
        val least = maxOf(TARGET_DP, contentDp)
        if (!landscape) {
            val button = maxOf(BAR_DP - 2 * INSET_DP, least)
            val height = button + 2 * INSET_DP
            val width = maxOf(0, widthDp - 2 * SIDE_DP)
            return BarPlace(false, width, height, button, clear, SIDE_DP, clear + height + CARD_GAP_DP, 0, card(widthDp, 0))
        }
        val count = minOf(buttons, MAX_BUTTONS)
        // The buttons share the room under ATAK's toolbar band; where even their content does not fit, the rail reaches
        // into the band rather than cut a button or cover ATAK's widgets.
        val room = heightDp - TOOLBAR_DP - clear - 2 * INSET_DP
        val button = maxOf(least, minOf(RAIL_BUTTON_DP, room / count))
        val end = SIDE_DP + RAIL_DP
        return BarPlace(true, RAIL_DP, count * button + 2 * INSET_DP, button, clear, SIDE_DP, CARDS_DP, end, card(widthDp, end))
    }

    // A wide card's width on a map [widthDp] wide whose right [end] the rail takes; a map not laid out yet gets 400 dp.
    private fun card(
        widthDp: Int,
        end: Int,
    ): Int = if (widthDp <= 0) CARD_DP else (widthDp - end - EDGES_DP).coerceIn(0, CARD_DP)

    /** Whether ATAK's `self_coord_info_display` [value] puts its self box in the map's corner; unknown values do. */
    fun selfBoxInCorner(value: String?): Boolean = value !in OFF_THE_MAP

    /** A badge's words for [count]: the count up to the Inbox's most, or none for 0 or less. */
    fun badge(count: Int): String? = if (count > 0) minOf(count, BadgeCount.MAX).toString() else null
}
