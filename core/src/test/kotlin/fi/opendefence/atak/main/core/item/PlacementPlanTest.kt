package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.item.PlacementPlan.FiringArea
import fi.opendefence.atak.main.core.item.PlacementPlan.GatheringPoint
import fi.opendefence.atak.main.core.item.PlacementPlan.Item
import fi.opendefence.atak.main.core.item.PlacementPlan.Station
import fi.opendefence.atak.main.core.item.PlacementPlan.UnitMark
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.OrbatUnit
import fi.opendefence.atak.main.core.symbol.Graphic
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlacementPlanTest {
    private val set = "odmain-set"
    private val platoon = Orbat.FINNISH_RIFLE_COMPANY.children("k-j1")

    private fun plan(
        graphic: Graphic,
        own: Boolean = true,
        sight: Boolean = true,
        below: List<OrbatUnit> = emptyList(),
    ) = PlacementPlan.of(graphic, set, own, sight, below)

    @Test
    fun `a unit mark is one put, alone and in no set`() {
        assertEquals(listOf(UnitMark), PlacementPlan.unitMark.steps)
        assertEquals(null, UnitMark.setId)
        assertEquals(false, PlacementPlan.unitMark.firingArea)
        assertEquals(emptyList(), PlacementPlan.unitMark.followUps)
    }

    @Test
    fun `a route or a plain graphic is its item alone, in the set`() {
        assertEquals(listOf(Item(Graphic.ROUTE, set, viewshed = false)), plan(Graphic.ROUTE).steps)
        assertEquals(listOf(Item(Graphic.PHASE_LINE, set, viewshed = false)), plan(Graphic.PHASE_LINE).steps)
        assertEquals(listOf(Item(Graphic.PHASE_LINE, set, viewshed = false)), plan(Graphic.PHASE_LINE, own = false).steps)
    }

    @Test
    fun `a graphic with a firing area puts the item, then the area, both in the set`() {
        val steps = plan(Graphic.FIRING_POSITION).steps
        assertEquals(listOf(Item(Graphic.FIRING_POSITION, set, viewshed = false), FiringArea(set)), steps)
        assertEquals(listOf(set, set), steps.map { it.setId })
        assertTrue(plan(Graphic.ANTI_TANK_POSITION).firingArea)
        assertEquals(emptyList(), plan(Graphic.FIRING_POSITION).followUps, "a point gathers nobody")
    }

    @Test
    fun `without sight there is no firing area and no viewshed`() {
        assertEquals(listOf(Item(Graphic.FIRING_POSITION, set, viewshed = false)), plan(Graphic.FIRING_POSITION, sight = false).steps)
        assertEquals(false, plan(Graphic.FIRING_POSITION, sight = false).firingArea)
        assertEquals(listOf(Item(Graphic.OBSERVATION_POST, set, viewshed = false)), plan(Graphic.OBSERVATION_POST, sight = false).steps)
    }

    @Test
    fun `a post sees from its point, the enemy's too`() {
        assertEquals(listOf(Item(Graphic.OBSERVATION_POST, set, viewshed = true)), plan(Graphic.OBSERVATION_POST).steps)
        assertEquals(listOf(Item(Graphic.GUARD_POST, set, viewshed = true)), plan(Graphic.GUARD_POST, own = false).steps)
        assertEquals(listOf(Item(Graphic.CHECKPOINT, set, viewshed = false)), plan(Graphic.CHECKPOINT).steps, "a checkpoint does not")
    }

    @Test
    fun `our fighting position puts the item, its firing area, then asks for the gathering point`() {
        val steps = plan(Graphic.FIGHTING_POSITION).steps
        assertEquals(
            listOf(Item(Graphic.FIGHTING_POSITION, set, viewshed = false), FiringArea(set), GatheringPoint(set)),
            steps,
        )
        assertEquals(listOf(set, set, set), steps.map { it.setId })
        assertEquals(listOf(GatheringPoint(set)), plan(Graphic.FIGHTING_POSITION).followUps)
    }

    @Test
    fun `our fighting position without sight still has its gathering point`() {
        assertEquals(
            listOf(Item(Graphic.FIGHTING_POSITION, set, viewshed = false), GatheringPoint(set)),
            plan(Graphic.FIGHTING_POSITION, sight = false).steps,
        )
    }

    @Test
    fun `the enemy's fighting position has a firing area and no gathering point`() {
        assertEquals(
            listOf(Item(Graphic.ALTERNATE_POSITION, set, viewshed = false), FiringArea(set)),
            plan(Graphic.ALTERNATE_POSITION, own = false).steps,
        )
    }

    @Test
    fun `a halt of a unit with children puts the item, then a station for each, in order`() {
        assertTrue(platoon.size > 1)
        val steps = plan(Graphic.HALT_AREA, below = platoon).steps
        assertEquals(Item(Graphic.HALT_AREA, set, viewshed = false), steps.first())
        assertEquals(platoon.map { Station(it, set) }, steps.drop(1))
        assertEquals(List(platoon.size + 1) { set }, steps.map { it.setId })
        assertEquals(steps.drop(1), plan(Graphic.HALT_AREA, below = platoon).followUps)
        assertEquals(false, plan(Graphic.HALT_AREA, below = platoon).firingArea, "each station has its own")
        assertEquals(platoon.map { Station(it, set) }, plan(Graphic.REST_AREA, below = platoon).steps.drop(1))
    }

    @Test
    fun `a halt of a unit without children, or not ours, is its item alone`() {
        assertEquals(listOf(Item(Graphic.HALT_AREA, set, viewshed = false)), plan(Graphic.HALT_AREA).steps)
        assertEquals(listOf(Item(Graphic.HALT_AREA, set, viewshed = false)), plan(Graphic.HALT_AREA, own = false, below = platoon).steps)
    }

    @Test
    fun `other areas station nobody`() {
        assertEquals(listOf(Item(Graphic.ASSEMBLY_AREA, set, viewshed = false)), plan(Graphic.ASSEMBLY_AREA, below = platoon).steps)
    }
}
