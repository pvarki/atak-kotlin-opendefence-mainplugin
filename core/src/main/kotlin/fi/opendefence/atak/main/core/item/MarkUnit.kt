package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.OrbatUnit

/**
 * Whose a mark is: the [unit] it is filed under, and whether the popup's Unit cell [asks] for my unit instead of
 * showing it. A mark belongs to the unit picked for it, else to my unit. While I have no unit in the ORBAT, nothing is
 * guessed: the cell asks, the unit picked there is my unit from then on, and only an ORBAT unit, its own unit, has one.
 */
data class MarkUnit(
    val unit: OrbatUnit?,
    val asks: Boolean,
) {
    companion object {
        /**
         * In [orbat], with my unit's id [myUnitId]: [picked] is the unit picked for the mark, in the cell or as the ORBAT
         * unit it is, and [own] the ORBAT unit the mark is, if it is one.
         */
        fun of(
            orbat: Orbat,
            myUnitId: String?,
            picked: String?,
            own: String?,
        ): MarkUnit {
            val mine = orbat.unit(myUnitId) ?: return MarkUnit(orbat.unit(own), asks = orbat.units.isNotEmpty())
            return MarkUnit(orbat.unit(picked) ?: mine, asks = false)
        }
    }
}
