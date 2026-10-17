package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals

class SkippedTest {
    private val squad = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.SQUAD).sidc
    private val enemy = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON).sidc

    private fun units(range: IntRange) = range.map { "u$it|U$it|$squad|" }

    @Test
    fun `an ORBAT under the cap skips only malformed lines`() {
        assertEquals(Skipped(0, 0), Skipped.orbat(null))
        assertEquals(Skipped(2, 0), Skipped.orbat((units(1..3) + "bad" + "u9|U9|$squad|nobody").joinToString("\n")))
    }

    @Test
    fun `the lines after the last unit the cap allows are over it, whatever they hold`() {
        val text = (listOf("bad") + units(1..250) + "  " + "also bad" + units(251..Orbat.MAX_UNITS + 5) + "bad again").joinToString("\n")
        assertEquals(Skipped(2, 6), Skipped.orbat(text))
        assertEquals(8, Orbat.parse(text).skipped, "the same lines the parse skipped")
        assertEquals(Skipped(0, 0), Skipped.orbat(units(1..Orbat.MAX_UNITS).joinToString("\n")), "exactly the cap")
    }

    @Test
    fun `favourites past the cap are over it, the bad ones malformed`() {
        val good = (1..Palette.MAX_ENTRIES + 2).map { "$enemy|Inf $it" }
        val text = (good + "bad" + "$squad|Friend").joinToString("\n")
        assertEquals(Skipped(2, 2), Skipped.palette(text, Identity.HOSTILE))
        assertEquals(4, Palette.parse(text, Identity.HOSTILE, Palette.DEFAULT_ENEMY).skipped, "the same lines the parse skipped")
        assertEquals(Skipped(0, 0), Skipped.palette("", Identity.HOSTILE))
    }
}
