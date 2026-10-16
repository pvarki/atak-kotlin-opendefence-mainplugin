package fi.opendefence.atak.main.core.symbol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MilSymbolTest {
    private val infantry = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON)

    @Test
    fun `hostile infantry platoon matches the code ATAK drew in spike S0-2`() {
        assertEquals("10061000141211000000", infantry.sidc)
        assertEquals("a-h-G-U-C-I", infantry.cotType)
    }

    @Test
    fun `status and indicators take digits 7 and 8`() {
        val hq = infantry.copy(status = Status.DESTROYED, indicators = setOf(HqTfDummy.HEADQUARTERS, HqTfDummy.TASK_FORCE))
        assertEquals("10061046141211000000", hq.sidc)
        assertEquals("10061010141211000000", infantry.copy(status = Status.ANTICIPATED).sidc)
    }

    @Test
    fun `cot falls back to the set when the entity is not mapped`() {
        assertEquals("a-u-G", MilSymbol(Identity.UNKNOWN, SymbolSet.LAND_UNIT, "000000").cotType)
        assertEquals("a-h-G-U", MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121105").cotType)
        assertEquals("a-h-A-M-F-Q", MilSymbol(Identity.HOSTILE, SymbolSet.AIR, "110300").cotType)
        assertEquals("a-u-G", MilSymbol(Identity.UNKNOWN, SymbolSet.LAND_CIVILIAN, "110300").cotType)
    }

    @Test
    fun `a type is the symbol without size, indicators or state`() {
        val hq = infantry.copy(status = Status.DESTROYED, indicators = setOf(HqTfDummy.HEADQUARTERS))
        assertEquals(MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100"), hq.type)
    }

    @Test
    fun `only land units carry an echelon`() {
        assertFailsWith<IllegalArgumentException> { MilSymbol(Identity.HOSTILE, SymbolSet.AIR, "110300", Echelon.SQUAD) }
        assertFailsWith<IllegalArgumentException> { MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "12110") }
        val car = infantry.copy(indicators = setOf(HqTfDummy.HEADQUARTERS)).withEntity(SymbolSet.LAND_EQUIPMENT, "160103")
        assertEquals(MilSymbol(Identity.HOSTILE, SymbolSet.LAND_EQUIPMENT, "160103"), car)
        assertEquals(infantry.copy(entity = "120500"), infantry.withEntity(SymbolSet.LAND_UNIT, "120500"))
        assertTrue(MilSymbol(Identity.HOSTILE, SymbolSet.AIR, "110300").isAirborne)
    }

    @Test
    fun `every symbol round-trips through its code`() {
        for (identity in Identity.entries) {
            for (set in SymbolSet.entries) {
                for (status in Status.entries) {
                    val echelons = if (set == SymbolSet.LAND_UNIT) Echelon.entries else listOf(Echelon.NONE)
                    for (echelon in echelons) {
                        val entity = if (set == SymbolSet.CONTROL) "160100" else "121100"
                        val symbol = MilSymbol(identity, set, entity, echelon, status)
                        assertEquals(symbol, parseSidc(symbol.sidc))
                        val all = MilSymbol(identity, SymbolSet.LAND_UNIT, "121100", echelon, status, HqTfDummy.entries.toSet())
                        assertEquals(all, parseSidc(all.sidc))
                    }
                }
            }
        }
    }

    @Test
    fun `codes ODMain cannot draw are refused`() {
        val refused =
            listOf(
                "",
                "1006100014121100000", // 19 digits
                "1006100014121100000x", // not a digit
                "11061000141211000000", // version 11
                "10161000141211000000", // context 1, exercise
                "10051000141211000000", // identity 5, suspect
                "10062500001101000000", // symbol set 25, a boundary line, not a point
                "10061020141211000000", // status 2
                "10061008141211000000", // indicators 8
                "10061000191211000000", // echelon 19
                "10061000141211000001", // a sector modifier
                "10060102001103000000", // an air symbol with an HQ
                "10011500111601030000", // equipment with an echelon
            )
        refused.forEach { assertNull(parseSidc(it), it) }
    }

    @Test
    fun `a symbol table entry takes the picker's identity and nothing else`() {
        assertEquals(infantry.copy(echelon = Echelon.NONE), fromSymbolTable("10031012161211001234", Identity.HOSTILE))
        assertNull(fromSymbolTable("10032500001101000000", Identity.HOSTILE)) // a control measure
        assertNull(fromSymbolTable("1003101216121100123", Identity.HOSTILE))
    }
}
