package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.OrbatUnit

/**
 * Whose a mark is: the [unit] it is filed under, and whether the popup's Unit cell [asks] for my unit instead of
 * showing it. A mark belongs to the unit picked for it, else to my unit. While I have no unit in the ORBAT, nothing is
 * guessed: the cell asks, the unit picked there is my unit from then on, and only an ORBAT unit, its own unit, has one.
 * While no units are published, the cell never asks.
 */
data class MarkUnit(
    val unit: OrbatUnit?,
    val asks: Boolean,
) {
    /**
     * The unit id an Edit saves the mark with: [unit]'s, where the popup [shows] its Unit cell; else, as on an enemy
     * report, the mark's own [kept] id as it came, one this ORBAT does not know or none too, so a report keeps the unit
     * that first reported it.
     */
    fun saved(
        shows: Boolean,
        kept: String?,
    ): String? = if (shows) unit?.id else kept

    companion object {
        /**
         * In [orbat], with my unit's id [myUnitId]: [picked] is the unit picked for the mark, in the cell or as the ORBAT
         * unit it is, and [own] the ORBAT unit the mark is, if it is one. [published] is false while no units are
         * published ([fi.opendefence.atak.main.core.config.Setup.unitsPublished]): [orbat] is then the built-in example,
         * and the cell never asks, so no My unit comes from it.
         */
        fun of(
            orbat: Orbat,
            myUnitId: String?,
            picked: String?,
            own: String?,
            published: Boolean = true,
        ): MarkUnit {
            val mine = orbat.unit(myUnitId) ?: return MarkUnit(orbat.unit(own), asks = published && orbat.units.isNotEmpty())
            return MarkUnit(orbat.unit(picked) ?: mine, asks = false)
        }
    }
}
