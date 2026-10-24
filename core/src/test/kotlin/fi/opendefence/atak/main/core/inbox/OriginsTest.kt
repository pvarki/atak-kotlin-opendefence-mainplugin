package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.orbat.Edit
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Status
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OriginsTest : InboxFixture() {
    private val company = Orbat.FINNISH_RIFLE_COMPANY

    private fun report(
        uid: String,
        reporter: String?,
        east: Double = 0.0,
    ) = observe(enemy(uid, 0.0, east).copy(reporterUnit = reporter))

    private fun picture(
        orbat: Orbat = company,
        unit: String? = "k",
    ) = Origins.group(inbox.pictured(), orbat, unit)

    private fun originOf(uid: String) = picture()!!.origins.getValue(uid)

    private fun count(id: String?) = picture()!!.cells.single { it.unit?.id == id }.count

    @Test
    fun `a company leader sees a cell per platoon in ORBAT order, then the company itself, then Others`() {
        val picture = picture()!!
        val names = picture.cells.map { it.unit?.designation }
        assertEquals(listOf("KNTOJ", "1J", "2J", "3J", "4J", "KRHJ", "HUOLJ", "1K", null), names)
        assertEquals("k", picture.mine.id)
        assertTrue(picture.cells.all { it.count == 0 && !it.unread && it.newest == null })
    }

    @Test
    fun `my unit's own cell is its HQ, in its name and over its list`() {
        val picture = picture()!!
        assertEquals(listOf("KNTOJ", "1J", "2J", "3J", "4J", "KRHJ", "HUOLJ", "1K HQ", null), picture.cells.map(picture::name))
        assertEquals("1K HQ", picture.title(picture.cells.single { it.unit?.id == "k" }, company))
        assertEquals("2J", picture.title(picture.cells.single { it.unit?.id == "k-j2" }, company))
        assertNull(picture.title(picture.cells.last(), company), "Others")
        val platoon = picture(unit = "k-j1")!!
        assertEquals("1J HQ", platoon.name(platoon.cells.single { it.unit?.id == "k-j1" }))
        assertEquals("1R/1J", platoon.title(platoon.cells.single { it.unit?.id == "k-j1-r1" }, company))
        assertEquals("1J HQ", platoon.title(platoon.cells.single { it.unit?.id == "k-j1" }, company), "the top unit left out")
        val patrolled = assertIs<Edit.Ok>(company.addFilled("k-j1-r1", company.proposal("k-j1-r1")!!)).orbat
        val section = picture(patrolled, unit = "k-j1-r1")!!
        val own = section.cells.single { it.unit?.id == "k-j1-r1" }
        assertEquals("1R HQ", section.name(own))
        assertEquals("1R HQ", section.title(own, patrolled), "not 1R/1J HQ, which reads as 1R of the 1J HQ")
        assertEquals("1P/1R/1J", section.title(section.cells.first(), patrolled), "a sub-unit with the units above it")
    }

    @Test
    fun `no picture without my unit set, or for a unit without sub-units`() {
        assertNull(picture(unit = null), "never the ORBAT root as a fallback")
        assertNull(picture(unit = "k-j1-r1"))
        assertNull(picture(unit = "gone"))
        val platoon = picture(unit = "k-j1")!!
        assertEquals(listOf("JOR", "1R", "2R", "3R", "TJR", "1J", null), platoon.cells.map { it.unit?.designation })
    }

    @Test
    fun `a report counts for the sub-unit it was made in or under, wherever it lies`() {
        report("by-2j", reporter = "k-j2")
        report("by-2j-squad", reporter = "k-j2-r3", east = 40_000.0)
        report("by-krh", reporter = "k-krh-taso")
        assertEquals("k-j2", originOf("by-2j"))
        assertEquals("k-j2", originOf("by-2j-squad"))
        assertEquals("k-krh", originOf("by-krh"))
        assertEquals(2, count("k-j2"))
        assertEquals(0, count("k-j1"))
    }

    @Test
    fun `my unit's own reports, through none of its sub-units, count for my unit itself`() {
        report("by-company", reporter = "k")
        assertEquals("k", originOf("by-company"))
        assertEquals(1, count("k"))
        assertEquals(0, count(null))
    }

    @Test
    fun `this phone's own reports count by their unit too, read`() {
        observe(enemy("mine", 0.0, 0.0, mine = true).copy(reporterUnit = "k"))
        observe(enemy("mine-as-1j", 0.0, 100.0, mine = true).copy(reporterUnit = "k-j1"))
        assertTrue(inbox.rows().isEmpty(), "never a row")
        val own = picture()!!.cells.single { it.unit?.id == "k" }
        assertEquals(Cell(company.unit("k"), 1, false, now), own)
        assertEquals(1, count("k-j1"), "placed while my unit was 1J")
    }

    @Test
    fun `reports from outside my unit, an unknown unit or none count under Others`() {
        report("by-other-platoon", reporter = "k-j3")
        report("by-company", reporter = "k")
        report("by-stranger", reporter = "elsewhere")
        report("by-nobody", reporter = null)
        val platoon = picture(unit = "k-j1")!!
        assertEquals(
            mapOf("by-other-platoon" to null, "by-company" to null, "by-stranger" to null, "by-nobody" to null),
            platoon.origins,
            "the unit above mine and a sibling are outside it too",
        )
        assertEquals(4, platoon.cells.last().count)
    }

    @Test
    fun `a unit gone from the ORBAT counts under Others, and its cell goes`() {
        report("r", reporter = "k-j2-r1")
        val picture = picture(company.remove("k-j2"))!!
        assertNull(picture.origins["r"])
        assertTrue(picture.cells.none { it.unit?.id == "k-j2" })
    }

    @Test
    fun `cells count fresh present reports of any distance, with the dot and the newest`() {
        report("new", "k-j1", east = 10_000.0)
        report("read", "k-j1", east = 10_100.0)
        observe(enemy("older", 0.0, 10_200.0, time = now - 10 * minute).copy(reporterUnit = "k-j1-r1"))
        observe(enemy("stale", 0.0, 10_300.0, time = now - 25 * hour).copy(reporterUnit = "k-j1"))
        observe(enemy("destroyed", 0.0, 10_400.0, status = Status.DESTROYED).copy(reporterUnit = "k-j1"))
        report("removed", "k-j1", east = 10_500.0)
        inbox.remove("removed", now)
        report("turned", "k-j1", east = 10_600.0)
        observe(enemy("turned", 0.0, 10_600.0, identity = Identity.NEUTRAL).copy(reporterUnit = "k-j1"))
        inbox.markRead(listOf("new", "read", "older"))
        val cell = picture()!!.cells.single { it.unit?.id == "k-j1" }
        assertEquals(Cell(company.unit("k-j1"), 3, false, now), cell)
        report("unread", "k-j1", east = 10_700.0)
        assertTrue(picture()!!.cells.single { it.unit?.id == "k-j1" }.unread)
        assertEquals(4, picture()!!.origins.size)
    }

    @Test
    fun `a report beyond every band can be flown to, and reading it clears the dot`() {
        report("far", "k-j3", east = 5_000.0)
        assertEquals(Band.OUT, inbox.reports().single().band)
        assertTrue(inbox.rows().isEmpty(), "never listed in the Inbox itself")
        val cell = { picture()!!.cells.single { it.unit?.id == "k-j3" } }
        assertTrue(cell().unread)
        assertTrue(inbox.markRead(listOf("far")))
        assertFalse(cell().unread)
        assertEquals(1, cell().count)
    }

    @Test
    fun `a row names who reported it, me first, else Received's author, else its map item's`() {
        val alfa = Author(Author.How.BY, Who("ALFA-2"))
        val facts = AuthorFacts(point = true, owner = "BRAVO-1")
        val bravo = Author(Author.How.BY, Who("BRAVO-1"))
        assertEquals(Author(Author.How.YOU), Origins.author(own = true, received = alfa, facts = facts))
        assertEquals(alfa, Origins.author(own = false, received = alfa, facts = facts))
        assertEquals(bravo, Origins.author(own = false, received = null, facts = facts))
        assertEquals(bravo, Origins.author(false, Author(Author.How.BY, Who(null)), facts), "Received knows no name")
        assertEquals(bravo, Origins.author(false, Author(Author.How.NONE), facts))
        assertEquals(Author(Author.How.NONE), Origins.author(false, null, null))
        assertEquals(Author(Author.How.NONE), Origins.author(false, null, AuthorFacts(point = true, owner = "bad\u202Ename")), "NetText")
    }

    @Test
    fun `the first ten sub-units have a cell, and a later one's reports count under Others`() {
        val battalion =
            Orbat.parse(
                (
                    listOf("p|1P|10031000161211000000|") + (1..12).map { "c$it|${it}K|10031000151211000000|p" } +
                        "c11-j1|1J|10031000141211000000|c11"
                ).joinToString("\n"),
            )
        assertEquals(12, battalion.children("p").size)
        report("tenth", "c10")
        report("eleventh", "c11-j1", east = 100.0)
        report("twelfth", "c12", east = 200.0)
        val picture = picture(battalion, "p")!!
        val cells = battalion.children("p").take(Picture.MAX_SUB_UNITS) + battalion.unit("p") + null
        assertEquals(cells, picture.cells.map { it.unit })
        assertEquals("c10", picture.origins["tenth"])
        assertNull(picture.origins.getValue("eleventh"))
        assertNull(picture.origins.getValue("twelfth"))
        assertEquals(2, picture.cells.last().count)
        assertEquals(4, picture.columns, "twelve")
    }

    @Test
    fun `the grid has three or four columns`() {
        val units = company.units.take(13)
        val mine = company.unit("k")!!
        val cells = units.map { Cell(it, 0, false, null) } + Cell(mine, 1, false, 1L) + Cell(null, 2, true, 1L)
        val few = Picture(mine, cells.takeLast(3), emptyMap())
        assertEquals(3, few.columns, "three")
        assertEquals(3, picture()!!.columns, "a company's nine")
        assertEquals(4, picture(unit = "k-j1")!!.columns, "a platoon's seven")
        assertEquals(4, Picture(mine, cells.takeLast(8), emptyMap()).columns, "eight")
        assertEquals(3, Picture(mine, cells.takeLast(5), emptyMap()).columns, "five")
    }

    @Test
    fun `on its side, cells go on one line only where three rows would not fit`() {
        val company = picture()!!
        assertEquals(3, company.rows)
        assertTrue(company.oneLine(turned = true))
        assertFalse(company.oneLine(turned = false), "upright, a name over its count")
        val platoon = picture(unit = "k-j1")!!
        assertEquals(2, platoon.rows)
        assertFalse(platoon.oneLine(turned = true))
    }
}
