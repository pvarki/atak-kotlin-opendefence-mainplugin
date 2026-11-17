package fi.opendefence.atak.main.marker

import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.symbol.Catalogue

/**
 * What a mark is, on every side: the top bar of the marker popup. A kind with a [catalogue] places graphics from it;
 * Unit places units.
 */
internal enum class Kind(
    val label: Int,
    val catalogue: Catalogue? = null,
) {
    UNIT(R.string.kind_unit),
    POSITION(R.string.kind_position, Catalogue.POSITION),
    ROUTE(R.string.kind_route, Catalogue.ROUTE),
    AREA(R.string.kind_area, Catalogue.AREA),
}
