package fi.opendefence.atak.main.core.orbat

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.HqTfDummy
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.Status
import fi.opendefence.atak.main.core.symbol.SymbolSet
import fi.opendefence.atak.main.core.symbol.UnitType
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
        coy2-p1-s1|1R|${code(Echelon.SECTION)}|coy2-p1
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
        assertEquals(Echelon.SECTION, squad.symbol.echelon)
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
        // 1K; KNTOJ, its JOR and five squads; 4 platoons of a JOR, 3 squads and a TJR; KRHJ, its JOR and 4; HUOLJ, its JOR and 6.
        assertEquals(1 + 7 + 4 * 6 + 6 + 8, company.units.size)
        val labels = company.units.map(company::label)
        assertEquals(labels.size, labels.toSet().size)
        val expected =
            listOf(
                "1K",
                "KNTOJ",
                "JOR/KNTOJ",
                "KNTOR/KNTOJ",
                "TJR/KNTOJ",
                "4J",
                "JOR/4J",
                "3R/4J",
                "TJR/1J",
                "KRHJ",
                "JOR/KRHJ",
                "TASOR/KRHJ",
                "JOR/HUOLJ",
                "2TÄYDR/HUOLJ",
                "LÄÄKR/HUOLJ",
            )
        assertTrue(expected.all { it in labels }, (expected - labels.toSet()).toString())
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
    fun `the default company is valid config, its squads of two dots and no patrols`() {
        val company = Orbat.FINNISH_RIFLE_COMPANY
        val ids = company.units.map { it.id }
        assertEquals(ids.size, ids.toSet().size, "unique ids")
        company.units.forEachIndexed { i, unit ->
            assertTrue(ConfigText.isId(unit.id) && unit.id.length <= 32, unit.id)
            assertTrue(unit.parent == null || ids.indexOf(unit.parent) in 0 until i, "${unit.id}: its parent first")
            assertEquals(unit.symbol, parseSidc(unit.symbol.sidc), "${unit.id}: a well-formed code")
            assertTrue(UnitType.entries.any { it.entity == unit.symbol.entity }, "${unit.id}: a type from ATAK's 2525D table")
            assertTrue(unit.symbol.identity == Identity.FRIEND && unit.symbol.set == SymbolSet.LAND_UNIT, unit.id)
            assertTrue(ConfigText.isLabel(unit.designation) && ConfigText.isLabel(company.label(unit)), unit.id)
        }
        assertEquals(
            mapOf(Echelon.COMPANY to 1, Echelon.PLATOON to 7, Echelon.SECTION to 38),
            company.units.groupingBy { it.symbol.echelon }.eachCount(),
        )
    }

    @Test
    fun `every platoon of the default company opens with its johtoryhmä`() {
        val company = Orbat.FINNISH_RIFLE_COMPANY
        val platoons = company.children("k")
        assertEquals(listOf("KNTOJ", "1J", "2J", "3J", "4J", "KRHJ", "HUOLJ"), platoons.map { it.designation })
        platoons.forEach { platoon ->
            val first = company.children(platoon.id).first()
            assertEquals("${platoon.id}-jo" to "JOR", first.id to first.designation)
            assertEquals(MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "110000", Echelon.SECTION), first.symbol, "C2, a ryhmä")
        }
        assertEquals(listOf("JOR", "1R", "2R", "3R", "TJR"), company.children("k-j3").map { it.designation })
        assertEquals("110000", company.unit("k-knto-kom")!!.symbol.entity, "KNTOR, the company's command squad, is C2")
        assertTrue(platoons.none { it.designation == "JOR" }, "the company has none of its own")
    }

    @Test
    fun `a new unit takes the number after the highest of its size`() {
        val company = Orbat.FINNISH_RIFLE_COMPANY

        fun next(
            orbat: Orbat,
            parent: String = "k",
        ) = orbat.proposal(parent)!!.designation
        assertEquals("5J", next(company), "not counting KNTOJ, KRHJ and HUOLJ")
        assertEquals("4R", next(company, "k-j1"), "not counting the JOR and the TJR")
        val gap = company.remove("k-j2")
        assertEquals("5J", next(gap), "a deleted unit's name never comes back")
        val filled = Orbat.parse(company.rename("k-j4", "5j").ok().format() + "\nx|4J|${code(Echelon.PLATOON)}|k")
        assertEquals("6J", next(filled), "5j counts, in any case")
        assertEquals("1R", next(company, "k-huol"), "1TÄYDR and 2TÄYDR are not numbered R")
        val odd = listOf("0J", "J", "1234567890J", "x2J", "2 J", "١J").mapIndexed { i, name -> "o$i|$name|${code(Echelon.PLATOON)}|k" }
        assertEquals("5J", next(Orbat.parse(gap.format() + "\n" + odd.joinToString("\n"))), "0J counts as 0; the rest are not numbered")
        val high = Orbat.parse(gap.format() + "\nx|999999999J|${code(Echelon.PLATOON)}|k")
        assertEquals("1000000000J", next(high), "past nine digits, still free")
    }

    @Test
    fun `no two units side by side have one name`() {
        assertEquals(refused(Edit.Reason.DUPLICATE_NAME), orbat.rename("coy2-p2", "1J"), "a sibling's")
        assertEquals(refused(Edit.Reason.DUPLICATE_NAME), orbat.rename("coy2-p2", "1j"), "in any case")
        assertEquals(
            "2J",
            orbat
                .rename("coy2-p2", "2J")
                .ok()
                .unit("coy2-p2")!!
                .designation,
            "its own",
        )
        assertEquals(
            "1J",
            orbat
                .rename("coy3", "1J")
                .ok()
                .unit("coy3")!!
                .designation,
            "not a sibling",
        )
        assertTrue(orbat.taken(null, "3K"))
        assertTrue(!orbat.taken(null, "3K", except = "coy3"))
        val renamed = orbat.rename("coy2-p1", "2K").ok()
        assertEquals("2K/2K", renamed.label(renamed.unit("coy2-p1")!!), "with several at the top, a label names its top")
    }

    @Test
    fun `no unit under the one at the top has its name, as the top is left out of labels`() {
        val company = Orbat.FINNISH_RIFLE_COMPANY
        assertEquals(refused(Edit.Reason.DUPLICATE_NAME), company.rename("k-j1", "1k"), "it would read as the company")
        assertEquals(refused(Edit.Reason.DUPLICATE_NAME), company.rename("k", "1J"), "the company would read as 1J")
        assertEquals(
            "1K",
            company
                .rename("k", "1K")
                .ok()
                .root!!
                .designation,
            "its own name",
        )
        val moved = company.move("k-j1-r1", "k", "1K")
        assertEquals("2K" to "1K", moved.ok().unit("k-j1-r1")!!.designation to (moved as Edit.Ok).renamedFrom)
        val battalion = company.resize("k", Echelon.BATTALION).ok()
        assertEquals("2K", battalion.proposal("k")!!.designation, "not a second 1K")
        assertEquals("1K2", battalion.freeName("k", "1K"))
        assertEquals(
            "1K",
            battalion
                .rename("k-j1-r1", "1K")
                .ok()
                .unit("k-j1-r1")!!
                .designation,
            "deeper, it reads 1K/1J",
        )
    }

    @Test
    fun `a name taken says which unit has it`() {
        val company = Orbat.FINNISH_RIFLE_COMPANY
        assertEquals("k", company.namesake("k", "1k", except = "k-j1")?.id, "the unit at the top")
        assertEquals("k-j1", company.namesake(null, "1J", except = "k")?.id, "for the top, a unit under it")
        assertEquals("k-j2", company.namesake("k", "2J", except = "k-j1")?.id, "a sibling")
        assertEquals("k-j1-r2", company.namesake("k-j1", "2R", except = "k-j1-r1")?.id, "deeper, a sibling only")
        assertNull(company.namesake("k-j1", "1K"))
        assertNull(company.namesake("k", "1J", except = "k-j1"), "its own name")
        assertNull(orbat.namesake("coy2", "3K"), "with several at the top, siblings only")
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
    fun `a view of a unit an edit took away goes to the nearest unit above it`() {
        val company = Orbat.FINNISH_RIFLE_COMPANY
        assertEquals("k-j4-r1", company.remove("k-j4-r2").nearest("k-j4-r1", company)?.id, "still there")
        assertEquals("k-j4", company.remove("k-j4-r1").nearest("k-j4-r1", company)?.id)
        assertEquals("k", company.remove("k-j4").nearest("k-j4-r1", company)?.id, "its platoon went too")
        assertEquals("k", company.nearest(null, company)?.id, "the top")
        assertEquals("k", company.nearest("gone", Orbat.EMPTY)?.id, "never here")
        assertEquals("coy2", orbat.remove("coy2-p1").nearest("coy2-p1-s1", orbat)?.id, "two units at the top")
        assertNull(orbat.nearest(null, orbat), "two units at the top: neither is the top")
        assertNull(Orbat.EMPTY.nearest("k", company))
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
                "z|1R/1J|${code(Echelon.SQUAD)}|", // a '/', which separates the levels of a label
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
    fun `units come parents first, each with the units under it`() {
        val scattered =
            Orbat.parse(
                """
                a|A|${code(Echelon.COMPANY)}|
                b|B|${code(Echelon.COMPANY)}|
                a1|1J|${code(Echelon.PLATOON)}|a
                b1|1J|${code(Echelon.PLATOON)}|b
                a2|2J|${code(Echelon.PLATOON)}|a
                a1r|1R|${code(Echelon.SECTION)}|a1
                """.trimIndent(),
            )
        assertEquals(0, scattered.skipped)
        assertEquals(listOf("a", "a1", "a1r", "a2", "b", "b1"), scattered.units.map { it.id })
        assertEquals(listOf("a1", "a2"), scattered.children("a").map { it.id }, "siblings keep their order")
        assertEquals(scattered.units.map { it.id }, scattered.format().lines().map { it.substringBefore('|') })
        assertEquals(scattered.units, Orbat.parse(scattered.format()).units)
        val added = scattered.addFilled("a", scattered.proposal("a")!!, Random(3)).ok()
        assertEquals(listOf("A", "1J", "1R", "2J", "3J", "B", "1J"), added.units.map { it.designation }, "after its siblings")
    }

    @Test
    fun `an admin builds one from scratch`() {
        val company = Orbat.EMPTY.startOver(Template.start(UnitType.ENGINEER, Echelon.COMPANY), Random(1)).ok()
        val k = company.root!!
        assertEquals("1K", k.designation)
        assertTrue(Regex("u[0-9a-z]{8}").matches(k.id), k.id)
        val one = company.addFilled(k.id, company.proposal(k.id)!!).ok()
        val two = one.addFilled(k.id, one.proposal(k.id)!!).ok()
        assertEquals(listOf("1K", "1J", "2J"), two.units.map { it.designation })
        assertEquals(two.units, Orbat.parse(two.format()).units)
        assertEquals("1R" to Echelon.SECTION, two.proposal(two.units[1].id)!!.let { it.designation to it.symbol.echelon })
    }

    @Test
    fun `a unit under another is one size down, lettered as the Finnish SML`() {
        fun under(echelon: Echelon): Pair<String, Echelon>? =
            Orbat
                .lone("U", MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "140700", echelon))
                .proposal("new")
                ?.let { it.designation to it.symbol.echelon }
        assertEquals("1P" to Echelon.BATTALION, under(Echelon.BRIGADE), "P for pataljoona")
        assertEquals("1P" to Echelon.BATTALION, under(Echelon.REGIMENT))
        assertEquals("1K" to Echelon.COMPANY, under(Echelon.BATTALION))
        assertEquals("1J" to Echelon.PLATOON, under(Echelon.COMPANY))
        assertEquals("1R" to Echelon.SECTION, under(Echelon.PLATOON), "a ryhmä: two dots")
        assertEquals("1P" to Echelon.SQUAD, under(Echelon.SECTION), "a partio: one dot")
        assertNull(under(Echelon.SQUAD), "nothing under a patrol")
    }

    @Test
    fun `a new unit never takes an id a unit had`() {
        val symbol = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "140700", Echelon.COMPANY)
        val top = Orbat.EMPTY.startOver(Orbat.lone("1K", symbol), Drawn(0)).ok()
        assertEquals("u00000000", top.units.single().id)
        val two = top.addFilled("u00000000", top.proposal("u00000000")!!, Drawn(0, 0, 0, 0, 0, 0, 0, 0, 35)).ok()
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
        assertEquals(
            "2. KOY",
            orbat
                .rename("coy2", "2. KOY")
                .ok()
                .unit("coy2")!!
                .designation,
        )
        val mortars = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "130800", Echelon.SECTION)
        assertEquals(
            mortars,
            orbat
                .retype("coy2-p2", mortars)
                .ok()
                .unit("coy2-p2")!!
                .symbol,
        )
        assertEquals(listOf("coy2", "coy2-p2", "coy3"), orbat.remove("coy2-p1").units.map { it.id }, "with its squad")
        assertEquals(listOf("coy3"), orbat.remove("coy2").units.map { it.id }, "with every unit under it")
        assertTrue(orbat.canRemove("coy2") && orbat.canRemove("coy2-p1"))
        assertTrue(!orbat.remove("coy2").canRemove("coy3"), "the last at the top")
        assertTrue(!orbat.canRemove("nope"))
        val last = orbat.remove("coy2")
        assertSame(last, last.remove("coy3"), "never empty: Start over replaces it")
        assertSame(orbat, orbat.remove("nope"))
        assertTrue(!Orbat.FINNISH_RIFLE_COMPANY.canRemove("k") && Orbat.FINNISH_RIFLE_COMPANY.canRemove("k-j1"))
    }

    @Test
    fun `a rename that cannot be is refused, saying why`() {
        val cases =
            listOf(
                Triple("nope", "X", Edit.Reason.NO_SUCH_UNIT),
                Triple("coy2-p2", "", Edit.Reason.BAD_LABEL),
                Triple("coy2-p2", "   ", Edit.Reason.BAD_LABEL),
                Triple("coy2-p2", "a|b", Edit.Reason.BAD_LABEL),
                Triple("coy2-p2", "1R/1J", Edit.Reason.BAD_LABEL), // it would read as a unit under 1J
                Triple("coy2-p2", "c".repeat(25), Edit.Reason.BAD_LABEL),
                Triple("coy2-p2", "2J\u202E", Edit.Reason.BAD_LABEL), // a bidi override
                Triple("coy2-p2", "2\nJ", Edit.Reason.BAD_LABEL),
                Triple("coy2-p2", "2J\uD83D\uDE00", Edit.Reason.BAD_LABEL), // an emoji
                Triple("coy2-p2", "1J", Edit.Reason.DUPLICATE_NAME),
                Triple("coy2-p2", " 1j ", Edit.Reason.DUPLICATE_NAME),
                Triple("coy3", "2k", Edit.Reason.DUPLICATE_NAME),
            )
        cases.forEach { (id, name, reason) -> assertEquals(refused(reason), orbat.rename(id, name), "$id as '$name'") }
        val renamed = orbat.rename("coy2-p2", "  TIED ")
        assertEquals(Edit.Ok(renamed.ok(), "coy2-p2"), renamed)
        assertEquals("TIED", renamed.ok().unit("coy2-p2")!!.designation, "trimmed")
        assertEquals(orbat.units.map { it.id }, renamed.ok().units.map { it.id }, "in place")
        assertEquals(
            "c".repeat(24),
            orbat
                .rename("coy2-p2", "c".repeat(24))
                .ok()
                .unit("coy2-p2")!!
                .designation,
        )
        assertEquals(
            "Jääkäri 2",
            orbat
                .rename("coy2-p2", "Jääkäri 2")
                .ok()
                .unit("coy2-p2")!!
                .designation,
        )
        assertEquals(
            "2j",
            orbat
                .rename("coy2-p2", "2j")
                .ok()
                .unit("coy2-p2")!!
                .designation,
            "its own name in another case",
        )
    }

    @Test
    fun `a retype must stay a friendly land unit`() {
        val cases =
            listOf(
                MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON),
                MilSymbol(Identity.NEUTRAL, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON),
                MilSymbol(Identity.UNKNOWN, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON),
                MilSymbol(Identity.FRIEND, SymbolSet.AIR, "110300"),
                MilSymbol(Identity.FRIEND, SymbolSet.LAND_EQUIPMENT, "120100"),
                MilSymbol(Identity.FRIEND, SymbolSet.LAND_CIVILIAN, "110000"),
            )
        cases.forEach { assertEquals(refused(Edit.Reason.NOT_FRIENDLY), orbat.retype("coy2-p1", it), it.toString()) }
        val recon = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121300", Echelon.PLATOON)
        assertEquals(refused(Edit.Reason.NO_SUCH_UNIT), orbat.retype("nope", recon))
        val retyped = orbat.retype("coy2-p1", recon).ok()
        assertEquals(recon, retyped.unit("coy2-p1")!!.symbol)
        assertEquals("1J", retyped.unit("coy2-p1")!!.designation, "the name is kept")
        assertEquals(retyped.units, Orbat.parse(retyped.format()).units)
    }

    @Test
    fun `a type picked changes the type alone, keeping the status and indicators`() {
        val hq =
            MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON, Status.ANTICIPATED, setOf(HqTfDummy.HEADQUARTERS))
        assertEquals("12", hq.sidc.substring(6, 8), "anticipated, headquarters")
        val imported = Orbat.parse("p|1J|${hq.sidc}|")
        val recon = UnitType.RECONNAISSANCE.symbol(Echelon.SQUAD) // as the picker gives it: present, bare, any size
        val retyped = imported.retypeAs("p", recon).ok()
        assertEquals(hq.copy(entity = recon.entity), retyped.unit("p")!!.symbol)
        assertEquals(retyped.units, Orbat.parse(retyped.format()).units)
        assertEquals(imported.units, imported.retypeAs("p", UnitType.INFANTRY.symbol(Echelon.NONE)).ok().units, "the same type")
        val enemy = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121300")
        assertEquals(refused(Edit.Reason.NOT_FRIENDLY), imported.retypeAs("p", enemy))
        assertEquals(refused(Edit.Reason.NOT_FRIENDLY), imported.retypeAs("p", MilSymbol(Identity.FRIEND, SymbolSet.AIR, "110300")))
        assertEquals(refused(Edit.Reason.NO_SUCH_UNIT), imported.retypeAs("nope", recon))
    }

    @Test
    fun `a resize keeps the name and the type, at any size`() {
        assertEquals(refused(Edit.Reason.NO_SUCH_UNIT), orbat.resize("nope", Echelon.COMPANY))
        Echelon.entries.forEach { echelon ->
            val edit = orbat.resize("coy2-p1-s1", echelon)
            val unit = edit.ok().unit("coy2-p1-s1")!!
            assertEquals(Edit.Ok(edit.ok(), "coy2-p1-s1"), edit)
            assertEquals("1R" to orbat.unit("coy2-p1-s1")!!.symbol.copy(echelon = echelon), unit.designation to unit.symbol, "$echelon")
            assertEquals(edit.ok().units, Orbat.parse(edit.ok().format()).units)
        }
        val battalion = orbat.resize("coy2-p1-s1", Echelon.BATTALION).ok()
        assertEquals("1K" to Echelon.COMPANY, battalion.proposal("coy2-p1-s1")!!.let { it.designation to it.symbol.echelon })
    }

    @Test
    fun `a move that cannot be is refused, saying why`() {
        val company = Orbat.FINNISH_RIFLE_COMPANY
        val cases =
            listOf(
                Triple("nope", "k-j2", Edit.Reason.NO_SUCH_UNIT),
                Triple("k-j1-r1", "nope", Edit.Reason.NO_SUCH_UNIT),
                Triple("k-j1", "k-j1", Edit.Reason.CYCLE),
                Triple("k-j1", "k-j1-r1", Edit.Reason.CYCLE),
                Triple("k", "k-j1", Edit.Reason.CYCLE),
                Triple("k", "k-huol-laak", Edit.Reason.CYCLE),
                Triple("k-knto-tj", "k-j2", Edit.Reason.DUPLICATE_NAME), // 2J has a TJR
                Triple("k-j2-jo", "k-krh", Edit.Reason.DUPLICATE_NAME),
            )
        cases.forEach { (id, parent, reason) -> assertEquals(refused(reason), company.move(id, parent), "$id under $parent") }
        assertEquals(refused(Edit.Reason.BAD_LABEL), company.move("k-knto-tj", "k-j2", "TJ|R"))
        assertEquals(refused(Edit.Reason.BAD_LABEL), company.move("k-knto-tj", "k-j2", "TJR/2J"))
        assertEquals(refused(Edit.Reason.BAD_LABEL), company.move("k-knto-tj", "k-j2", " "))
        assertEquals(refused(Edit.Reason.DUPLICATE_NAME), company.move("k-knto-tj", "k-j2", "jor"), "the name asked for, too")
        val long = "9" + "R".repeat(23)
        val crowded =
            company
                .rename("k-j2-r1", long)
                .ok()
                .rename("k-j1-r1", long)
                .ok()
        assertEquals(refused(Edit.Reason.DUPLICATE_NAME), crowded.move("k-j1-r1", "k-j2"), "10RRR… would be too long")
    }

    @Test
    fun `a moved unit keeps its id and takes its units along`() {
        val company = Orbat.parse(Orbat.FINNISH_RIFLE_COMPANY.format() + "\nx|1P|${squadPatrol.sidc}|k-knto-pst")
        val patrol = company.children("k-knto-pst").single().id
        val edit = company.move("k-knto-pst", "k-j2")
        val moved = edit.ok()
        assertEquals(Edit.Ok(moved, "k-knto-pst"), edit, "no other name")
        assertEquals("PSTR/2J", moved.label(moved.unit("k-knto-pst")!!))
        assertEquals("1P/PSTR/2J", moved.label(moved.unit(patrol)!!))
        assertEquals(listOf("JOR", "1R", "2R", "3R", "TJR", "PSTR"), moved.children("k-j2").map { it.designation }, "last")
        assertEquals(company.units.size, moved.units.size)
        assertEquals(
            company.units
                .toSet()
                .map { it.id }
                .toSet(),
            moved.units.map { it.id }.toSet(),
        )
        assertEquals(moved.units, Orbat.parse(moved.format()).units, "parents first, so nothing is lost")
        // Under a unit listed before it, and back under one listed after it.
        val up = moved.move("k-knto-pst", "k-knto").ok()
        assertEquals(company.children("k-knto").map { it.id } - "k-knto-pst" + "k-knto-pst", up.children("k-knto").map { it.id })
        assertEquals(up.units, Orbat.parse(up.format()).units)
        val late = company.move("k-j1-r2", "k-huol").ok()
        assertEquals("2R/HUOLJ", late.label(late.unit("k-j1-r2")!!))
        assertEquals(0, Orbat.parse(late.format()).skipped)
    }

    @Test
    fun `a numbered name that is taken where a unit goes takes the next number`() {
        val company = Orbat.FINNISH_RIFLE_COMPANY
        val edit = company.move("k-j1-r1", "k-j2")
        val moved = edit.ok()
        assertEquals(Edit.Ok(moved, "k-j1-r1", renamedFrom = "1R"), edit)
        assertEquals("4R/2J", moved.label(moved.unit("k-j1-r1")!!), "2J already had a 1R")
        assertEquals(
            "2TÄYDR",
            company
                .move("k-huol-tayd2", "k-j1")
                .ok()
                .unit("k-huol-tayd2")!!
                .designation,
            "free there",
        )
        val asked = company.move("k-knto-tj", "k-j2", "1R")
        assertEquals(Edit.Ok(asked.ok(), "k-knto-tj", renamedFrom = "1R"), asked)
        assertEquals("4R", asked.ok().unit("k-knto-tj")!!.designation)
        assertEquals(
            "TJR2",
            company
                .move("k-knto-tj", "k-j2", " TJR2 ")
                .ok()
                .unit("k-knto-tj")!!
                .designation,
            "trimmed",
        )
    }

    @Test
    fun `a move to where a unit is already changes nothing but its name`() {
        val company = Orbat.FINNISH_RIFLE_COMPANY
        assertSame(company, company.move("k-j1", "k").ok())
        val renamed = company.move("k-j1", "k", "6J").ok()
        assertEquals(company.units.map { it.id }, renamed.units.map { it.id }, "in place")
        assertEquals("6J", renamed.unit("k-j1")!!.designation)
        assertEquals(
            "5J",
            company
                .move("k-j1", "k", "2J")
                .ok()
                .unit("k-j1")!!
                .designation,
            "2J is taken",
        )
    }

    @Test
    fun `a free name is the name, else the name and a number`() {
        val company = Orbat.FINNISH_RIFLE_COMPANY
        assertEquals("PSTR", company.freeName("k-j2", "PSTR"))
        assertEquals("TJR2", company.freeName("k-j2", "TJR"))
        assertEquals("tjr2", company.freeName("k-j2", "tjr"))
        val two = Orbat.parse(company.format() + "\nx|TJR2|${code(Echelon.SECTION)}|k-j2")
        assertEquals("TJR3", two.freeName("k-j2", "TJR"))
        val long = "X".repeat(24)
        val full = company.rename("k-j2-tj", long).ok()
        assertEquals("X".repeat(23) + "2", full.freeName("k-j2", long), "still a label")
        assertEquals("2K", Orbat.FINNISH_RIFLE_COMPANY.freeName(null, "2K"), "at the top")
        assertEquals("1K2", Orbat.FINNISH_RIFLE_COMPANY.freeName(null, "1K"))
    }

    private val squadPatrol = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "121100", Echelon.SQUAD)
}
