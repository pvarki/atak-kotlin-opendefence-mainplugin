package fi.opendefence.atak.main.marker

import fi.opendefence.atak.main.R

/** What a Friendly mark is, the top bar of its popup; [built] greys out what is still to come. */
internal enum class Kind(
    val label: Int,
    val built: Boolean,
) {
    UNIT(R.string.kind_unit, true),
    POSITION(R.string.kind_position, true),
    ROUTE(R.string.kind_route, false),
    AREA(R.string.kind_area, false),
}
