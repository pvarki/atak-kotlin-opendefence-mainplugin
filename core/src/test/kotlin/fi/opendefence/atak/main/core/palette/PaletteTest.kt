package fi.opendefence.atak.main.core.palette

import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.HqTfDummy
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.Status
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PaletteTest {
    private val infPlatoon = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON)
    private val tankCompany = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "120500", Echelon.COMPANY)

    @Test
    fun `parses admin lines in order`() {
        val text = "${infPlatoon.sidc}|Jalkaväkijoukkue\n\n  ${tankCompany.sidc} | Tank coy  \n"
        assertEquals(
            Palette(listOf(PaletteEntry(infPlatoon, "Jalkaväkijoukkue"), PaletteEntry(tankCompany, "Tank coy"))),
            Palette.parse(text, Identity.HOSTILE, Palette.DEFAULT_ENEMY),
        )
    }

    @Test
    fun `blank, absent or oversized config falls back to the default`() {
        assertSame(Palette.DEFAULT_ENEMY, Palette.parse(null, Identity.HOSTILE, Palette.DEFAULT_ENEMY))
        assertSame(Palette.DEFAULT_ENEMY, Palette.parse(" \n \n", Identity.HOSTILE, Palette.DEFAULT_ENEMY))
        val huge = "${infPlatoon.sidc}|Inf\n".repeat(10_000)
        assertSame(Palette.DEFAULT_ENEMY, Palette.parse(huge, Identity.HOSTILE, Palette.DEFAULT_ENEMY))
    }

    @Test
    fun `skips and counts malformed lines`() {
        val friend = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON)
        val lines =
            listOf(
                "${infPlatoon.sidc}|Good",
                "${infPlatoon.sidc}", // no label
                "${infPlatoon.sidc}|", // empty label
                "${infPlatoon.sidc}|a|b", // too many fields
                "${infPlatoon.sidc}|${"x".repeat(25)}", // label too long
                "${infPlatoon.sidc}|bad\u0007bell", // control character
                "${infPlatoon.sidc}|evil‮etirw", // bidi override
                "${friend.sidc}|Friend", // wrong identity for this palette
                "10062500001101000000|Boundary", // a control measure line, not a point
                "not-a-code|Label",
                "${infPlatoon.sidc}|${"y".repeat(300)}", // line too long
            )
        val palette = Palette.parse(lines.joinToString("\n"), Identity.HOSTILE, Palette.DEFAULT_ENEMY)
        assertEquals(listOf(PaletteEntry(infPlatoon, "Good")), palette.entries)
        assertEquals(lines.size - 1, palette.skipped)
    }

    @Test
    fun `keeps at most twelve entries`() {
        val text = (1..15).joinToString("\n") { "${infPlatoon.sidc}|Inf $it" }
        val palette = Palette.parse(text, Identity.HOSTILE, Palette.DEFAULT_ENEMY)
        assertEquals(Palette.MAX_ENTRIES, palette.entries.size)
        assertEquals(3, palette.skipped)
    }

    @Test
    fun `types drop size, indicators and state, and merge`() {
        val squad = infPlatoon.copy(echelon = Echelon.SECTION, status = Status.DESTROYED, indicators = setOf(HqTfDummy.HEADQUARTERS))
        val palette = Palette(listOf(PaletteEntry(infPlatoon, "Jv"), PaletteEntry(squad, "Jv-ryhmä"), PaletteEntry(tankCompany, "Pv")))
        assertEquals(listOf(PaletteEntry(infPlatoon.type, "Jv"), PaletteEntry(tankCompany.type, "Pv")), palette.types())
    }

    @Test
    fun `defaults are types and carry the right identities`() {
        val all =
            Palette.DEFAULT_ENEMY.entries + Palette.DEFAULT_UNKNOWN.entries + Palette.DEFAULT_NEUTRAL.entries +
                Palette.DEFAULT_FRIENDLY.entries
        assertTrue(all.all { it.symbol == it.symbol.type })
        assertTrue(Palette.DEFAULT_ENEMY.entries.all { it.symbol.identity == Identity.HOSTILE && it.label.length <= 24 })
        assertTrue(Palette.DEFAULT_UNKNOWN.entries.all { it.symbol.identity == Identity.UNKNOWN && it.label.length <= 24 })
        assertTrue(Palette.DEFAULT_NEUTRAL.entries.all { it.symbol.identity == Identity.NEUTRAL && it.label.length <= 24 })
        assertTrue(Palette.DEFAULT_FRIENDLY.entries.all { it.symbol.identity == Identity.FRIEND && it.label.length <= 24 })
    }

    @Test
    fun `a palette goes out as text and comes back the same`() {
        val palette = Palette.DEFAULT_ENEMY
        assertEquals(palette.entries, Palette.parse(palette.format(), Identity.HOSTILE, Palette(emptyList())).entries)
    }
}
