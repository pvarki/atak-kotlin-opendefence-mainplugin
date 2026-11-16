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
    // A drone's task (sector 1) and reach (sector 2), in the sheet's order, each checked against ATAK 5.8's smd.txt.
    private val airTasks =
        listOf(
            RECONNAISSANCE,
            ATTACK,
            SectorModifier.BOMBER,
            SectorModifier.JAMMER,
            SectorModifier.COMMUNICATIONS,
            SectorModifier.CARGO,
            SectorModifier.CLOSE_RANGE,
            SectorModifier.SHORT_RANGE,
            SectorModifier.MEDIUM_RANGE,
            SectorModifier.LONG_RANGE,
        )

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
        assertEquals(listOf(FEINT_DUMMY) + airTasks, offered(Identity.HOSTILE, SymbolSet.AIR))
        assertEquals(emptyList(), offered(Identity.HOSTILE, SymbolSet.LAND_CIVILIAN))
    }

    @Test
    fun `unknown gets only what an observer sees, never an HQ, task force or dummy`() {
        assertEquals(listOf(ARMOURED, WHEELED, TRACKED, SKI), offered(Identity.UNKNOWN, SymbolSet.LAND_UNIT, "000000"))
        assertEquals(listOf(ARMOURED_VEHICLE, WHEELED_VEHICLE, TRACKED_VEHICLE), offered(Identity.UNKNOWN, SymbolSet.LAND_EQUIPMENT))
        assertEquals(airTasks, offered(Identity.UNKNOWN, SymbolSet.AIR))
        assertEquals(airTasks, offered(Identity.UNKNOWN, SymbolSet.AIR, "110400"), "a vertical-takeoff UAV")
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
    fun `friendly gets HQ, task force and dummy on land units only`() {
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
    fun `a sector modifier replaces its sector's other one, and indicators combine`() {
        val unit = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100")
        val wheeled = unit.toggled(WHEELED)
        assertEquals(setOf(WHEELED), wheeled.sectors)
        assertEquals(setOf(TRACKED), wheeled.toggled(TRACKED).sectors)
        assertEquals(setOf(TRACKED, ARMOURED), wheeled.toggled(TRACKED).toggled(ARMOURED).sectors)
        assertEquals(emptySet(), wheeled.toggled(WHEELED).sectors)
        val both = unit.toggled(HEADQUARTERS).toggled(TASK_FORCE)
        assertEquals(setOf(HEADQUARTERS, TASK_FORCE), both.indicators)
        assertEquals("10061006001211000000", both.sidc, "an HQ task force")
        assertEquals(both, parseSidc(both.sidc))
        val all = both.toggled(FEINT_DUMMY)
        assertEquals("10061007001211000000", all.sidc, "a dummy HQ task force: every combination is a digit")
        assertEquals(all, parseSidc(all.sidc))
        assertEquals(setOf(TASK_FORCE), both.toggled(HEADQUARTERS).indicators)
        assertEquals(setOf(HEADQUARTERS, TASK_FORCE), both.toggled(WHEELED).indicators, "the sectors are apart")
        assertEquals(
            listOf(HEADQUARTERS, TASK_FORCE, ARMOURED, TRACKED),
            both.toggled(TRACKED).toggled(ARMOURED).modifiers,
            "the cell's order",
        )
        assertEquals(listOf(HEADQUARTERS, TASK_FORCE, FEINT_DUMMY), all.modifiers)
        assertEquals(emptyList(), unit.modifiers)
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

    @Test
    fun `a type picked keeps the size, indicators and sector modifiers set, where offered`() {
        val enemy =
            MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "000000", Echelon.PLATOON, Status.ANTICIPATED, setOf(HEADQUARTERS))
                .copy(sectors = setOf(ARMOURED, TRACKED))
        val armour = MilSymbol(Identity.UNKNOWN, SymbolSet.LAND_UNIT, "120500")
        assertEquals(
            MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "120500", Echelon.PLATOON, Status.ANTICIPATED, setOf(HEADQUARTERS))
                .copy(sectors = setOf(ARMOURED, TRACKED)),
            enemy.retyped(armour),
        )
        val unknown = enemy.copy(identity = Identity.UNKNOWN, indicators = emptySet())
        val vehicle = unknown.retyped(MilSymbol(Identity.UNKNOWN, SymbolSet.LAND_EQUIPMENT, "140100"))
        assertEquals(MilSymbol(Identity.UNKNOWN, SymbolSet.LAND_EQUIPMENT, "140100", status = Status.ANTICIPATED), vehicle)
        val three = vehicle.copy(count = 3)
        assertEquals(3, three.retyped(MilSymbol(Identity.UNKNOWN, SymbolSet.AIR, "110300")).count, "a count stays on a count")
        assertEquals(null, three.retyped(armour).count)
        assertEquals(Echelon.NONE, three.retyped(armour).echelon)
    }

    @Test
    fun `a type's own sector modifiers win, and the ones the type before brought go`() {
        val refugees = MilSymbol(Identity.NEUTRAL, SymbolSet.LAND_CIVILIAN, "110400", Echelon.SECTION, sectors = setOf(REFUGEES))
        val group = MilSymbol(Identity.NEUTRAL, SymbolSet.LAND_CIVILIAN, "110400")
        assertEquals(group.copy(echelon = Echelon.SECTION), refugees.retyped(group, given = setOf(REFUGEES)))
        val led = refugees.toggled(LEADER)
        assertEquals(setOf(LEADER), led.retyped(group, given = setOf(REFUGEES)).sectors, "what the user set stays")
        val aid = group.copy(sectors = setOf(AID_ORGANISATION))
        assertEquals(setOf(AID_ORGANISATION, LEADER), led.retyped(aid).sectors, "the type's own takes its sector")
    }

    @Test
    fun `a new identity keeps the sector modifiers the type brought`() {
        val refugees = MilSymbol(Identity.NEUTRAL, SymbolSet.LAND_CIVILIAN, "110400", sectors = setOf(REFUGEES)).toggled(LEADER)
        val given = setOf(REFUGEES)
        val unknown = refugees.reidentified(Identity.UNKNOWN, given)
        assertEquals(MilSymbol(Identity.UNKNOWN, SymbolSet.LAND_CIVILIAN, "110400", sectors = given), unknown, "the leader set here goes")
        assertEquals(refugees.copy(sectors = given), unknown.reidentified(Identity.NEUTRAL, given), "still refugees")
        val sniperHq = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100", indicators = setOf(HEADQUARTERS), sectors = setOf(SNIPER))
        val unknownSniper = sniperHq.reidentified(Identity.UNKNOWN, setOf(SNIPER))
        assertEquals(
            MilSymbol(Identity.UNKNOWN, SymbolSet.LAND_UNIT, "121100", sectors = setOf(SNIPER)),
            unknownSniper,
            "the HQ still goes",
        )
        assertEquals(sniperHq.copy(identity = Identity.UNKNOWN).offeredOnly(), sniperHq.reidentified(Identity.UNKNOWN))
    }

    @Test
    fun `recents keep the type's own sector modifiers, not the ones set here`() {
        val uav = MilSymbol(Identity.HOSTILE, SymbolSet.AIR, "110300", count = 12).toggled(RECONNAISSANCE)
        assertEquals(MilSymbol(Identity.HOSTILE, SymbolSet.AIR, "110300"), uav.remembered(emptySet()))
        val refugees =
            MilSymbol(Identity.NEUTRAL, SymbolSet.LAND_CIVILIAN, "110400", Echelon.SECTION, sectors = setOf(REFUGEES)).toggled(LEADER)
        assertEquals(refugees.copy(sectors = setOf(REFUGEES)), refugees.remembered(setOf(REFUGEES)), "its size stays")
        val hq = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "120500", indicators = setOf(HEADQUARTERS)).toggled(TRACKED)
        assertEquals(setOf(HEADQUARTERS), hq.remembered(emptySet()).indicators)
    }

    @Test
    fun `a favourite names a symbol with every sector modifier it brings`() {
        val group = MilSymbol(Identity.NEUTRAL, SymbolSet.LAND_CIVILIAN, "110400")
        val refugees = group.toggled(REFUGEES)
        val aid = group.toggled(AID_ORGANISATION)
        assertTrue(refugees.toggled(LEADER).isOf(refugees))
        assertTrue(refugees.isOf(group))
        assertTrue(!group.isOf(refugees), "refugees toggled off")
        assertTrue(!refugees.toggled(AID_ORGANISATION).isOf(refugees), "an aid organisation in their place")
        assertTrue(refugees.toggled(AID_ORGANISATION).isOf(aid))
        assertTrue(!group.isOf(MilSymbol(Identity.NEUTRAL, SymbolSet.LAND_CIVILIAN, "110300")), "another entity")
    }

    @Test
    fun `an ORBAT unit comes with its own size and modifiers`() {
        val mine = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.SQUAD, indicators = setOf(TASK_FORCE))
        val platoon = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON, indicators = setOf(HEADQUARTERS))
        assertEquals(platoon, mine.retyped(platoon))
    }
}
