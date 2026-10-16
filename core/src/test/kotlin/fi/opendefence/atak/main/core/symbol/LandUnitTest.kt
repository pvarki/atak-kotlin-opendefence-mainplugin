package fi.opendefence.atak.main.core.symbol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LandUnitTest {
    @Test
    fun `hostile infantry platoon matches the code ATAK drew in spike S0-2`() {
        val symbol = LandUnitSymbol(Identity.HOSTILE, LandUnit.INFANTRY, Echelon.PLATOON)
        assertEquals("10061000141211000000", symbol.sidc)
        assertEquals("a-h-G-U-C-I", symbol.cotType)
    }

    @Test
    fun `an unspecified unit falls back to the bare ground type`() =
        assertEquals("a-f-G", LandUnitSymbol(Identity.FRIEND, LandUnit.UNSPECIFIED, Echelon.NONE).cotType)

    @Test
    fun `every palette symbol round-trips through its code`() {
        for (identity in Identity.entries) {
            for (unit in LandUnit.entries) {
                for (echelon in Echelon.entries) {
                    for (suspected in listOf(false, true)) {
                        val symbol = LandUnitSymbol(identity, unit, echelon, suspected)
                        assertEquals(20, symbol.sidc.length)
                        assertTrue(symbol.sidc.all { it.isDigit() })
                        assertTrue(Regex("a-[ufnh]-G(-[A-Z])*").matches(symbol.cotType))
                        assertEquals(symbol, parseLandUnitSidc(symbol.sidc))
                    }
                }
            }
        }
    }

    @Test
    fun `suspected uses status 1, the dashed frame`() =
        assertEquals("10061010141211000000", LandUnitSymbol(Identity.HOSTILE, LandUnit.INFANTRY, Echelon.PLATOON, suspected = true).sidc)

    @Test
    fun `codes outside the palette are refused`() {
        val refused =
            listOf(
                "",
                "1006100014121100000", // 19 digits
                "11061000141211000000", // version 11
                "10161000141211000000", // context 1, exercise
                "10061020141211000000", // status 2, present and fully capable: not a palette code
                "10051000141211000000", // identity 5, suspect
                "10061000191211000000", // echelon 19, division
                "10061000141211990000", // entity 121199
                "10061000141211000001", // a modifier
                "10062500001101000000", // a control measure, not a unit
            )
        refused.forEach { assertNull(parseLandUnitSidc(it), it) }
    }
}
