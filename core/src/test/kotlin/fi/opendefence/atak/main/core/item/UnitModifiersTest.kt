package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals

class UnitModifiersTest {
    private val armour = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "120500", Echelon.PLATOON)
    private val tanks = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_EQUIPMENT, "120200", count = 3)
    private val drones = MilSymbol(Identity.HOSTILE, SymbolSet.AIR, "110300", count = 3)

    @Test
    fun `a land unit's type goes in H, which ATAK draws there, and V stays for equipment and air`() {
        assertEquals(mapOf("C" to "", "H" to "T-72", "V" to ""), UnitModifiers.of(armour, "T-72"))
        val group = MilSymbol(Identity.NEUTRAL, SymbolSet.LAND_CIVILIAN, "110400")
        assertEquals(mapOf("C" to "", "H" to "Red Cross", "V" to ""), UnitModifiers.of(group, "Red Cross"))
        assertEquals(mapOf("C" to "", "H" to "", "V" to "Lancet"), UnitModifiers.of(drones.copy(count = null), "Lancet"))
    }

    @Test
    fun `equipment's count goes in C, air's nowhere ATAK draws`() {
        assertEquals(mapOf("C" to "3", "H" to "", "V" to "T-72"), UnitModifiers.of(tanks, "T-72"))
        assertEquals(mapOf("C" to "", "H" to "", "V" to "Shahed"), UnitModifiers.of(drones, "Shahed"))
    }

    @Test
    fun `every field the mark does not use is sent empty, so an item kept under its uid drops it`() {
        assertEquals(mapOf("C" to "", "H" to "", "V" to ""), UnitModifiers.of(armour, null))
        assertEquals(mapOf("C" to "3", "H" to "", "V" to ""), UnitModifiers.of(tanks, null))
        assertEquals(mapOf("C" to "", "H" to "", "V" to ""), UnitModifiers.of(drones, null))
    }
}
