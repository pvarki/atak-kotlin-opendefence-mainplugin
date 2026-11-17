package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.orbat.OrbatUnit
import fi.opendefence.atak.main.core.symbol.Graphic

/**
 * What one placement puts on the map, in order, and the set each put belongs to: a set is everything one placement puts
 * on the map, so that Undo and Send to… take it as one. A unit mark is [UnitMark], alone and in no set. A graphic is
 * its [Item], then, as the placement has always gone: its [FiringArea], a fighting position's [GatheringPoint] (Y-piste),
 * or a [Station] for each unit under the unit of a halt or a rest, in the ORBAT's order. Only our own side's graphics
 * have follow-ups. What each step asks the user for is the flow's business, not the plan's.
 */
class PlacementPlan private constructor(
    val steps: List<Step>,
) {
    /** One thing put on the map. */
    sealed interface Step {
        /** The set it belongs to; null for a unit mark. */
        val setId: String?
    }

    /** A unit mark: one point, by a typed MGRS or a tap, in no set. */
    data object UnitMark : Step {
        override val setId: String? = null
    }

    /**
     * The graphic itself: a point, a route, a line or an area. [viewshed] shows what a post sees from its point (ATAK's
     * viewshed).
     */
    data class Item(
        val graphic: Graphic,
        override val setId: String,
        val viewshed: Boolean,
    ) : Step

    /** The firing area of the [Item], set before it goes on the map and put on the map after it. */
    data class FiringArea(
        override val setId: String,
    ) : Step

    /** Right after a fighting position: its Y-piste, where the unit gathers before moving in. */
    data class GatheringPoint(
        override val setId: String,
    ) : Step

    /** After a halt or a rest: a fighting position, with its firing area, for [unit], one of the units under it. */
    data class Station(
        val unit: OrbatUnit,
        override val setId: String,
    ) : Step

    /** Whether the item gets a firing area. */
    val firingArea: Boolean get() = steps.any { it is FiringArea }

    /** What comes after the item, in order: the gathering point, or the stations; none for most graphics. */
    val followUps: List<Step> get() = steps.filter { it is GatheringPoint || it is Station }

    companion object {
        /** A unit mark. */
        val unitMark = PlacementPlan(listOf(UnitMark))

        /**
         * The plan for [graphic], all of it in the set [setId]. [sight] is the popup's switch for what a post sees and
         * for a position's firing area; [own] whether it is our own side's graphic; [below] the units directly under the
         * mark's unit, in order, which a halt or a rest stations.
         */
        fun of(
            graphic: Graphic,
            setId: String,
            own: Boolean,
            sight: Boolean,
            below: List<OrbatUnit>,
        ): PlacementPlan =
            PlacementPlan(
                buildList {
                    add(Item(graphic, setId, viewshed = sight && graphic.sees))
                    if (sight && graphic.firingArea) add(FiringArea(setId))
                    if (own && graphic.hasGatheringPoint) add(GatheringPoint(setId))
                    if (own && graphic.stationsUnits) below.forEach { add(Station(it, setId)) }
                },
            )
    }
}
