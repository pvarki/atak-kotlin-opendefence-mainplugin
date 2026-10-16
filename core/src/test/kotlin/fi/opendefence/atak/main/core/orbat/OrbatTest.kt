package fi.opendefence.atak.main.core.orbat

import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OrbatTest {
    private fun code(echelon: Echelon) = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", echelon).sidc

    private val text =
        """
        coy2|2.KOY|${code(Echelon.COMPANY)}|
        coy2-p1|1.JOUK|${code(Echelon.PLATOON)}|coy2
        coy2-p1-s1|1.RYHMÄ|${code(Echelon.SQUAD)}|coy2-p1
        coy2-p2|2.JOUK|${code(Echelon.PLATOON)}|coy2
        coy3|3.KOY|${code(Echelon.COMPANY)}|
        """.trimIndent()

    private val orbat = Orbat.parse(text)

    @Test
    fun `parses units with callsigns and stable mark uids`() {
        assertEquals(listOf("coy2", "coy2-p1", "coy2-p1-s1", "coy2-p2", "coy3"), orbat.units.map { it.id })
        val squad = orbat.unit("coy2-p1-s1")!!
        assertEquals("1.RYHMÄ", squad.callsign)
        assertEquals("coy2-p1", squad.parent)
        assertEquals(Echelon.SQUAD, squad.symbol.echelon)
        assertEquals("odmain-unit-coy2-p1-s1", squad.markUid)
        assertNull(orbat.unit("coy2")!!.parent)
        assertEquals(0, orbat.skipped)
    }

    @Test
    fun `lists subordinates depth first`() =
        assertEquals(listOf("coy2-p1", "coy2-p1-s1", "coy2-p2"), orbat.subordinates("coy2").map { it.id })

    @Test
    fun `puts my unit and its subordinates first`() {
        assertEquals(listOf("coy2-p1", "coy2-p1-s1", "coy2", "coy2-p2", "coy3"), orbat.forPicker("coy2-p1").map { it.id })
        assertEquals(orbat.units, orbat.forPicker(null))
        assertEquals(orbat.units, orbat.forPicker("nobody"))
    }

    @Test
    fun `skips and counts invalid units`() {
        val bad =
            listOf(
                "coy2|duplicate|${code(Echelon.COMPANY)}|", // id already taken
                "orphan|Orphan|${code(Echelon.SQUAD)}|missing", // parent unknown
                "late|Late|${code(Echelon.SQUAD)}|later", // parent defined after the child
                "later|Later|${code(Echelon.PLATOON)}|",
                "bad id|X|${code(Echelon.SQUAD)}|", // space in id
                "enemy|E|${MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100", Echelon.SQUAD).sidc}|", // not friendly
                "short|S|${code(Echelon.SQUAD)}", // three fields
                "x|${"c".repeat(25)}|${code(Echelon.SQUAD)}|", // callsign too long
                "y|Y|${code(Echelon.SQUAD)}|bad parent", // malformed parent id
            )
        val parsed = Orbat.parse(text + "\n" + bad.joinToString("\n"))
        assertEquals(orbat.units.map { it.id } + "later", parsed.units.map { it.id })
        assertEquals(bad.size - 1, parsed.skipped)
    }

    @Test
    fun `keeps at most 500 units`() {
        val many = (1..510).joinToString("\n") { "u$it|U$it|${code(Echelon.SQUAD)}|" }
        val parsed = Orbat.parse(many)
        assertEquals(Orbat.MAX_UNITS, parsed.units.size)
        assertEquals(10, parsed.skipped)
    }

    @Test
    fun `empty config gives an empty orbat`() {
        assertEquals(emptyList(), Orbat.parse(null).units)
        assertEquals(emptyList(), Orbat.EMPTY.units)
    }
}
