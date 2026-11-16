package fi.opendefence.atak.main.core.symbol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CotTypesTest {
    // Lines as ATAK's ms2525cd-mapping.csv has them; written here, not copied from the SDK.
    private val table =
        CotTypes.parse(
            """
            C Code,D code
            SUAPMFQ---*****,11103000000
            SUAPMFQR--*****,11103001800
            SUAPMHQ---*****,11104000000
            SUAP------*****,11100000000
            SUAPM-----*****,11100000000
            SUGPUCI---*****,101211000000
            G*GPOLKGS-****X,25140603
            not,a,line
            SUAPMFQX--*****,1110300xx00
            """.trimIndent(),
        )

    private fun drone(
        identity: Identity = Identity.HOSTILE,
        entity: String = "110300",
        vararg sectors: SectorModifier,
    ) = MilSymbol(identity, SymbolSet.AIR, entity, sectors = sectors.toSet())

    @Test
    fun `a symbol gets ATAK's own type, its modifiers first`() {
        assertEquals("a-h-A-M-F-Q-R", table.of(drone(Identity.HOSTILE, "110300", SectorModifier.RECONNAISSANCE)))
        assertEquals("a-u-A-M-F-Q", table.of(drone(Identity.UNKNOWN, "110300", SectorModifier.ATTACK)), "no row for attack")
        assertEquals("a-f-A-M-H-Q", table.of(drone(Identity.FRIEND, "110400")))
        assertEquals("a-n-G-U-C-I", table.of(MilSymbol(Identity.NEUTRAL, SymbolSet.LAND_UNIT, "121100")))
    }

    @Test
    fun `the more specific of two codes wins`() {
        assertEquals("a-h-A-M", table.of(drone(Identity.HOSTILE, "110000")))
    }

    @Test
    fun `what the table does not name is left to ODMain`() {
        assertNull(table.of(MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "120500")))
        assertNull(table.of(MilSymbol(Identity.HOSTILE, SymbolSet.CONTROL, "140603")), "a control measure")
        assertNull(CotTypes.NONE_KNOWN.of(drone()))
        assertEquals(5, table.size, "the graphic, the bad line and the header are skipped")
        assertEquals(0, CotTypes.parse("").size)
    }
}
