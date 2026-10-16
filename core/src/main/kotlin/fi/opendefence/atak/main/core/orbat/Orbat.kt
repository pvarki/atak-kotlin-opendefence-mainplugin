package fi.opendefence.atak.main.core.orbat

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.LandUnitSymbol
import fi.opendefence.atak.main.core.symbol.parseLandUnitSidc

/** An own unit: its id, callsign and symbol, and the unit above it. */
data class OrbatUnit(
    val id: String,
    val callsign: String,
    val symbol: LandUnitSymbol,
    val parent: String?,
) {
    /** One stable uid per unit, so placing it again moves its mark instead of adding another. */
    val markUid: String get() = "odmain-unit-$id"
}

/**
 * The unit tree. Today it comes from the admin's ORBAT-lite list; when Deploy App has an ORBAT, it fills the same
 * structure (concept §4.4).
 */
class Orbat private constructor(
    val units: List<OrbatUnit>,
    val skipped: Int,
) {
    private val byId = units.associateBy { it.id }

    fun unit(id: String?): OrbatUnit? = id?.let(byId::get)

    /** The units below [id], depth first, in config order. */
    fun subordinates(id: String): List<OrbatUnit> =
        units.filter { it.parent == id }.flatMap { child -> listOf(child) + subordinates(child.id) }

    /** For the Friendly picker: my unit, then the units under it, then everyone else, each in config order. */
    fun forPicker(myId: String?): List<OrbatUnit> {
        val mine = unit(myId) ?: return units
        val top = listOf(mine) + subordinates(mine.id)
        return top + units.filter { it !in top }
    }

    companion object {
        const val MAX_UNITS = 500

        val EMPTY = Orbat(emptyList(), 0)

        /**
         * Parses ORBAT-lite, one `<id>|<callsign>|<APP-6D code>|<parent id or empty>` per line. A unit is kept only if
         * every field is valid, its symbol is a friendly palette code, its id is new, its parent is a kept unit (or
         * empty) and it is within [MAX_UNITS]. Everything else is skipped and counted. Cycles cannot form, because a
         * parent must appear before its children.
         */
        fun parse(text: String?): Orbat {
            val lines = ConfigText.lines(text)
            val kept = LinkedHashMap<String, OrbatUnit>()
            for (line in lines) {
                if (kept.size == MAX_UNITS) break
                val unit = unitFrom(line) ?: continue
                if (unit.id in kept || (unit.parent != null && unit.parent !in kept)) continue
                kept[unit.id] = unit
            }
            return Orbat(kept.values.toList(), skipped = lines.size - kept.size)
        }

        private fun unitFrom(line: String): OrbatUnit? {
            val (id, callsign, code, parent) = ConfigText.columns(line, 4) ?: return null
            if (!ConfigText.isId(id) || !ConfigText.isLabel(callsign)) return null
            if (parent.isNotEmpty() && !ConfigText.isId(parent)) return null
            val symbol = parseLandUnitSidc(code)?.takeIf { it.identity == Identity.FRIEND } ?: return null
            return OrbatUnit(id, callsign, symbol, parent.ifEmpty { null })
        }
    }
}
