package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Status
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SectorsTest : InboxFixture() {
    private val company = Orbat.FINNISH_RIFLE_COMPANY
    private var areas = mapOf<String, List<Shape>>()
    private var marks = mapOf<String, List<Shape>>()

    private fun report(
        uid: String,
        east: Double,
        north: Double = 0.0,
        reporter: String? = null,
    ) = observe(enemy(uid, north, east).copy(reporterUnit = reporter))

    private fun picture(
        orbat: Orbat = company,
        unit: String? = "k",
    ) = Sectors.group(inbox.reports(), orbat, unit, areas, marks)

    private fun sectorOf(uid: String) = picture()!!.sectors.getValue(uid)

    @Test
    fun `a company leader sees a cell per platoon in ORBAT order, then No sector`() {
        val picture = picture()!!
        val names = picture.cells.map { it.unit?.designation }
        assertEquals(listOf("KNTOJ", "1J", "2J", "3J", "4J", "KRHJ", "HUOLJ", null), names)
        assertEquals(Echelon.PLATOON, picture.echelon)
        assertTrue(picture.cells.all { it.count == 0 && !it.unread && it.newest == null })
    }

    @Test
    fun `no picture without my unit set, or for a unit without sub-units`() {
        assertNull(picture(unit = null), "never the ORBAT root as a fallback")
        assertNull(picture(unit = "k-j1-r1"))
        assertNull(picture(unit = "gone"))
        assertEquals(5, picture(unit = "k-j1")?.cells?.size?.minus(1), "a platoon leader sees its squads")
        assertEquals(Echelon.SECTION, picture(unit = "k-j1")?.echelon)
    }

    @Test
    fun `a report in a sector beyond every band can be flown to, and reading it clears the dot`() {
        marks = mapOf("k-j3" to listOf(point(east = 6_000.0)))
        report("far", east = 5_000.0)
        assertEquals(Band.OUT, inbox.reports().single().band)
        assertTrue(inbox.rows().isEmpty(), "never listed in the Inbox itself")
        assertEquals("far", inbox.find("far")?.key)
        assertNull(inbox.find("nothing"))
        val cell = { picture()!!.cells.single { it.unit?.id == "k-j3" } }
        assertTrue(cell().unread)
        assertTrue(inbox.markRead(listOf("far")))
        assertFalse(cell().unread)
        assertEquals(1, cell().count)
    }

    @Test
    fun `a drawn area of operations comes first`() {
        areas = mapOf("k-j1" to listOf(square(4_000.0, -1_000.0, 2_000.0)))
        marks = mapOf("k-j2" to listOf(point(east = 5_100.0)))
        report("in", east = 5_000.0)
        assertEquals("k-j1", sectorOf("in"))
    }

    @Test
    fun `else the sub-unit with the nearest mark within 3 km`() {
        marks = mapOf("k-j2" to listOf(point(east = 6_000.0)), "k-j3" to listOf(point(east = 3_500.0), point(east = 11_000.0)))
        report("a", east = 5_000.0)
        report("b", east = 9_000.0)
        report("far", east = 20_000.0)
        assertEquals("k-j2", sectorOf("a"))
        assertEquals("k-j3", sectorOf("b"))
        assertNull(sectorOf("far"))
    }

    @Test
    fun `else the sub-unit above the reporter, else No sector`() {
        report("by-3j", east = 20_000.0, reporter = "k-j3-r2")
        report("by-company", east = 20_000.0, reporter = "k")
        report("by-stranger", east = 20_000.0, reporter = "elsewhere")
        assertEquals("k-j3", sectorOf("by-3j"))
        assertNull(sectorOf("by-company"))
        assertNull(sectorOf("by-stranger"))
    }

    @Test
    fun `a unit gone from the ORBAT falls to the next rule`() {
        areas = mapOf("k-j2" to listOf(square(4_000.0, -1_000.0, 2_000.0)))
        marks = mapOf("k-j2" to listOf(point(east = 5_000.0)))
        report("r", east = 5_000.0, reporter = "k-j4-r1")
        val picture = picture(company.remove("k-j2"))!!
        assertEquals("k-j4", picture.sectors["r"])
        assertTrue(picture.cells.none { it.unit?.id == "k-j2" })
    }

    @Test
    fun `cells count fresh present reports of any distance, with the dot and the newest`() {
        marks = mapOf("k-j1" to listOf(point(east = 10_000.0)))
        report("new", east = 10_000.0)
        report("read", east = 10_100.0)
        observe(enemy("older", 0.0, 10_200.0, time = now - 10 * minute))
        observe(enemy("stale", 0.0, 10_300.0, time = now - 25 * hour))
        observe(enemy("destroyed", 0.0, 10_400.0, status = Status.DESTROYED))
        report("removed", east = 10_500.0)
        inbox.remove("removed", now)
        report("turned", east = 10_600.0)
        observe(enemy("turned", 0.0, 10_600.0, identity = Identity.NEUTRAL))
        inbox.markRead(listOf("new", "read", "older"))
        val cell = picture()!!.cells.single { it.unit?.id == "k-j1" }
        assertEquals(Cell(company.unit("k-j1"), 3, false, now), cell)
        report("unread", east = 10_700.0)
        assertTrue(picture()!!.cells.single { it.unit?.id == "k-j1" }.unread)
        assertEquals(4, picture()!!.sectors.size)
    }

    @Test
    fun `invalid shapes from the caller are passed over`() {
        areas = mapOf("k-j1" to listOf(Shape(listOf(HOME, Point(Double.NaN, 0.0)), closed = true)))
        marks = mapOf("k-j1" to listOf(Shape(emptyList())))
        report("r", east = 0.0)
        assertNull(sectorOf("r"))
    }
}
