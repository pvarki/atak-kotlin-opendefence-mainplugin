package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet

/**
 * The APP-6D text fields a point mark carries as `<unitmodifier code='…'>` children of its `__milicon`, apart from its
 * direction. ATAK draws only the fields a symbol set has: a count goes in C on land equipment, where ATAK draws it above
 * the frame; air has no C, so its count is only in `__odmain n` and its title. The equipment type goes in H on a land
 * unit or a civilian, which have no V, and in V on anything else.
 */
object UnitModifiers {
    const val COUNT = "C"
    const val INFO = "H"
    const val TYPE = "V"

    /**
     * The fields of a mark of [symbol] with the equipment [type], by code: each one, and empty where the mark does not
     * use it, so an item that had it, from an edit or an earlier placing under the same uid, drops it.
     */
    fun of(
        symbol: MilSymbol,
        type: String?,
    ): Map<String, String> {
        val typeCode = if (symbol.set == SymbolSet.LAND_UNIT || symbol.set == SymbolSet.LAND_CIVILIAN) INFO else TYPE
        val used = mapOf(COUNT to symbol.count?.takeIf { symbol.set == SymbolSet.LAND_EQUIPMENT }?.toString(), typeCode to type)
        return listOf(COUNT, INFO, TYPE).map { it to used[it].orEmpty() }.toMap()
    }
}
