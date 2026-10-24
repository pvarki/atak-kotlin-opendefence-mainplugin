package fi.opendefence.atak.main.core.inbox

/**
 * The plain glyph that stands for an item with no symbol of its own, wherever a symbol shows, so a line or an area
 * never reads as a point and none leaves a gap: a line, an area's outline, or a point's ringed dot. `:app` draws it, in
 * the item's colour on the map where that reads ([colour]), else white.
 */
enum class ShapeGlyph {
    LINE,
    AREA,
    POINT,
    ;

    companion object {
        private const val ROUTE = "b-m-r"
        private const val DRAWING = "u-d-"
        private const val FREEHAND = "u-d-f" // a drawn line, or an area where it is closed
        private const val DRAWN_POINT = "u-d-p"
        private const val OPAQUE = 0xFF shl 24
        private const val RGB = 0xFFFFFF
        private const val CHANNEL = 0xFF
        private const val DARKEST = 0x60 // a colour none of whose channels reaches this would vanish on the dark card

        /**
         * The glyph of an item of CoT [type], [closed] where known: a route or an open drawn line a line, any other
         * drawn shape (a closed line, a rectangle, a circle, an ellipse) an area, anything else, a drawn point too, a
         * point; none with no type.
         */
        fun of(
            type: String?,
            closed: Boolean? = null,
        ): ShapeGlyph? =
            when {
                type == null -> null
                type == ROUTE -> LINE
                type.startsWith(FREEHAND) -> if (closed == true) AREA else LINE
                type == DRAWN_POINT || type.startsWith("$DRAWN_POINT-") -> POINT
                type.startsWith(DRAWING) -> AREA
                else -> POINT
            }

        /** The map item's [argb] colour, opaque, for its glyph; null, so white, where it would vanish on the card. */
        fun colour(argb: Int): Int? {
            val brightest = maxOf((argb shr 16) and CHANNEL, (argb shr 8) and CHANNEL, argb and CHANNEL)
            return if (brightest < DARKEST) null else OPAQUE or (argb and RGB)
        }
    }
}
