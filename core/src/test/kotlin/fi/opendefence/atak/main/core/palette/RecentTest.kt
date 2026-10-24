package fi.opendefence.atak.main.core.palette

import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SectorModifier
import fi.opendefence.atak.main.core.symbol.Status
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals

class RecentTest {
    private val squad = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.SECTION) // a ryhmä, two dots
    private val mortar = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "130800")

    @Test
    fun `recents read back as written, with their unit ids`() {
        val recents = listOf(Recent(PaletteEntry(squad, "1R/1J"), "k-j1-r1"), Recent(PaletteEntry(mortar, "Mortar")))
        val text = formatRecents(recents)
        assertEquals("${squad.sidc}|1R/1J|k-j1-r1\n${mortar.sidc}|Mortar", text)
        assertEquals(recents, parseRecents(text, Identity.FRIEND))
    }

    @Test
    fun `a recent keeps sector modifiers but never a count`() {
        val tanks =
            MilSymbol(Identity.HOSTILE, SymbolSet.LAND_EQUIPMENT, "120200", sectors = setOf(SectorModifier.TRACKED_VEHICLE), count = 3)
        val read = parseRecents(formatRecents(listOf(Recent(PaletteEntry(tanks, "T-72")))), Identity.HOSTILE)
        assertEquals(listOf(Recent(PaletteEntry(tanks.copy(count = null), "T-72"))), read)
    }

    @Test
    fun `older recents without a unit still read`() {
        assertEquals(listOf(Recent(PaletteEntry(squad, "Inf"))), parseRecents("${squad.sidc}|Inf", Identity.FRIEND))
    }

    @Test
    fun `malformed lines and other identities are skipped`() {
        val hostile = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100")
        val lines =
            listOf(
                "${squad.sidc}|Good|u1",
                "${squad.sidc}", // no label
                "${squad.sidc}|${"x".repeat(25)}|u1", // label too long
                "${squad.sidc}|Bad id|no spaces", // not an id
                "${squad.sidc}|Long id|${"u".repeat(33)}",
                "${squad.sidc}|a|b|c", // too many fields
                "${hostile.sidc}|Enemy",
                "not-a-code|Label",
            )
        assertEquals(listOf(Recent(PaletteEntry(squad, "Good"), "u1")), parseRecents(lines.joinToString("\n"), Identity.FRIEND))
        assertEquals(emptyList(), parseRecents(null, Identity.FRIEND))
    }

    @Test
    fun `a placed type goes first, present and its label cut, once among at most the cap`() {
        val anticipated = mortar.copy(status = Status.ANTICIPATED)
        val recents = listOf(Recent(PaletteEntry(squad, "1R/1J"), "k-j1-r1"), Recent(PaletteEntry(mortar, "Mortar")))
        val after = withUse(recents, Recent(PaletteEntry(anticipated, "M".repeat(30))), 8)
        assertEquals(listOf(Recent(PaletteEntry(mortar, "M".repeat(24))), recents[0]), after)
        assertEquals(1, withUse(recents, Recent(PaletteEntry(squad, "Inf")), 1).size)
    }
}
