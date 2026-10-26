package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.symbol.Graphic
import fi.opendefence.atak.main.core.symbol.Identity

/**
 * A Friendly item on the map, copied by `:app`: the ORBAT (order of battle) [unit] its `__odmain` `u` files it under,
 * its [shape], and whether it is an area of operations.
 */
data class Friendly(
    val unit: String,
    val shape: Shape,
    val ao: Boolean = false,
)

/**
 * My unit's area and my sub-units' ground, from the Friendly items on the map: what [UnitArea] and [Sectors.near]
 * measure from. Rebuilt on each tick, so an ORBAT change or a new choice of my unit regroups at once.
 */
data class Ground(
    /** Null while my unit is not set, or not in the ORBAT: never the ORBAT root as a fallback. */
    val area: UnitArea?,
    /** By sub-unit id: the areas of operations drawn for it and the units under it. */
    val areasByChild: Map<String, List<Shape>>,
    /** By sub-unit id: every Friendly item of it and the units under it. */
    val marksByChild: Map<String, List<Shape>>,
) {
    companion object {
        val NONE = Ground(null, emptyMap(), emptyMap())

        /**
         * Whether an item with an ORBAT unit counts as Friendly ground: a friend by its type and code, or a plain line
         * or area without an identity, as ODMain draws its own positions. Colour is never identity.
         */
        fun isFriendly(identity: Identity?): Boolean = identity == null || identity == Identity.FRIEND

        /**
         * Whether the 20-digit APP-6D code [sidc] is a Friendly area of operations, whatever its state: its symbol set
         * and entity, read from the code as ATAK keeps it, since `parseSidc` reads only the control points ODMain places.
         */
        fun isAreaOfOperations(sidc: String?): Boolean {
            val ao = Graphic.AREA_OF_OPERATIONS.symbol(Identity.FRIEND)?.sidc ?: return false
            if (sidc == null || sidc.length != ao.length || !sidc.all { it in '0'..'9' }) return false
            return Identity.fromCotType("", sidc) == Identity.FRIEND && sidc.substring(4, 6) == ao.substring(4, 6) &&
                sidc.substring(10, 16) == ao.substring(10, 16)
        }

        /**
         * The ground of my unit [myUnitId] in [orbat]: my unit's area is its own drawn areas of operations and the
         * reach around every Friendly item of it and the units under it ([UnitArea]); each sub-unit's ground likewise.
         */
        fun of(
            items: List<Friendly>,
            orbat: Orbat,
            myUnitId: String?,
        ): Ground {
            val mine = orbat.unit(myUnitId) ?: return NONE
            val area = UnitArea(items.filter { it.ao && it.unit == mine.id }.map { it.shape }, under(items, orbat, mine.id))
            val children = orbat.children(mine.id)
            val areas = children.associate { child -> child.id to under(items.filter { it.ao }, orbat, child.id) }
            val marks = children.associate { child -> child.id to under(items, orbat, child.id) }
            return Ground(area, areas, marks)
        }

        // The shapes of [items] filed under [id] or a unit below it.
        private fun under(
            items: List<Friendly>,
            orbat: Orbat,
            id: String,
        ): List<Shape> {
            val ids = (orbat.subordinates(id).map { it.id } + id).toSet()
            return items.filter { it.unit in ids }.map { it.shape }
        }
    }
}
