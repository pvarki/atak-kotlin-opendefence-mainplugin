package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UnitAreaTest {
    private val ao = square(0.0, 0.0, 2_000.0)
    private val mark = point(east = 10_000.0)

    @Test
    fun `a drawn area of operations is in the area, and so is a kilometre around my unit's marks`() {
        val area = UnitArea(listOf(ao), listOf(mark))
        assertEquals(0.0, area.outside(point(east = 1_000.0, north = 1_000.0)))
        assertNear(300.0, area.outside(point(east = 2_300.0, north = 1_000.0)))
        assertEquals(0.0, area.outside(point(east = 10_900.0)), "a drawn area never takes the marks' reach away")
        assertNear(1_000.0, area.outside(point(east = 8_000.0)), tolerance = 5.0) // the nearer of the two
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
        assertNear(200.0, area.outside(point(east = 11_200.0)))
        assertNear(1_000.0, area.outside(point(north = -3_000.0)), tolerance = 5.0)
    }

    @Test
    fun `a shape counts by its nearest part`() {
        val line = Shape(listOf(HOME.at(-3_000.0, 1_000.0), HOME.at(500.0, 1_000.0)))
        assertEquals(0.0, UnitArea(listOf(ao), emptyList()).outside(line))
    }

    @Test
    fun `invalid and open shapes are left out, and nothing left is no area`() {
        val open = Shape(ao.points, closed = false)
        val broken = Shape(listOf(HOME, Point(Double.NaN, 0.0)))
        val area = UnitArea(listOf(open, broken, Shape(ao.points.take(2), closed = true)), listOf(broken))
        assertNull(area.outside(point()))
    }
}
