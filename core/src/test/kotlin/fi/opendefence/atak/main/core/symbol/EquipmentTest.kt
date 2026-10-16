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
        assertEquals(Equipment.forSymbol(symbol(SymbolSet.AIR, "110300")), Equipment.forSymbol(symbol(SymbolSet.LAND_UNIT, "121900")))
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
    fun `a type changes only the text`() {
        val tanks = symbol(SymbolSet.LAND_UNIT, "120500").copy(echelon = Echelon.PLATOON)
        assertEquals(tanks, Equipment.T72.applyTo(tanks))
        assertEquals("T-72", Equipment.T72.type)
    }
}
