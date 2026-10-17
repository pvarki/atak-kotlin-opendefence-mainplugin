package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UnitAreaTest {
    private val ao = square(0.0, 0.0, 2_000.0)
    private val mark = point(east = 10_000.0)

    @Test
    fun `a drawn area of operations is the area, and the marks are not`() {
        val area = UnitArea(listOf(ao), listOf(mark))
        assertTrue(area.contains(point(east = 1_000.0, north = 1_000.0)))
        assertEquals(0.0, area.outside(point(east = 1_000.0, north = 1_000.0)))
        assertNear(300.0, area.outside(point(east = 2_300.0, north = 1_000.0)))
        assertFalse(area.contains(point(east = 10_000.0)), "a mark counts only without a drawn area")
        assertEquals(ao, area.nearest(point(east = 9_000.0))?.anchor)
    }

    @Test
    fun `without a drawn area it reaches a kilometre around my unit's marks`() {
        val other = point(north = -5_000.0)
        val area = UnitArea(emptyList(), listOf(mark, other))
        assertTrue(area.contains(point(east = 10_000.0, north = 999.0)))
        assertEquals(0.0, area.outside(point(east = 10_900.0)))
        assertNear(200.0, area.outside(point(east = 11_200.0)))
        assertEquals(other, area.nearest(point(north = -4_000.0))?.anchor)
        assertNear(1_000.0, area.nearest(point(north = -4_000.0))?.metres)
    }

    @Test
    fun `a shape counts by its nearest part`() {
        val line = Shape(listOf(HOME.at(-3_000.0, 1_000.0), HOME.at(500.0, 1_000.0)))
        assertTrue(UnitArea(listOf(ao), emptyList()).contains(line))
    }

    @Test
    fun `invalid and open shapes are left out, and nothing left is no area`() {
        val open = Shape(ao.points, closed = false)
        val broken = Shape(listOf(HOME, Point(Double.NaN, 0.0)))
        val area = UnitArea(listOf(open, broken, Shape(ao.points.take(2), closed = true)), listOf(broken))
        assertTrue(area.isEmpty)
        assertNull(area.outside(point()))
        assertNull(area.nearest(point()))
        assertFalse(area.contains(point()))
        assertFalse(UnitArea(emptyList(), listOf(mark)).isEmpty)
    }
}
