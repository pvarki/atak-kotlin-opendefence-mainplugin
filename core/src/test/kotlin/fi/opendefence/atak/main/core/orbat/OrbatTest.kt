package fi.opendefence.atak.main.core.orbat

import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import fi.opendefence.atak.main.core.symbol.parseSidc
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class OrbatTest {
    private fun code(echelon: Echelon) = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", echelon).sidc

    private val text =
        """
        coy2|2K|${code(Echelon.COMPANY)}|
        coy2-p1|1J|${code(Echelon.PLATOON)}|coy2
        coy2-p1-s1|1R|${code(Echelon.SQUAD)}|coy2-p1
        coy2-p2|2J|${code(Echelon.PLATOON)}|coy2
        coy3|3K|${code(Echelon.COMPANY)}|
        """.trimIndent()

    private val orbat = Orbat.parse(text)

    @Test
    fun `parses units with designations and stable mark uids`() {
        assertEquals(listOf("coy2", "coy2-p1", "coy2-p1-s1", "coy2-p2", "coy3"), orbat.units.map { it.id })
        val squad = orbat.unit("coy2-p1-s1")!!
        assertEquals("1R", squad.designation)
        assertEquals("coy2-p1", squad.parent)
        assertEquals(Echelon.SQUAD, squad.symbol.echelon)
        assertEquals("odmain-unit-coy2-p1-s1", squad.markUid)
        assertNull(orbat.unit("coy2")!!.parent)
        assertEquals(0, orbat.skipped)
    }

    @Test
    fun `with several top units, a label names its whole chain`() {
        assertEquals("1R/1J/2K", orbat.label(orbat.unit("coy2-p1-s1")!!))
        assertEquals("3K", orbat.label(orbat.unit("coy3")!!))
        assertNull(orbat.root)
    }

    @Test
    fun `the default is the Finnish rifle company with one label per unit, APP-6 style`() {
        val company = Orbat.FINNISH_RIFLE_COMPANY
        assertEquals(0, company.skipped)
        // 1K; KNTOJ and its five squads; 4 platoons of 3 squads of 3 patrols and a TJR; KRHJ and 4; HUOLJ and 6.
        assertEquals(1 + 6 + 4 * (1 + 3 * (1 + 3) + 1) + 5 + 7, company.units.size)
        val labels = company.units.map(company::label)
        assertEquals(labels.size, labels.toSet().size)
        val expected =
            listOf("1K", "KNTOJ", "TJR/KNTOJ", "4J", "3R/4J", "TJR/1J", "3P/2R/1J", "KRHJ", "TASOR/KRHJ", "2TÄYDR/HUOLJ", "LÄÄKR/HUOLJ")
        assertTrue(expected.all { it in labels }, (expected - labels.toSet()).toString())
        assertEquals(
            Echelon.TEAM,
            company.units
                .first { company.label(it) == "3P/2R/1J" }
                .symbol.echelon,
        )
        assertEquals(
            "130800",
            company.units
                .first { company.label(it) == "1R/KRHJ" }
                .symbol.entity,
            "mortars",
        )
        assertEquals("k", company.root?.id)
    }

    @Test
    fun `a new unit takes the next free number of its size`() {
        val company = Orbat.FINNISH_RIFLE_COMPANY
        assertEquals("5J", company.child(company.root).first, "not counting KNTOJ, KRHJ and HUOLJ")
        assertEquals("4R", company.child(company.unit("k-j1")).first, "not counting the TJR")
        val gap = company.remove("k-j2")
        assertEquals("2J", gap.child(gap.root).first, "a gap is filled first")
        val filled = company.rename("k-j4", "5j")!!.let { it.add("k", "4J", it.child(it.root).second)!! }
        assertEquals("6J", filled.child(filled.root).first, "5j counts, in any case")
    }

    @Test
    fun `no two units side by side have one name`() {
        assertNull(orbat.rename("coy2-p2", "1J"), "a sibling's")
        assertNull(orbat.rename("coy2-p2", "1j"), "in any case")
        assertEquals("2J", orbat.rename("coy2-p2", "2J")!!.unit("coy2-p2")!!.designation, "its own")
        assertEquals("1J", orbat.rename("coy3", "1J")!!.unit("coy3")!!.designation, "not a sibling")
        assertNull(orbat.add("coy2", "2J", parseSidc(code(Echelon.PLATOON))!!))
        assertTrue(orbat.taken(null, "3K"))
        assertTrue(!orbat.taken(null, "3K", except = "coy3"))
    }

    @Test
    fun `blank text gives the fallback`() {
        assertSame(Orbat.FINNISH_RIFLE_COMPANY, Orbat.parse(" \n", Orbat.FINNISH_RIFLE_COMPANY))
        assertTrue(Orbat.parse(null).units.isEmpty())
    }

    @Test
    fun `walks the tree a level at a time`() {
        assertEquals(listOf("coy2", "coy3"), orbat.children(null).map { it.id })
        assertEquals(listOf("coy2-p1", "coy2-p2"), orbat.children("coy2").map { it.id })
        assertTrue(orbat.children("coy2-p1-s1").isEmpty())
        assertEquals(listOf("coy2", "coy2-p1"), orbat.ancestors(orbat.unit("coy2-p1-s1")!!).map { it.id })
        assertTrue(orbat.ancestors(orbat.unit("coy3")!!).isEmpty())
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
                "uav|UAV|${MilSymbol(Identity.FRIEND, SymbolSet.AIR, "110300").sidc}|", // not a land unit
                "uav-crew|1R|${code(Echelon.SQUAD)}|uav", // under a skipped unit
                "short|S|${code(Echelon.SQUAD)}", // three fields
                "x|${"c".repeat(25)}|${code(Echelon.SQUAD)}|", // designation too long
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

    @Test
    fun `an ORBAT goes out as text and comes back the same`() {
        assertEquals(orbat.units, Orbat.parse(orbat.format()).units)
        assertEquals(Orbat.FINNISH_RIFLE_COMPANY.units, Orbat.parse(Orbat.FINNISH_RIFLE_COMPANY.format()).units)
    }

    @Test
    fun `an admin builds one from scratch`() {
        val (designation, symbol) = Orbat.EMPTY.child(null)
        assertEquals("1K", designation)
        val company = Orbat.EMPTY.add(null, designation, symbol, Random(1))!!
        val k = company.root!!
        assertTrue(Regex("u[0-9a-z]{8}").matches(k.id), k.id)
        val (j, platoon) = company.child(k)
        assertEquals("1J", j)
        assertEquals(Echelon.PLATOON, platoon.echelon)
        val two = company.add(k.id, j, platoon)!!.let { it.add(k.id, it.child(k).first, platoon)!! }
        assertEquals(listOf("1K", "1J", "2J"), two.units.map { it.designation })
        assertEquals(two.units, Orbat.parse(two.format()).units)
        val (r, squad) = two.child(two.units[1])
        assertEquals("1R" to Echelon.SQUAD, r to squad.echelon)
    }

    @Test
    fun `a new unit never takes an id a unit had`() {
        val symbol = parseSidc(code(Echelon.COMPANY))!!
        val first =
            Orbat.EMPTY
                .add(null, "1K", symbol, Drawn(0))!!
                .units
                .single()
                .id
        assertEquals("u00000000", first)
        val gone = Orbat.EMPTY.add(null, "1K", symbol, Random(7))!!
        val again = gone.remove(gone.units.single().id).add(null, "1K", symbol, Random(8))!!
        assertNotEquals(gone.units.single().id, again.units.single().id, "deleted, not reused")
        val two = Orbat.EMPTY.add(null, "1K", symbol, Drawn(0))!!.add(null, "2K", symbol, Drawn(0, 0, 0, 0, 0, 0, 0, 0, 35))!!
        assertEquals(listOf("u00000000", "uzzzzzzzz"), two.units.map { it.id }, "drawn again when taken")
    }

    // Draws [numbers] in turn, then the last one for ever.
    private class Drawn(
        vararg val numbers: Int,
    ) : Random() {
        private var next = 0

        override fun nextBits(bitCount: Int): Int = 0

        override fun nextInt(until: Int): Int = numbers[minOf(next++, numbers.lastIndex)]
    }

    @Test
    fun `edits keep the ORBAT valid`() {
        assertNull(orbat.add("nope", "1J", code(Echelon.PLATOON).let { parseSidc(it)!! }), "no such parent")
        assertNull(orbat.rename("coy2", "a|b"), "not a label")
        assertNull(orbat.rename("nope", "X"))
        val hostile = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100")
        assertNull(orbat.retype("coy2", hostile), "not friendly")
        val uav = MilSymbol(Identity.FRIEND, SymbolSet.AIR, "110300")
        assertNull(orbat.retype("coy2", uav), "not a land unit")
        assertNull(orbat.add("coy2", "UAV", uav), "not a land unit")
        assertEquals("2. KOY", orbat.rename("coy2", "2. KOY")!!.unit("coy2")!!.designation)
        val mortars = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "130800", Echelon.SECTION)
        assertEquals(mortars, orbat.retype("coy2-p2", mortars)!!.unit("coy2-p2")!!.symbol)
        assertEquals(listOf("coy2", "coy2-p2", "coy3"), orbat.remove("coy2-p1").units.map { it.id }, "with its squad")
        assertEquals(listOf("coy3"), orbat.remove("coy2").units.map { it.id }, "with every unit under it")
        assertTrue(orbat.canRemove("coy2") && orbat.canRemove("coy2-p1"))
        assertTrue(!orbat.remove("coy2").canRemove("coy3"), "the last at the top")
        assertTrue(!orbat.canRemove("nope"))
        assertTrue(!Orbat.FINNISH_RIFLE_COMPANY.canRemove("k") && Orbat.FINNISH_RIFLE_COMPANY.canRemove("k-j1"))
        val team = OrbatUnit("t", "1P", MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.TEAM), null)
        assertEquals(
            Echelon.TEAM,
            Orbat.EMPTY
                .child(team)
                .second.echelon,
            "nothing below a team",
        )
    }
}
