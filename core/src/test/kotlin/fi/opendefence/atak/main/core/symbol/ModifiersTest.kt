package fi.opendefence.atak.main.core.symbol

import fi.opendefence.atak.main.core.symbol.HqTfDummy.FEINT_DUMMY
import fi.opendefence.atak.main.core.symbol.HqTfDummy.HEADQUARTERS
import fi.opendefence.atak.main.core.symbol.HqTfDummy.TASK_FORCE
import fi.opendefence.atak.main.core.symbol.SectorModifier.AID_ORGANISATION
import fi.opendefence.atak.main.core.symbol.SectorModifier.AIRBORNE
import fi.opendefence.atak.main.core.symbol.SectorModifier.ARMOURED
import fi.opendefence.atak.main.core.symbol.SectorModifier.ARMOURED_VEHICLE
import fi.opendefence.atak.main.core.symbol.SectorModifier.ATTACK
import fi.opendefence.atak.main.core.symbol.SectorModifier.DOG
import fi.opendefence.atak.main.core.symbol.SectorModifier.LEADER
import fi.opendefence.atak.main.core.symbol.SectorModifier.RECONNAISSANCE
import fi.opendefence.atak.main.core.symbol.SectorModifier.REFUGEES
import fi.opendefence.atak.main.core.symbol.SectorModifier.RIOT_CONTROL
import fi.opendefence.atak.main.core.symbol.SectorModifier.SKI
import fi.opendefence.atak.main.core.symbol.SectorModifier.SNIPER
import fi.opendefence.atak.main.core.symbol.SectorModifier.TRACKED
import fi.opendefence.atak.main.core.symbol.SectorModifier.TRACKED_VEHICLE
import fi.opendefence.atak.main.core.symbol.SectorModifier.WHEELED
import fi.opendefence.atak.main.core.symbol.SectorModifier.WHEELED_VEHICLE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ModifiersTest {
    private fun offered(
        identity: Identity,
        set: SymbolSet,
        entity: String = "121100",
    ) = MilSymbol(identity, set, entity).offered

    @Test
    fun `the enemy gets what fits a unit, a vehicle and a drone`() {
        val unit = listOf(HEADQUARTERS, TASK_FORCE, FEINT_DUMMY, ARMOURED, WHEELED, TRACKED, AIRBORNE, SNIPER)
        assertEquals(unit, offered(Identity.HOSTILE, SymbolSet.LAND_UNIT))
        assertEquals(
            listOf(FEINT_DUMMY, ARMOURED_VEHICLE, WHEELED_VEHICLE, TRACKED_VEHICLE),
            offered(Identity.HOSTILE, SymbolSet.LAND_EQUIPMENT),
        )
        assertEquals(listOf(FEINT_DUMMY, RECONNAISSANCE, ATTACK), offered(Identity.HOSTILE, SymbolSet.AIR))
        assertEquals(emptyList(), offered(Identity.HOSTILE, SymbolSet.LAND_CIVILIAN))
    }

    @Test
    fun `unknown gets only what an observer sees, never an HQ, task force or dummy`() {
        assertEquals(listOf(ARMOURED, WHEELED, TRACKED, SKI), offered(Identity.UNKNOWN, SymbolSet.LAND_UNIT, "000000"))
        assertEquals(listOf(ARMOURED_VEHICLE, WHEELED_VEHICLE, TRACKED_VEHICLE), offered(Identity.UNKNOWN, SymbolSet.LAND_EQUIPMENT))
        assertEquals(listOf(RECONNAISSANCE, ATTACK), offered(Identity.UNKNOWN, SymbolSet.AIR))
        assertEquals(emptyList(), offered(Identity.UNKNOWN, SymbolSet.LAND_CIVILIAN, "110300"), "a person")
    }

    @Test
    fun `neutral gets civilians', rescuers' and a local army's own`() {
        assertEquals(listOf(REFUGEES, AID_ORGANISATION, LEADER), offered(Identity.NEUTRAL, SymbolSet.LAND_CIVILIAN, "110400"))
        listOf("200000", "200700", "201300", "141000", "141800", "190000").forEach {
            assertEquals(listOf(RIOT_CONTROL, DOG), offered(Identity.NEUTRAL, SymbolSet.LAND_UNIT, it), it)
        }
        listOf("121100", "120500", "201400", "199999", "141100").forEach {
            assertEquals(listOf(HEADQUARTERS, ARMOURED, WHEELED, TRACKED), offered(Identity.NEUTRAL, SymbolSet.LAND_UNIT, it), it)
        }
        assertEquals(emptyList(), offered(Identity.NEUTRAL, SymbolSet.LAND_EQUIPMENT, "160100"))
        assertEquals(emptyList(), offered(Identity.NEUTRAL, SymbolSet.AIR, "110300"))
    }

    @Test
    fun `friendly is unchanged, HQ, task force and dummy on land units`() {
        assertEquals(listOf(HEADQUARTERS, TASK_FORCE, FEINT_DUMMY), offered(Identity.FRIEND, SymbolSet.LAND_UNIT))
        assertEquals(emptyList(), offered(Identity.FRIEND, SymbolSet.LAND_EQUIPMENT))
        assertEquals(emptyList(), offered(Identity.FRIEND, SymbolSet.AIR))
    }

    @Test
    fun `a control point gets none, and every offer fits its symbol's set`() {
        Identity.entries.forEach { assertEquals(emptyList(), offered(it, SymbolSet.CONTROL, "160100")) }
        for (identity in Identity.entries) {
            for (set in SymbolSet.entries) {
                val symbol = MilSymbol(identity, set, if (set == SymbolSet.CONTROL) "160100" else "200700")
                val all =
                    symbol.offered.fold(symbol) { s, m ->
                        if (m is SectorModifier &&
                            s.sectors.any { it.sector == m.sector }
                        ) {
                            s
                        } else {
                            s.toggled(m)
                        }
                    }
                assertEquals(all, parseSidc(all.sidc), "$identity $set")
            }
        }
    }

    @Test
    fun `a sector modifier replaces its sector's other one, and an indicator replaces the other indicators`() {
        val unit = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100")
        val wheeled = unit.toggled(WHEELED)
        assertEquals(setOf(WHEELED), wheeled.sectors)
        assertEquals(setOf(TRACKED), wheeled.toggled(TRACKED).sectors)
        assertEquals(setOf(TRACKED, ARMOURED), wheeled.toggled(TRACKED).toggled(ARMOURED).sectors)
        assertEquals(emptySet(), wheeled.toggled(WHEELED).sectors)
        val tf = unit.toggled(HEADQUARTERS).toggled(TASK_FORCE)
        assertEquals(setOf(TASK_FORCE), tf.indicators)
        assertEquals("10061004001211000000", tf.sidc)
        assertEquals(emptySet(), tf.toggled(TASK_FORCE).indicators)
        assertEquals(setOf(TASK_FORCE), tf.toggled(WHEELED).indicators, "the slots are apart")
        val both = unit.copy(indicators = setOf(HEADQUARTERS, TASK_FORCE))
        assertEquals(both, parseSidc("10061006001211000000"), "an HQ task force from elsewhere still reads")
        assertEquals(setOf(TASK_FORCE), both.toggled(HEADQUARTERS).indicators)
        assertEquals(setOf(FEINT_DUMMY), both.toggled(FEINT_DUMMY).indicators)
    }

    @Test
    fun `a modifier the set cannot carry changes nothing`() {
        val unit = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100")
        assertEquals(unit, unit.toggled(REFUGEES))
        assertEquals(unit, unit.toggled(ARMOURED_VEHICLE))
        val car = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_EQUIPMENT, "160100")
        assertEquals(car, car.toggled(HEADQUARTERS))
        assertEquals(car, car.toggled(TRACKED))
        val group = MilSymbol(Identity.NEUTRAL, SymbolSet.LAND_CIVILIAN, "110400")
        assertEquals(group, group.toggled(FEINT_DUMMY))
    }

    @Test
    fun `a new identity or type keeps only what is offered for it`() {
        val enemy =
            MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON, indicators = setOf(HEADQUARTERS, FEINT_DUMMY))
                .copy(sectors = setOf(ARMOURED, AIRBORNE))
        val unknown = enemy.copy(identity = Identity.UNKNOWN).offeredOnly()
        assertEquals(MilSymbol(Identity.UNKNOWN, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON, sectors = setOf(ARMOURED)), unknown)
        val neutral = enemy.copy(identity = Identity.NEUTRAL).offeredOnly()
        assertEquals(setOf(HEADQUARTERS), neutral.indicators)
        assertEquals(setOf(ARMOURED), neutral.sectors)
        val police = neutral.copy(entity = "200700").offeredOnly()
        assertTrue(police.indicators.isEmpty() && police.sectors.isEmpty())
        assertEquals(enemy, enemy.offeredOnly())
    }
}
