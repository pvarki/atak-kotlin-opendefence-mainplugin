package fi.opendefence.atak.main.core.orbat

import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import fi.opendefence.atak.main.core.symbol.UnitType
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProposalTest {
    private val company = Orbat.FINNISH_RIFLE_COMPANY

    private fun unit(
        entity: String,
        echelon: Echelon,
    ) = MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, entity, echelon)

    @Test
    fun `the row under a company offers 5J, filled like 4J, after it`() {
        val next = company.proposal("k")!!
        assertEquals("5J", next.designation)
        assertEquals("4J", next.like)
        assertEquals("k-j4", next.after)
        assertEquals(unit("121100", Echelon.PLATOON), next.symbol, "infantry like 1J to 4J, never like HUOLJ after them")
        assertEquals(6, next.size)
        assertNull(next.renamedFrom)
        val edit = company.addFilled("k", next, Random(1))
        val added = edit.ok()
        val id = assertIs<Edit.Ok>(edit).id
        assertEquals(Edit.Ok(added, id), edit)
        assertEquals(listOf("KNTOJ", "1J", "2J", "3J", "4J", "5J", "KRHJ", "HUOLJ"), added.children("k").map { it.designation })
        assertEquals(listOf("JOR", "1R", "2R", "3R", "TJR"), added.children(id).map { it.designation })
        assertEquals(
            company.subordinates("k-j4").map { it.symbol },
            added.subordinates(id).map { it.symbol },
            "the same types and sizes",
        )
        assertEquals(company.units.size + 6, added.units.size)
        val ids = added.units.map { it.id }
        assertEquals(ids.size, ids.toSet().size, "new ids")
        assertTrue((listOf(id) + added.subordinates(id).map { it.id }).none { company.unit(it) != null })
        assertEquals(added.units, Orbat.parse(added.format()).units)
        val again = added.proposal("k")!!
        assertEquals(Triple("6J", "5J", id), Triple(again.designation, again.like, again.after), "the row moves down")
    }

    @Test
    fun `under a platoon it offers the next squad, before the unnumbered TJR`() {
        val next = company.proposal("k-j1")!!
        assertEquals(listOf("4R", "3R", "k-j1-r3"), listOf(next.designation, next.like, next.after))
        assertEquals(1, next.size)
        val added = company.addFilled("k-j1", next, Random(2)).ok()
        assertEquals(listOf("JOR", "1R", "2R", "3R", "4R", "TJR"), added.children("k-j1").map { it.designation })
        assertEquals(unit("121100", Echelon.SECTION), added.children("k-j1")[4].symbol)
    }

    @Test
    fun `where nothing is numbered, it offers 1 of the parent's type, one size down`() {
        val command = company.proposal("k-knto")!!
        assertEquals(listOf("1R", null, null), listOf(command.designation, command.like, command.after))
        assertEquals(unit("121100", Echelon.SECTION), command.symbol)
        assertEquals(unit("160600", Echelon.SECTION), company.proposal("k-huol")!!.symbol, "1TÄYDR and 2TÄYDR are not numbered R")
        val patrol = company.proposal("k-j1-r1")!!
        assertEquals("1P" to unit("121100", Echelon.SQUAD), patrol.designation to patrol.symbol, "a partio under a ryhmä")
        val added = company.addFilled("k-knto", command, Random(3)).ok()
        assertEquals("1R", added.children("k-knto").last().designation, "at the end")
    }

    @Test
    fun `with no sibling to copy, a Finnish template fills it`() {
        val battalion = Orbat.lone("1P", unit("121100", Echelon.BATTALION))
        val next = battalion.proposal("new")!!
        assertEquals("1K" to 46, next.designation to next.size, "the rifle company")
        assertEquals(
            company.subordinates("k").map {
                it.designation
            },
            battalion
                .addFilled("new", next)
                .ok()
                .subordinates("new")
                .drop(1)
                .map { it.designation },
        )
        val empty = Orbat.lone("1K", unit("121100", Echelon.COMPANY))
        assertEquals("1J" to 6, empty.proposal("new")!!.let { it.designation to it.size }, "a rifle platoon")
        val mortars = Orbat.lone("1K", unit("130800", Echelon.COMPANY))
        assertEquals("KRHJ" to 6, mortars.proposal("new")!!.let { it.designation to it.size }, "a mortar platoon")
        val engineers = Orbat.lone("1K", unit("140700", Echelon.COMPANY)).proposal("new")!!
        assertEquals("1J" to 1, engineers.designation to engineers.size, "no engineer platoon template")
    }

    @Test
    fun `it follows a unit's size, not its name`() {
        val big = company.resize("k-j1-r1", Echelon.BATTALION).ok()
        assertEquals("1K" to Echelon.COMPANY, big.proposal("k-j1-r1")!!.let { it.designation to it.symbol.echelon })
        assertEquals(
            "1P" to Echelon.BATTALION,
            Orbat.lone("1", unit("121100", Echelon.BRIGADE)).proposal("new")!!.let {
                it.designation to
                    it.symbol.echelon
            },
        )
        assertEquals(
            "1P" to Echelon.BATTALION,
            Orbat.lone("1", unit("121100", Echelon.REGIMENT)).proposal("new")!!.let {
                it.designation to
                    it.symbol.echelon
            },
        )
    }

    @Test
    fun `nothing goes under a patrol, a team, a unit without a size or a unit not there`() {
        listOf(Echelon.SQUAD, Echelon.TEAM, Echelon.NONE).forEach { echelon ->
            val lone = Orbat.lone("1", unit("121100", echelon))
            assertNull(lone.proposal("new"), "$echelon")
            assertNull(lone.proposal("new", UnitType.RECONNAISSANCE), "$echelon")
        }
        assertNull(company.proposal("nope"))
        assertNull(company.proposal("nope", Template.RIFLE_PLATOON))
        assertNull(company.proposal("nope", UnitType.MORTAR))
    }

    @Test
    fun `it copies the highest number, wherever it stands, and goes after the last`() {
        val shuffled = company.rename("k-j1", "7J").ok()
        val next = shuffled.proposal("k")!!
        assertEquals(listOf("8J", "7J", "k-j4"), listOf(next.designation, next.like, next.after))
        val gap = company.remove("k-j2")
        assertEquals("5J", gap.proposal("k")!!.designation, "not a second 3J or 4J")
        val resized = company.resize("k-j4", Echelon.COMPANY).ok()
        assertEquals(Echelon.PLATOON, resized.proposal("k")!!.symbol.echelon, "the size below the parent")
    }

    @Test
    fun `a template whose name is taken is numbered in front`() {
        val mortars = company.proposal("k", Template.MORTAR_PLATOON)!!
        assertEquals(listOf("2KRHJ", "KRHJ", null, null), listOf(mortars.designation, mortars.renamedFrom, mortars.like, mortars.after))
        assertEquals(6, mortars.size)
        val edit = company.addFilled("k", mortars, Random(5))
        assertEquals("KRHJ", assertIs<Edit.Ok>(edit).renamedFrom, "the caption says so")
        val two = edit.ok()
        assertEquals("2KRHJ", two.children("k").last().designation)
        assertEquals("3KRHJ", two.proposal("k", Template.MORTAR_PLATOON)!!.designation)
        val rifle = company.proposal("k", Template.RIFLE_PLATOON)!!
        assertEquals(listOf("5J", null, "k-j4"), listOf(rifle.designation, rifle.renamedFrom, rifle.after), "a numbered one is numbered on")
        val free = company.proposal("k-j1", Template.COMMAND_PLATOON)!!
        assertEquals("KNTOJ" to null, free.designation to free.renamedFrom, "free there")
    }

    @Test
    fun `any type comes one size down, filled when a template has it`() {
        val mortars = company.proposal("k", UnitType.MORTAR)!!
        assertEquals("2KRHJ" to 6, mortars.designation to mortars.size)
        val recon = company.proposal("k-j1", UnitType.RECONNAISSANCE)!!
        assertEquals(listOf("4R", null, "k-j1-r3"), listOf(recon.designation, recon.like, recon.after))
        assertEquals(UnitType.RECONNAISSANCE.symbol(Echelon.SECTION), recon.symbol)
        assertEquals(UnitType.ENGINEER.symbol(Echelon.PLATOON), company.proposal("k", UnitType.ENGINEER)!!.symbol)
    }

    @Test
    fun `the add sheet offers the types there first, the last first, then the other templates`() {
        val options = company.addOptions("k")
        assertEquals(
            listOf(Template.SUPPORT_PLATOON, Template.MORTAR_PLATOON, Template.RIFLE_PLATOON, Template.COMMAND_PLATOON),
            options.map { it.template },
            "HUOLJ is last; KNTOJ is infantry, shown as the rifle platoon, so its own template comes after",
        )
        assertEquals(listOf(true, true, true, false), options.map { it.used })
        assertEquals(listOf("2HUOLJ", "2KRHJ", "5J", "2KNTOJ"), options.map { it.proposal.designation })
        assertTrue(options.all { it.type == null }, "each comes as its template")
        val engineers = company.addFilled("k", company.proposal("k", UnitType.ENGINEER)!!, Random(9)).ok()
        val after = engineers.addOptions("k")
        assertEquals(listOf(null, null, UnitType.ENGINEER, null, null), after.map { it.type }, "5J sits before KRHJ and HUOLJ")
        val engineer = after[2]
        assertEquals(null to true, engineer.template to engineer.used, "no template: the type, alone")
        assertEquals("6J" to 1, engineer.proposal.designation to engineer.proposal.size)
        val squads = company.addOptions("k-j1")
        assertEquals(listOf(UnitType.FIRE_OBSERVER, UnitType.INFANTRY, UnitType.HEADQUARTERS), squads.map { it.type }, "no squad templates")
        assertEquals(listOf("4R"), squads.map { it.proposal.designation }.distinct())
        assertTrue(company.addOptions("k-j1-r1").isEmpty(), "nothing under it yet, and no template of patrols")
        assertTrue(company.addOptions("gone").isEmpty())
    }

    @Test
    fun `adding is all or nothing, and refused saying why`() {
        val next = company.proposal("k")!!
        val added = company.addFilled("k", next, Random(6)).ok()
        assertEquals(refused(Edit.Reason.DUPLICATE_NAME), added.addFilled("k", next, Random(7)), "a second tap on the same row")
        assertEquals(refused(Edit.Reason.NO_SUCH_UNIT), company.addFilled("nope", next))
        assertEquals(refused(Edit.Reason.NO_SUCH_UNIT), company.remove("k-j4").addFilled("k-j4", company.proposal("k-j4")!!))
        val bad = Proposal(listOf(OrbatUnit("x", "a|b", unit("121100", Echelon.PLATOON), null)), null, null, null)
        assertEquals(refused(Edit.Reason.BAD_LABEL), company.addFilled("k", bad))
        val slash = Proposal(listOf(OrbatUnit("x", "5/J", unit("121100", Echelon.PLATOON), null)), null, null, null)
        assertEquals(refused(Edit.Reason.BAD_LABEL), company.addFilled("k", slash))
        val hostile = MilSymbol(Identity.HOSTILE, SymbolSet.LAND_UNIT, "121100", Echelon.PLATOON)
        val enemy = Proposal(next.units + OrbatUnit("y", "1R", hostile, next.units.first().id), null, null, null)
        assertEquals(refused(Edit.Reason.NOT_FRIENDLY), company.addFilled("k", enemy), "any unit in it")
        val stale = Proposal(next.units, "4J", null, "k-j9")
        assertEquals(
            "5J",
            company
                .addFilled("k", stale)
                .ok()
                .children("k")
                .last()
                .designation,
            "a sibling gone: at the end",
        )
    }

    @Test
    fun `adding never passes 500 units, nor half fills`() {
        val squad = unit("121100", Echelon.SECTION).sidc
        val extra = (1..Orbat.MAX_UNITS - 6 - company.units.size).joinToString("\n") { "x$it|X$it|$squad|k-knto" }
        val almost = Orbat.parse(company.format() + "\n" + extra)
        assertEquals(Orbat.MAX_UNITS - 6, almost.units.size)
        val support = almost.proposal("k", Template.SUPPORT_PLATOON)!!
        assertEquals(8, support.size)
        assertEquals(refused(Edit.Reason.FULL), almost.addFilled("k", support), "8 would pass 500")
        val rifle = almost.proposal("k")!!
        assertEquals(6, rifle.size)
        val full = almost.addFilled("k", rifle).ok()
        assertEquals(Orbat.MAX_UNITS, full.units.size, "6 fit exactly")
        assertEquals(refused(Edit.Reason.FULL), full.addFilled("k-j1", full.proposal("k-j1")!!), "not one more")
    }

    @Test
    fun `new ids are never one in use, nor one twice`() {
        val top = Orbat.EMPTY.startOver(Orbat.lone("1K", unit("121100", Echelon.COMPANY)), Ids("uaaaaaaaa")).ok()
        val next = top.proposal("uaaaaaaaa")!!
        assertEquals(6, next.size)
        val drawn = listOf("uaaaaaaaa", "u00000000", "u00000000", "u11111111", "u22222222", "u33333333", "u44444444", "u55555555")
        val added = top.addFilled("uaaaaaaaa", next, Ids(*drawn.toTypedArray())).ok()
        assertEquals(
            listOf("uaaaaaaaa", "u00000000", "u11111111", "u22222222", "u33333333", "u44444444", "u55555555"),
            added.units.map { it.id },
        )
    }

    // Draws the characters of [ids] in turn, each without its u.
    private class Ids(
        vararg ids: String,
    ) : Random() {
        private val chars = ids.joinToString("") { it.drop(1) }
        private var next = 0

        override fun nextBits(bitCount: Int): Int = 0

        override fun nextInt(until: Int): Int = "0123456789abcdefghijklmnopqrstuvwxyz".indexOf(chars[next++])
    }
}
