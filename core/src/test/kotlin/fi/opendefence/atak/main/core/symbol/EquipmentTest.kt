package fi.opendefence.atak.main.core.symbol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EquipmentTest {
    private fun symbol(
        set: SymbolSet,
        entity: String,
        identity: Identity = Identity.HOSTILE,
    ) = MilSymbol(identity, set, entity)

    @Test
    fun `each symbol gets what fits it`() {
        assertEquals(listOf(Equipment.T72, Equipment.T80, Equipment.T90), Equipment.forSymbol(symbol(SymbolSet.LAND_UNIT, "120500")))
        assertEquals(Equipment.forSymbol(symbol(SymbolSet.AIR, "110300")), Equipment.forSymbol(symbol(SymbolSet.AIR, "110400")))
        assertEquals(
            listOf(Equipment.MULTIROTOR, Equipment.FIXED_WING_ELECTRIC, Equipment.FIXED_WING_COMBUSTION),
            Equipment.forSymbol(symbol(SymbolSet.LAND_UNIT, "121900")),
            "a drone unit keeps its symbol",
        )
        assertEquals(
            Equipment.forSymbol(symbol(SymbolSet.LAND_UNIT, "120500")),
            Equipment.forSymbol(symbol(SymbolSet.LAND_EQUIPMENT, "120200")),
        )
        assertTrue(Equipment.forSymbol(symbol(SymbolSet.LAND_UNIT, "121100")).isEmpty())
    }

    @Test
    fun `a vehicle keeps the list it came from`() {
        val unknown = symbol(SymbolSet.LAND_UNIT, "000000", Identity.UNKNOWN).copy(echelon = Echelon.SQUAD)
        val suv = Equipment.CAR_SUV.applyTo(unknown)
        assertEquals(MilSymbol(Identity.UNKNOWN, SymbolSet.LAND_EQUIPMENT, "160401"), suv)
        assertEquals(Equipment.forSymbol(unknown), Equipment.forSymbol(suv))
        assertEquals(MilSymbol(Identity.UNKNOWN, SymbolSet.LAND_UNIT, "000000"), Equipment.GENERAL.applyTo(suv))
    }

    @Test
    fun `a drone's airframe is its symbol, its engine its type`() {
        val drone = symbol(SymbolSet.AIR, "110300").copy(sectors = setOf(SectorModifier.RECONNAISSANCE))
        val quad = Equipment.UA_MULTIROTOR.applyTo(drone)
        assertEquals(drone.copy(entity = "110400"), quad, "a multirotor is a vertical-takeoff UAV, its task kept")
        assertEquals(drone, Equipment.UA_WING_ELECTRIC.applyTo(quad))
        assertEquals("Electric", Equipment.UA_WING_ELECTRIC.type)
        val team = symbol(SymbolSet.LAND_UNIT, "121900")
        assertEquals(team, Equipment.MULTIROTOR.applyTo(team), "a drone unit stays a unit")
    }

    @Test
    fun `a type changes only the text`() {
        val tanks = symbol(SymbolSet.LAND_UNIT, "120500").copy(echelon = Echelon.PLATOON)
        assertEquals(tanks, Equipment.T72.applyTo(tanks))
        assertEquals("T-72", Equipment.T72.type)
    }

    @Test
    fun `a neutral gets rescuers' vehicles`() {
        val general = Equipment.forSymbol(symbol(SymbolSet.LAND_UNIT, "000000", Identity.UNKNOWN))
        val extras = listOf(Equipment.AMBULANCE, Equipment.FIRE_ENGINE, Equipment.POLICE_CAR, Equipment.VAN_BUS)
        val person = symbol(SymbolSet.LAND_CIVILIAN, "110300", Identity.NEUTRAL)
        val car = symbol(SymbolSet.LAND_EQUIPMENT, "160100", Identity.NEUTRAL)
        assertEquals(general + extras, Equipment.forSymbol(person))
        assertEquals(general + extras, Equipment.forSymbol(car))
        val ambulance = Equipment.AMBULANCE.applyTo(person)
        assertEquals(MilSymbol(Identity.NEUTRAL, SymbolSet.LAND_EQUIPMENT, "230100"), ambulance)
        assertEquals(general + extras, Equipment.forSymbol(ambulance), "an ambulance keeps the list it came from")
        assertEquals(
            listOf(Equipment.UA_MULTIROTOR, Equipment.UA_VTOL_WING, Equipment.UA_WING_ELECTRIC, Equipment.UA_WING_COMBUSTION),
            Equipment.forSymbol(symbol(SymbolSet.AIR, "110300", Identity.NEUTRAL)),
            "drones by airframe and engine, as on every side",
        )
        assertEquals(
            listOf(Equipment.T72, Equipment.T80, Equipment.T90),
            Equipment.forSymbol(symbol(SymbolSet.LAND_UNIT, "120500", Identity.NEUTRAL)),
            "a local army's tanks",
        )
    }

    @Test
    fun `unknown, the enemy and friendly keep their lists`() {
        for (identity in listOf(Identity.UNKNOWN, Identity.HOSTILE, Identity.FRIEND)) {
            val person = Equipment.forSymbol(symbol(SymbolSet.LAND_CIVILIAN, "110300", identity))
            assertEquals(Equipment.forSymbol(symbol(SymbolSet.LAND_UNIT, "000000", identity)), person, "$identity")
            assertTrue(Equipment.AMBULANCE !in person, "$identity")
            assertEquals(4, Equipment.forSymbol(symbol(SymbolSet.AIR, "110300", identity)).size, "$identity")
            assertTrue(Equipment.forSymbol(symbol(SymbolSet.LAND_EQUIPMENT, "230100", identity)).isEmpty(), "$identity")
        }
    }
}
