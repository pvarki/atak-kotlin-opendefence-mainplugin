package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UnitAreaTest {
    private val ao = square(0.0, 0.0, 2_000.0)
    private val mark = point(east = 10_000.0)

    // The real distances, noting the shapes it was asked to measure a report against.
    private class Counting : Gaps {
        val measured = mutableListOf<Shape>()

        override fun between(
            a: Shape,
            b: Shape,
        ): Double = gap(a, b).also { measured += b }
    }

    @Test
    fun `a drawn area of operations is in the area, and so is a kilometre around my unit's marks`() {
        val area = UnitArea(listOf(ao), listOf(mark))
        assertEquals(0.0, area.outside(point(east = 1_000.0, north = 1_000.0)))
        assertNear(150.0, area.outside(point(east = 2_150.0, north = 1_000.0)))
        assertEquals(0.0, area.outside(point(east = 10_900.0)), "a drawn area never takes the marks' reach away")
        assertNear(100.0, area.outside(point(east = 8_900.0)), tolerance = 5.0) // the nearer of the two
    }

    @Test
    fun `an area drawn far off cannot move the area off my unit's marks`() {
        val far = square(50_000.0, 50_000.0, 2_000.0)
        val area = UnitArea(listOf(far), listOf(mark))
        assertEquals(0.0, area.outside(point(east = 10_500.0)))
        assertEquals(0.0, area.outside(point(east = 51_000.0, north = 51_000.0)))
    }

    @Test
    fun `without a drawn area it reaches a kilometre around my unit's marks`() {
        val other = point(north = -5_000.0)
        val area = UnitArea(emptyList(), listOf(mark, other))
        assertEquals(0.0, area.outside(point(east = 10_000.0, north = 999.0)))
        assertEquals(0.0, area.outside(point(east = 10_900.0)))
        assertNear(100.0, area.outside(point(east = 11_100.0)))
        assertNear(100.0, area.outside(point(north = -3_900.0)), tolerance = 5.0)
    }

    @Test
    fun `a shape counts by its nearest part`() {
        val line = Shape(listOf(HOME.at(-3_000.0, 1_000.0), HOME.at(500.0, 1_000.0)))
        assertEquals(0.0, UnitArea(listOf(ao), emptyList()).outside(line))
    }

    @Test
    fun `a shape far from every part is not measured, and is out whatever the figure`() {
        val counting = Counting()
        val measured = counting.measured
        val area = UnitArea(listOf(ao), listOf(mark), counting)
        val far = area.outside(point(east = 50_000.0, north = 30_000.0))
        assertTrue(far != null && far > Band.AREA_OUT, "was $far")
        assertEquals(emptyList(), measured)
        assertEquals(Band.OUT, Band.band(null, far, 2_000, null))
    }

    @Test
    fun `a near shape is measured, the others passed over`() {
        val counting = Counting()
        val measured = counting.measured
        val area = UnitArea(listOf(ao), listOf(mark), counting)
        assertNear(150.0, area.outside(point(east = 2_150.0)))
        assertEquals(listOf(ao), measured, "the mark, eight kilometres off, was not")
        assertNear(100.0, area.outside(point(east = 8_900.0)), tolerance = 5.0)
        assertEquals(listOf(ao, mark), measured, "this time the drawn area, 7 km off, was passed over")
    }

    @Test
    fun `the first shape the report is inside ends the walk`() {
        val counting = Counting()
        val measured = counting.measured
        val other = square(500.0, 500.0, 2_000.0)
        val drawn = UnitArea(listOf(ao, other, other), listOf(mark), counting)
        assertEquals(0.0, drawn.outside(point(east = 1_000.0, north = 1_000.0)))
        assertEquals(listOf(ao), measured, "neither the second area nor the mark")
        measured.clear()
        val reached = UnitArea(emptyList(), listOf(mark, mark, mark), counting)
        assertEquals(0.0, reached.outside(point(east = 10_500.0)))
        assertEquals(listOf(mark), measured)
    }

    @Test
    fun `it answers the bands as it did with every shape measured`() {
        val line = Shape(listOf(HOME.at(-3_000.0, 4_000.0), HOME.at(6_000.0, 7_000.0), HOME.at(12_000.0, -2_000.0)))
        val drawn = listOf(ao, square(5_000.0, 5_000.0, 800.0), square(-9_000.0, -300.0, 4_000.0))
        val marks = listOf(mark, point(north = -5_000.0), line, point(east = -20_000.0, north = 20_000.0))
        val area = UnitArea(drawn, marks)
        val shapes =
            listOf(Shape(listOf(HOME.at(-2_000.0, -2_000.0), HOME.at(11_000.0, 9_000.0)))) +
                (-24..32).flatMap { e -> (-20..24).step(4).map { n -> point(e * 400.0, n * 400.0) } } +
                listOf(square(1_500.0, 1_500.0, 600.0), square(-12_000.0, -600.0, 100.0), line)
        for (shape in shapes) {
            val exact = drawn.map { gap(shape, it) } + marks.map { (gap(shape, it) - UnitArea.MARK_REACH).coerceAtLeast(0.0) }
            val every = exact.min()
            val now = area.outside(shape)!!
            if (every > Band.AREA_OUT) {
                assertTrue(now > Band.AREA_OUT, "$now")
            } else {
                assertEquals(every, now, "exact within the bands' reach")
            }
        }
    }

    @Test
    fun `invalid and open shapes are left out, and nothing left is no area`() {
        val open = Shape(ao.points, closed = false)
        val broken = Shape(listOf(HOME, Point(Double.NaN, 0.0)))
        val area = UnitArea(listOf(open, broken, Shape(ao.points.take(2), closed = true)), listOf(broken))
        assertNull(area.outside(point()))
    }
}
