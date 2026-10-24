package fi.opendefence.atak.main.core.fire

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FiringAreaTest {
    private val o = Xy(0.0, 0.0)

    private fun near(
        expected: Xy,
        actual: Xy,
    ) = assertTrue(expected.distanceTo(actual) < 0.01, "$actual is not $expected")

    @Test
    fun `the plane goes there and back`() {
        val plane = Plane(60.17, 24.94)
        val p = plane.xy(60.18, 24.96)
        assertEquals(60.18, plane.lat(p), 1e-9)
        assertEquals(24.96, plane.lon(p), 1e-9)
        assertEquals(1113.2, p.y, 0.1)
        assertEquals(1110.0, p.x, 5.0) // a degree east is shorter this far north
    }

    @Test
    fun `the plane wraps round the antimeridian`() {
        val p = Plane(60.0, 179.99).xy(60.0, -179.99)
        assertEquals(1113.2, p.x, 0.1, "the short way, east")
        assertEquals(-179.99, Plane(60.0, 179.99).lon(p), 1e-9)
        assertEquals(179.99, Plane(60.0, -179.99).lon(Xy(-p.x, 0.0)), 1e-9)
    }

    @Test
    fun `a shape with no size is told apart`() {
        val dot = listOf(Xy(0.0, 0.0), Xy(1.0, 1.0), Xy(2.0, 0.0))
        assertTrue(hasNoSize(dot, closed = false, tolerance = 3.0), "a line within 3 m")
        assertFalse(hasNoSize(listOf(Xy(0.0, 0.0), Xy(10.0, 0.0)), closed = false, tolerance = 3.0))
        assertTrue(hasNoSize(dot, closed = true, tolerance = 3.0), "an area within 3 m")
        assertTrue(hasNoSize(listOf(Xy(0.0, 0.0), Xy(50.0, 1.0), Xy(100.0, 0.0)), closed = true, tolerance = 3.0), "in a row")
        assertFalse(hasNoSize(listOf(Xy(0.0, 0.0), Xy(30.0, 5.0), Xy(60.0, 0.0)), closed = true, tolerance = 3.0), "narrow but real")
        assertTrue(hasNoSize(emptyList(), closed = true, tolerance = 3.0))
    }

    @Test
    fun `bearings run clockwise from north`() {
        near(Xy(0.0, 10.0), o.toward(0.0, 10.0))
        near(Xy(10.0, 0.0), o.toward(90.0, 10.0))
        assertEquals(270.0, o.bearingTo(Xy(-5.0, 0.0)), 1e-9)
        assertEquals(350.0, normal(-10.0), 1e-9)
        assertEquals(20.0, clockwise(350.0, 10.0), 1e-9)
    }

    @Test
    fun `a firing position's area is a fan between its limits`() {
        val area = FiringArea(listOf(o), left = 330.0, right = 30.0, range = 500.0)
        assertEquals(60.0, area.spread, 1e-9)
        assertEquals(0.0, area.facing, 1e-9)
        val edge = area.outline()
        near(o.toward(330.0, 500.0), edge.first())
        near(o, edge.last())
        assertTrue(inside(Xy(0.0, 400.0), area.outline()))
        assertFalse(inside(Xy(0.0, 600.0), area.outline()), "beyond its range")
        assertFalse(inside(Xy(300.0, 100.0), area.outline()), "right of its right limit")
        assertFalse(inside(Xy(0.0, -100.0), area.outline()), "behind it")
    }

    @Test
    fun `without a range it reaches as far as ODMain looks`() {
        val area = FiringArea(listOf(o), 0.0, 90.0)
        assertEquals(FiringArea.SIGHT, area.reach)
        assertTrue(inside(Xy(1000.0, 1000.0), area.outline()))
    }

    @Test
    fun `equal limits are the whole circle`() {
        val area = FiringArea(listOf(o), 45.0, 45.0, 100.0)
        assertEquals(360.0, area.spread)
        listOf(0.0, 90.0, 180.0, 270.0).forEach { assertTrue(inside(o.toward(it + 10, 50.0), area.outline()), "at $it") }
        assertTrue(area.outline().none { it.distanceTo(o) < 1.0 }, "a circle, no spoke")
    }

    @Test
    fun `a fighting position's area runs from each end along its limit`() {
        val line = listOf(Xy(-100.0, 0.0), Xy(100.0, 0.0))
        val area = FiringArea(line, left = 340.0, right = 20.0, range = 300.0)
        val edge = area.outline()
        near(line.first().toward(340.0, 300.0), edge.first())
        near(line.last().toward(20.0, 300.0), edge[edge.size - 3])
        assertTrue(inside(Xy(-95.0, 250.0), area.outline()), "ahead of the left end")
        assertTrue(inside(Xy(0.0, 250.0), area.outline()))
        assertFalse(inside(Xy(0.0, -10.0), area.outline()), "behind the line")
    }

    @Test
    fun `a line is taken from its left end as it faces`() {
        val westToEast = listOf(Xy(-1.0, 0.0), Xy(1.0, 0.0))
        assertEquals(westToEast, FiringArea.leftToRight(westToEast, 0.0))
        assertEquals(westToEast.reversed(), FiringArea.leftToRight(westToEast, 180.0))
        assertEquals(westToEast, FiringArea.leftToRight(westToEast.reversed(), 0.0))
        assertEquals(listOf(o), FiringArea.leftToRight(listOf(o), 0.0))
    }

    @Test
    fun `a point along a line goes by length`() {
        val line = listOf(o, Xy(10.0, 0.0), Xy(10.0, 30.0))
        near(Xy(10.0, 10.0), pointAlong(line, 0.5))
        near(o, pointAlong(line, 0.0))
        near(Xy(10.0, 30.0), pointAlong(line, 1.0))
        near(o, pointAlong(listOf(o), 0.7))
    }

    @Test
    fun `the fighting position's symbol has teeth ahead and its limits at the ends`() {
        val line = listOf(Xy(-100.0, 0.0), Xy(100.0, 0.0))
        val symbol = fightingPosition(line, FiringArea(line, left = 330.0, right = 30.0))
        near(line.first().toward(330.0, 60.0), symbol.first())
        near(line.first(), symbol[1])
        near(line.last(), symbol[symbol.size - 2])
        near(line.last().toward(30.0, 60.0), symbol.last())
        val tips = symbol.subList(1, symbol.size - 1).filter { it.y > 1.0 }
        assertEquals(8, tips.size, "eight teeth")
        assertTrue(tips.all { kotlin.math.abs(it.y - 12.5) < 0.01 }, "as tall as they are wide, all ahead")
        assertTrue(symbol.none { it.y < -0.01 }, "nothing behind the line")
        assertEquals(2 + 8 * 3 + 2, symbol.size)
    }

    @Test
    fun `the symbol follows the line round its corners`() {
        val line = listOf(Xy(-100.0, 0.0), Xy(0.0, 0.0), Xy(0.0, 100.0))
        val symbol = fightingPosition(line, FiringArea(line, 0.0, 90.0))
        assertTrue(Xy(0.0, 0.0) in symbol, "the corner, between two teeth")
        assertTrue(symbol.any { it.x < -1.0 && it.y > 1.0 } && symbol.any { it.x < -1.0 && it.y > 50.0 }, "teeth on the inside of the bend")
    }

    @Test
    fun `a long fighting position spreads its teeth out`() {
        val line = listOf(Xy(0.0, 0.0), Xy(300_000.0, 0.0)) // drawn across a country, zoomed out
        val symbol = fightingPosition(line, FiringArea(line, 0.0, 0.0))
        assertEquals(2 + 64 * 3 + 2, symbol.size, "at most 64 teeth")
        val tips = symbol.subList(1, symbol.size - 1).filter { it.y > 1.0 }
        assertTrue(tips.all { kotlin.math.abs(it.y - 300_000.0 / 64 / 2) < 0.01 }, "evenly")
    }

    @Test
    fun `a short fighting position keeps its teeth and strokes readable`() {
        val line = listOf(Xy(0.0, 0.0), Xy(20.0, 0.0))
        val symbol = fightingPosition(line, FiringArea(line, 0.0, 0.0))
        near(Xy(0.0, 15.0), symbol.first())
        assertEquals(2 + 2 * 3 + 2, symbol.size, "two 10 m teeth between the strokes")
    }
}
