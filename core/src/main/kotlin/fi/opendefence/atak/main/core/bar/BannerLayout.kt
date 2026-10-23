package fi.opendefence.atak.main.core.bar

/** The banner's place on the map, in px: its [left] edge from the map's, its [top] edge below the map's, [width] wide. */
data class BannerPlace(
    val left: Int,
    val top: Int,
    val width: Int,
)

/**
 * The banner's place at the top of the map, in px as the screen lays it out. It sits centred under ATAK's toolbar, a
 * wide card's width, unless ATAK's controls at the map's left edge, its compass, lock-on-self and zoom buttons, are
 * where it would be: then it starts a gap right of them, a wide card's width or as the map leaves it, or, where that
 * leaves it too narrow to read, sits a gap below them, centred, if it still ends above the cards' column and the thumb
 * bar under it. Where it would not, as on its side with an ATAK pane open that leaves the map narrow, it stays beside
 * them, as narrow as the map leaves it: its lines are cut shorter, but it covers neither ATAK's controls nor the bar.
 * The same, upright or on its side. ATAK's controls are not measured here: the caller reads them from ATAK's layout as
 * it is.
 *
 * Not covered: a map so narrow that no room is left beside ATAK's controls; the banner is then centred over them.
 */
object BannerLayout {
    /**
     * The narrowest the banner gets beside ATAK's controls where it may sit below them: its symbol, three short lines and
     * its close button.
     */
    const val READABLE_DP = 280

    private const val GAP_DP = 8 // between ATAK's controls and the banner
    private const val EDGE_DP = 12 // between the banner and the map's right edge, as beside a wide card

    /**
     * The banner's place on a map [width] × [height] px, at [density] px to the dp: [tall] px tall, clear of ATAK's
     * [controls] at the map's left edge, each from the map's left and bottom edges, and of the cards' column, which
     * ends [cards] px above the map's bottom edge, above the thumb bar.
     */
    fun place(
        width: Int,
        height: Int,
        tall: Int,
        controls: List<Box>,
        cards: Int,
        density: Float = 1f,
    ): BannerPlace {
        fun px(dp: Int) = (dp * density).toInt() // as the screen turns a dp into px

        val card = BarLayout.card(width, density)
        val centred = (width - card) / 2
        val gap = px(GAP_DP)

        // The banner [at] that far below the map's top edge: centred where nothing is in its way, else beside what is
        // where that leaves it wide enough to read, else below it while it still ends above the cards' column. Else
        // beside ATAK's controls where it was [first], at whatever room is left there.
        tailrec fun from(
            at: Int,
            first: BannerPlace? = null,
        ): BannerPlace {
            val way = controls.filter { height - it.top < at + tall && height - it.bottom > at && it.right + gap > centred }
            if (way.isEmpty()) return BannerPlace(centred, at, card)
            val left = way.maxOf { it.right } + gap
            val beside = BannerPlace(left, at, minOf(card, width - px(EDGE_DP) - left))
            if (beside.width >= px(READABLE_DP)) return beside
            val narrow = first ?: beside
            val below = way.maxOf { height - it.bottom } + gap
            if (below + tall > height - cards) return narrow.takeIf { it.width > 0 } ?: BannerPlace(centred, narrow.top, card)
            return from(below, narrow)
        }
        return from(px(BarLayout.TOOLBAR_DP))
    }
}
