package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.symbol.CotTypes
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.Status
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarkReaderTest {
    private val tank = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON, Status.DESTROYED)

    private fun read(
        title: String? = "171242OCT26-T-72",
        remarks: String? = null,
        vararg metas: Pair<String, String>,
    ) = MarkReader.read(ItemFacts(title, remarks, metas.toMap()))

    @Test
    fun `a mark ODMain placed reads back whole`() {
        val fill =
            read(
                "171242OCT26-T-72",
                "  2 BMP​ dug in \n",
                "milsym" to tank.sidc,
                "milsym.modifier.V" to "T-72",
                "odmain.v" to "1",
                "odmain.k" to "obs",
                "odmain.a" to "dig",
                "odmain.h" to "90",
                "odmain.o" to "ALPHA-2",
                "odmain.u" to "1J",
            )
        assertEquals(tank, fill.symbol)
        assertEquals(Status.DESTROYED, fill.status)
        assertEquals("171242OCT26", fill.dtg, "an older mark's, from its title")
        assertEquals("T-72", fill.name)
        assertEquals("2 BMP dug in", fill.remarks, "cleaned, as anything received")
        assertEquals("T-72", fill.equipmentType)
        assertEquals(90, fill.heading)
        assertEquals(Observation(activity = Activity.DIGGING_IN, heading = 90, owner = "ALPHA-2", unit = "1J"), fill.observation)
        assertNull(fill.colour)
    }

    @Test
    fun `what cannot be read is null, and the popup keeps its own`() {
        val fill =
            read(
                null,
                " \n",
                "milsym" to "not a code",
                "milsym.modifier.V" to "x".repeat(25),
                "milsym.modifier.Q" to "360",
                "odmain.v" to "1",
                "odmain.k" to "obs",
                "odmain.h" to "999",
            )
        assertNull(fill.symbol)
        assertNull(fill.status)
        assertNull(fill.dtg)
        assertNull(fill.name)
        assertNull(fill.remarks)
        assertNull(fill.equipmentType)
        assertNull(fill.heading)
        assertNull(fill.observation, "a malformed detail is dropped whole")
        assertEquals(MarkFill(null, null, null, null, null, null, null, null, null), read(null))
    }

    @Test
    fun `a title without a stamp is all name, and a long name keeps its stamp`() {
        assertNull(read("PANSSARI").dtg)
        assertEquals("PANSSARI", read("PANSSARI").name)
        val long = read("171242OCT26-" + "N".repeat(30))
        assertEquals("171242OCT26", long.dtg)
        assertNull(long.name)
    }

    @Test
    fun `the DTG comes from the remarks, and the description is the text after it`() {
        val fill = read("PANSSARI", "181423OCT26\n2 BMP\ndug in")
        assertEquals("181423OCT26", fill.dtg)
        assertEquals("PANSSARI", fill.name)
        assertEquals("2 BMP\ndug in", fill.remarks)
        assertEquals("181423OCT26", read("171242OCT26-PANSSARI", "181423OCT26").dtg, "the remarks' before the title's")
        assertEquals("181423BOCT2026", read("PANSSARI", "181423BOCT2026\n2 BMP").dtg)
        assertEquals("171242BOCT2026", read("171242BOCT2026-T-72", null).dtg, "a title's stamp, new form")
        assertEquals("T-72", read("171242BOCT2026-T-72", null).name)
        assertNull(read("PANSSARI", "181423OCT26").remarks)
        assertEquals("2 BMP", read("PANSSARI", "2 BMP").remarks, "remarks without a DTG are all description")
    }

    @Test
    fun `a direction without the detail comes from the symbol's modifier`() {
        assertEquals(45, read("X", null, "milsym.modifier.Q" to "45").heading)
        assertNull(read("X", null, "milsym.modifier.Q" to "-5").heading)
    }

    @Test
    fun `a unit's own coloured point reads its colour from its icon`() {
        assertEquals(-5288994, read("X", null, "iconsetpath" to "COT_MAPPING_SPOTMAP/b-m-p-s-m/-5288994").colour)
        assertNull(read("X", null, "iconsetpath" to "COT_MAPPING_SPOTMAP/b-m-p-s-m/purple").colour)
        assertNull(read("X", null, "iconsetpath" to "34ae1613-9645-4222-a9d2-e5f243dea2865/Military/a.png").colour)
    }

    @Test
    fun `a line's state reads from its code, and changes in it`() {
        val line = "10032500001517000000" // a friendly objective: an area, not a point
        assertNull(read("X", null, "milsym" to line).symbol)
        assertEquals(Status.PRESENT, read("X", null, "milsym" to line).status)
        assertEquals("10032540001517000000", MarkReader.withStatus(line, Status.DESTROYED))
        assertNull(MarkReader.withStatus("1006", Status.DESTROYED))
        assertNull(read("X", null, "milsym" to "10032590001517000000").status, "no such state")
    }

    @Test
    fun `a mark ATAK keeps in version 11 reads as the one ODMain places, and a status change keeps 11`() {
        val atak = "11061040141211000000" // the destroyed platoon as ATAK keeps it
        val fill = read("X", null, "milsym" to atak)
        assertEquals(tank, fill.symbol)
        assertEquals(Status.DESTROYED, fill.status)
        assertEquals("11061000141211000000", MarkReader.withStatus(atak, Status.PRESENT))
        assertEquals("10061000141211000000", MarkReader.withStatus("10061040141211000000", Status.PRESENT), "version 10 keeps 10")
        val line = "11032500001517000000"
        assertEquals(Status.PRESENT, read("X", null, "milsym" to line).status)
        assertEquals("11032540001517000000", MarkReader.withStatus(line, Status.DESTROYED))
        assertEquals(Status.DESTROYED, read("X", null, "milsym" to "11032540001517000000").status)
    }

    @Test
    fun `it copies only its own keys`() {
        assertTrue("milsym" in MarkReader.KEYS)
        assertTrue("odmain.u" in MarkReader.KEYS)
        assertTrue(listOf("C", "H", "V").all { "milsym.modifier.$it" in MarkReader.KEYS })
        assertEquals(MarkReader.KEYS.distinct(), MarkReader.KEYS)
    }

    private val table = CotTypes.parse("SUGPUCAT--*****,101205000000")

    @Test
    fun `a code that does not parse takes side and function from the type`() {
        val fill =
            MarkReader.read(ItemFacts("X", null, mapOf("milsym" to "110310001205000000000000000000"), "a-f-G-U-C-A-T"), table)
        val symbol = assertNotNull(fill.symbol)
        assertEquals(Identity.FRIEND, symbol.identity)
        assertEquals("120500", symbol.entity)
        assertEquals(Status.PRESENT, fill.status)
    }

    @Test
    fun `no code takes the type, and a code that parses wins`() {
        val noCode = MarkReader.read(ItemFacts("X", null, emptyMap(), "a-f-G-U-C-A-T"), table)
        assertEquals(MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "120500"), noCode.symbol)
        val hostileInfantry = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100")
        val parsed = MarkReader.read(ItemFacts("X", null, mapOf("milsym" to hostileInfantry.sidc), "a-f-G-U-C-A-T"), table)
        assertEquals(hostileInfantry, parsed.symbol)
    }

    @Test
    fun `neither gives no symbol`() {
        assertNull(MarkReader.read(ItemFacts("X", null, emptyMap(), "a-f-G-U-C-I"), table).symbol, "a type the table lacks")
        assertNull(MarkReader.read(ItemFacts("X", null, emptyMap(), "b-m-p-s-m"), table).symbol)
        assertNull(MarkReader.read(ItemFacts("X", null, emptyMap(), null), table).status)
    }

    @Test
    fun `a land unit's type reads from V when set, else from H, where ODMain writes it`() {
        val armour = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "120500").sidc
        assertEquals("T-72", read("X", null, "milsym" to armour, "milsym.modifier.H" to "T-72").equipmentType)
        assertEquals(
            "T-80",
            read("X", null, "milsym" to armour, "milsym.modifier.V" to "T-80", "milsym.modifier.H" to "T-72").equipmentType,
        )
        assertEquals("T-72", read("X", null, "milsym" to armour, "milsym.modifier.V" to "", "milsym.modifier.H" to "T-72").equipmentType)
        assertNull(read("X", null, "milsym.modifier.V" to "", "milsym.modifier.H" to "").equipmentType)
    }

    @Test
    fun `a count reads from C, else from the detail, on equipment and air only`() {
        val tanks = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_EQUIPMENT, "120200", count = 3)
        val obs = arrayOf("odmain.v" to "1", "odmain.k" to "obs", "odmain.n" to "4")
        assertEquals(tanks, read("X", null, "milsym" to tanks.sidc, "milsym.modifier.C" to "3", *obs).symbol)
        assertEquals(tanks.copy(count = 4), read("X", null, "milsym" to tanks.sidc, "milsym.modifier.C" to "", *obs).symbol)
        assertEquals(tanks.copy(count = null), read("X", null, "milsym" to tanks.sidc, "milsym.modifier.C" to "1000").symbol)
        assertEquals(tank, read("X", null, "milsym" to tank.sidc, "milsym.modifier.C" to "3", *obs).symbol, "a unit has no count")
    }

    @Test
    fun `an air symbol's title gives its name back without the count`() {
        val drones = MilSymbol(Identity.HOSTILE, SymbolSet.AIR, "110300", count = 3)
        val obs = arrayOf("odmain.v" to "1", "odmain.k" to "obs", "odmain.n" to "3")
        val fill = read("171242OCT26-3× Lancet", null, "milsym" to drones.sidc, *obs)
        assertEquals(drones, fill.symbol)
        assertEquals("Lancet", fill.name)
        val long = "N".repeat(24)
        assertEquals(long, read("171242OCT26-3× $long", null, "milsym" to drones.sidc, *obs).name, "the count is not the name's")
        assertEquals("3× Lancet", read("171242OCT26-3× Lancet", null, "milsym" to drones.sidc).name, "no count, nothing to take off")
        val four = arrayOf("odmain.v" to "1", "odmain.k" to "obs", "odmain.n" to "4")
        assertEquals("Lancet", read("171242OCT26-3× Lancet", null, "milsym" to drones.sidc, *four).name, "a count since changed")
    }
}
