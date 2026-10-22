package fi.opendefence.atak.main.core.bar

import fi.opendefence.atak.main.core.inbox.BadgeCount
import kotlin.math.ceil

/** A box on the map in dp: from [left] to [right] of the map's left edge, from [bottom] to [top] above its bottom edge. */
data class Box(
    val left: Int,
    val bottom: Int,
    val right: Int,
    val top: Int,
)

/**
 * Where the thumb bar and the cards above it go on the map, in dp. The bar sits at the map's left edge, [bottom] above
 * its bottom edge, [width] wide; the cards' column is centred, [cards] above it. With no bar, the cards keep the place
 * they had before it.
 */
data class BarPlace(
    /** From the map's bottom edge to the bar's: 0, flush, unless ATAK keeps something there that the bar would cover. */
    val bottom: Int,
    /** The bar's width: as its buttons need, or less where they share a narrower room. */
    val width: Int,
    /** From the map's bottom edge to the cards' column. */
    val cards: Int,
    /** A wide card's width: 400 dp, or the map less 12 dp each side. */
    val card: Int,
)

/**
 * The thumb bar's layout. The bar is fixed to the bottom of the map, flush on its bottom edge and on ATAK's own bottom
 * bar where ATAK shows one, and packed from its left edge, as wide as its buttons; the rest of the bottom stays map. The
 * same, upright or on its side. It covers ATAK's scale bar in the map's bottom-left corner. It never covers ATAK's
 * widgets in the bottom-right corner nor the handle of an ATAK pane open under the map: where it would reach them, its
 * buttons get narrower, each by the same amount and none below its [least], and only where they cannot does it sit just
 * above them. The cards keep their centred place, and lift above the bar only when they would overlap it.
 *
 * Measured on a phone profile (1080 × 2340, 450 dpi, font 1.15) and an emulator (1080 × 2400, 420 dpi):
 * - ATAK's self box in the corner, `bottom_right` (ATAK's default), is 58 dp tall with its 4 lines, and with an MGRS
 *   position and a short callsign 118 dp wide, its margin included;
 * - in `bottom_bar` and `none`, the self box is off the map, which ends above ATAK's bottom bar; ATAK's server icon
 *   takes the map's bottom-right corner, 20 dp;
 * - with an ATAK pane open under the map, its handle, 80 × 33 dp, sits at the middle of the map's bottom edge, and ATAK
 *   lifts its corner widgets by about half the handle's height.
 *
 * Not covered: a self box much wider than the measured one, from a long callsign or another position format; the bar's
 * last button may then cover its left edge.
 */
object BarLayout {
    /** At most this many buttons. */
    const val MAX_BUTTONS = 5

    /** The band at the top of the map that ATAK's toolbar takes. */
    const val TOOLBAR_DP = 72

    /** Where the cards' column sits with no bar in its way: above the scale bar and the self box, as before the bar. */
    const val CARDS_DP = 96

    /** Between the bar's edge and its buttons. */
    const val INSET_DP = 4

    /** Beside a button's widest part, its icon's badge room or its name. */
    const val PAD_DP = 6

    // ATAK's self box in the map's bottom-right corner, `bottom_right`; `bottom_bar` and `none` keep it off the map.
    private const val SELF_BOX_DP = 58
    private const val SELF_BOX_WIDE_DP = 150 // the measured 118, with room for a longer callsign
    private const val SERVER_DP = 20 // ATAK's server icon in the bottom-right corner, with the self box off the map
    private const val CLEAR_DP = 6 // above them
    private const val TARGET_DP = 44 // gloves
    private const val SMALLEST = 0.75 // how small a button's name gets to fit, as any ODMain text that fits its room
    private const val CARD_GAP_DP = 8
    private const val CARD_DP = 400
    private const val EDGES_DP = 24 // beside a card, both sides together
    private val OFF_THE_MAP = setOf("bottom_bar", "none")

    /**
     * The bar's place on a map [widthDp] wide under a bar [heightDp] tall whose [buttons] are as wide as they need and
     * at least as wide as their [least], none for no bar, and a cards' column [columnDp] wide. [selfBoxInCorner] tells
     * whether ATAK's self box sits in the map's bottom-right corner; [handle] is the handle of an ATAK pane open under
     * the map, if any.
     */
    fun place(
        widthDp: Int,
        buttons: List<Int>,
        least: List<Int>,
        heightDp: Int,
        columnDp: Int,
        selfBoxInCorner: Boolean,
        handle: Box? = null,
    ): BarPlace {
        val card = if (widthDp <= 0) CARD_DP else (widthDp - EDGES_DP).coerceIn(0, CARD_DP)
        if (widthDp <= 0 || buttons.isEmpty()) return BarPlace(0, 0, CARDS_DP, card)
        val lift = handle?.let { (it.top - it.bottom) / 2 } ?: 0
        val corner = if (selfBoxInCorner) SELF_BOX_WIDE_DP to SELF_BOX_DP else SERVER_DP to SERVER_DP
        val keepClear = listOfNotNull(Box(widthDp - corner.first, lift, widthDp, lift + corner.second + CLEAR_DP), handle)

        // What the bar would cover [at] that far up, nearest its left edge; the bar's width beside it.
        fun first(at: Int) = keepClear.filter { it.bottom < at + heightDp && it.top > at }.minByOrNull { it.left }

        fun width(at: Int) = squeeze(buttons, least, first(at)?.left ?: widthDp)
        // Up past the first thing in its way, until the bar fits beside whatever is still there.
        val levels = generateSequence(0) { first(it)?.top }
        val bottom = levels.firstOrNull { width(it) != null } ?: levels.last()
        val width = width(bottom) ?: minOf(buttons.sum() + 2 * INSET_DP, widthDp) // a map too narrow for it
        val top = bottom + heightDp + CARD_GAP_DP
        val overlaps = width > (widthDp - columnDp) / 2 && top > CARDS_DP
        return BarPlace(bottom, width, if (overlaps) top else CARDS_DP, card)
    }

    /**
     * The narrowest a button may get, its name [nameDp] wide at full size with its padding: the name at three quarters
     * of its size, and never under 44 dp.
     */
    fun least(nameDp: Int): Int = maxOf(TARGET_DP, ceil((nameDp - 2 * PAD_DP) * SMALLEST).toInt() + 2 * PAD_DP)

    // The bar's width in [room]: as wide as its [buttons] need, or each narrower by the same amount, as a row of buttons
    // of one weight shares a shortfall, while none gets narrower than its [least]; null where they do not fit.
    private fun squeeze(
        buttons: List<Int>,
        least: List<Int>,
        room: Int,
    ): Int? {
        val full = buttons.sum() + 2 * INSET_DP
        if (full <= room) return full
        val cut = (full - room + buttons.size - 1) / buttons.size
        return room.takeIf { buttons.zip(least).all { (button, floor) -> button - cut >= floor } }
    }

    /** Whether ATAK's `self_coord_info_display` [value] puts its self box in the map's corner; unknown values do. */
    fun selfBoxInCorner(value: String?): Boolean = value !in OFF_THE_MAP

    /** A badge's words for [count]: the count up to the Inbox's most, or none for 0 or less. */
    fun badge(count: Int): String? = if (count > 0) minOf(count, BadgeCount.MAX).toString() else null
}
