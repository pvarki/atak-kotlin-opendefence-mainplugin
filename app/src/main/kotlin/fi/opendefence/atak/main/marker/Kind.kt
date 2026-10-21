package fi.opendefence.atak.main.marker

import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.symbol.Catalogue

/**
 * What a mark is, on every side: the top bar of each tool's popup; [built] greys out what is still to come. A kind
 * with a [catalogue] places graphics from it; Unit places units.
 */
internal enum class Kind(
    val label: Int,
    val built: Boolean,
    val catalogue: Catalogue? = null,
) {
    UNIT(R.string.kind_unit, true),
    POSITION(R.string.kind_position, true, Catalogue.POSITION),
    ROUTE(R.string.kind_route, true, Catalogue.ROUTE),
    AREA(R.string.kind_area, true, Catalogue.AREA),
}
