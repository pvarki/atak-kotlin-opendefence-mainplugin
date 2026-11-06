package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Status
import kotlin.test.Test
import kotlin.test.assertEquals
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

    private fun near(
        orbat: Orbat = company,
        unit: String? = "k",
    ) = Sectors.near(inbox.reports(), orbat, unit, areas, marks)

    private fun sectorOf(uid: String) = near()[uid]

    @Test
    fun `nothing near without my unit set, or for a unit without sub-units`() {
        marks = mapOf("k-j1" to listOf(point(east = 5_000.0)))
        report("r", east = 5_000.0)
        assertEquals(mapOf("r" to "k-j1"), near())
        assertTrue(near(unit = null).isEmpty(), "never the ORBAT root as a fallback")
        assertTrue(near(unit = "k-j1-r1").isEmpty())
        assertTrue(near(unit = "gone").isEmpty())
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
    fun `a mark or an area far off is passed over, a near one is not`() {
        areas = mapOf("k-j1" to listOf(square(200_000.0, 0.0, 2_000.0)), "k-j2" to listOf(square(4_000.0, -1_000.0, 2_000.0)))
        marks = mapOf("k-j3" to listOf(point(east = 100_000.0), point(east = 2_000.0)), "k-j4" to listOf(point(north = 900_000.0)))
        report("in", east = 5_000.0)
        report("by-3j", east = 1_000.0)
        report("away", east = 50_000.0)
        assertEquals(mapOf("in" to "k-j2", "by-3j" to "k-j3"), near())
    }

    @Test
    fun `a mark the report is on beats the nearer marks before it, and equals go to the first`() {
        marks =
            mapOf(
                "k-j1" to listOf(point(east = 2_500.0)),
                "k-j2" to listOf(point(east = 1_000.0)),
                "k-j3" to listOf(point(east = 1_000.0)),
                "k-j4" to listOf(point(east = 0.0)),
            )
        report("on", east = 0.0)
        report("between", east = 1_500.0)
        assertEquals("k-j4", sectorOf("on"), "k-j2's is 1 km off, k-j4's is under it")
        assertEquals("k-j2", sectorOf("between"), "500 m from k-j2's and from k-j3's: the first")
    }

    @Test
    fun `else none, whoever reported it`() {
        marks = mapOf("k-j1" to listOf(point(east = 5_000.0)))
        report("by-3j", east = 20_000.0, reporter = "k-j3-r2")
        report("by-company", east = 20_000.0, reporter = "k")
        report("by-3j-near-1j", east = 5_000.0, reporter = "k-j3")
        assertEquals(mapOf("by-3j-near-1j" to "k-j1"), near(), "by place only")
    }

    @Test
    fun `a unit gone from the ORBAT falls to the next rule`() {
        areas = mapOf("k-j2" to listOf(square(4_000.0, -1_000.0, 2_000.0)))
        marks = mapOf("k-j2" to listOf(point(east = 5_000.0)), "k-j4" to listOf(point(east = 6_000.0)))
        report("r", east = 5_000.0, reporter = "k-j2-r1")
        assertEquals("k-j4", near(company.remove("k-j2"))["r"])
        assertEquals(emptyMap(), near(company.remove("k-j2").remove("k-j4")))
    }

    @Test
    fun `only reports the picture counts`() {
        marks = mapOf("k-j1" to listOf(point(east = 10_000.0)))
        report("new", east = 10_000.0)
        observe(enemy("stale", 0.0, 10_300.0, time = now - 25 * hour))
        observe(enemy("destroyed", 0.0, 10_400.0, status = Status.DESTROYED))
        report("turned", east = 10_600.0)
        observe(enemy("turned", 0.0, 10_600.0, identity = Identity.NEUTRAL))
        assertEquals(mapOf("new" to "k-j1"), near())
    }

    @Test
    fun `invalid shapes from the caller are passed over`() {
        areas = mapOf("k-j1" to listOf(Shape(listOf(HOME, Point(Double.NaN, 0.0)), closed = true)))
        marks = mapOf("k-j1" to listOf(Shape(emptyList())))
        report("r", east = 0.0)
        assertNull(sectorOf("r"))
    }
}
