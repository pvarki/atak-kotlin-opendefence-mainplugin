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

    // A 2525D key as the table writes it: set, entity, sector 1 and sector 2 modifiers.
    private fun key(
        entity: String,
        one: String = "00",
        two: String = "00",
    ) = "10$entity$one$two"

    @Test
    fun `a function has the key of its code`() {
        assertEquals("011103001800", table.keyOf("A-M-F-Q-R"))
        assertEquals("101211000000", table.keyOf("G-U-C-I"))
        assertEquals("011100000000", table.keyOf("A"))
    }

    @Test
    fun `a function the table has none for has no key`() {
        assertNull(table.keyOf("G-U-C-Z"))
        assertNull(table.keyOf("A-M-F-Q-X"), "the bad line is skipped")
        assertNull(table.keyOf(""))
        assertNull(CotTypes.NONE_KNOWN.keyOf("G-U-C-I"))
        assertNull(CotTypes.parse("x".repeat(1_000_001)).keyOf("G-U-C-I"))
    }

    @Test
    fun `a code that lost its 2525D code to a more specific one still has its key`() {
        val both = CotTypes.parse("SUGPUCI---*****,${key("121100")}\nSUGPUC----*****,${key("121100")}")
        assertEquals("a-h-G-U-C-I", both.of(MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100")))
        assertEquals(key("121100"), both.keyOf("G-U-C"))
        assertEquals(key("121100"), both.keyOf("G-U-C-I"))
    }

    @Test
    fun `of the keys of one function, the last line wins, as ATAK's own loader keeps it`() {
        val rows =
            listOf(
                "SUGPEVC---*****,111101000000",
                "SUGPEVC---*****,351200000000",
                "SUGPEVC---*****,151600000000",
            )
        assertEquals("151600000000", CotTypes.parse(rows.joinToString("\n")).keyOf("G-E-V-C"))
        assertEquals("111101000000", CotTypes.parse(rows.reversed().joinToString("\n")).keyOf("G-E-V-C"), "the order is the table's")
    }

    @Test
    fun `a land unit line before the equipment line of one function leaves the equipment`() {
        val parsed = CotTypes.parse("SUGPEWR---*****,101210000000\nSUGPEWR---*****,151101000000\nSUGPEWRR--*****,151101010000")
        assertEquals("151101000000", parsed.keyOf("G-E-W-R"))
        assertEquals("151101010000", parsed.keyOf("G-E-W-R-R"))
    }

    @Test
    fun `a key with its leading zero dropped, or with no sectors, is a 12-digit key`() {
        val short = CotTypes.parse("SUAPMFQ---*****,11103000000\nSUGPUCJ---*****,10121100")
        assertEquals("011103000000", short.keyOf("A-M-F-Q"))
        assertEquals(key("121100"), short.keyOf("G-U-C-J"))
    }
}
