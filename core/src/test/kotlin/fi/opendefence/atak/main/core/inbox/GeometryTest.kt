package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.relevance.distanceMeters
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GeometryTest {
    private val me = point()

    @Test
    fun `two points are measured on the sphere`() {
        val far = HOME.at(east = 3_000.0, north = 4_000.0)
        assertEquals(distanceMeters(HOME.lat, HOME.lon, far.lat, far.lon), gap(me, Shape(listOf(far))))
        assertNear(5_000.0, gap(me, Shape(listOf(far))), 10.0)
    }

    @Test
    fun `a line is measured to its nearest segment, and past its end to the end`() {
        val line = Shape(listOf(HOME.at(-1_000.0, 1_000.0), HOME.at(1_000.0, 1_000.0)))
        assertNear(1_000.0, gap(me, line))
        assertNear(1_000.0, gap(line, me), 3.0)
        assertNear(1_000.0, gap(point(east = 2_000.0, north = 1_000.0), line))
        val bent = Shape(listOf(HOME.at(5_000.0, 0.0), HOME.at(5_000.0, 3_000.0), HOME.at(-300.0, 3_000.0)))
        assertNear(3_000.0, gap(me, bent), 5.0)
    }

    @Test
    fun `inside an area is no distance, outside it the edge`() {
        assertEquals(0.0, gap(me, square(-500.0, -500.0, 1_000.0)))
        assertEquals(0.0, gap(square(-500.0, -500.0, 1_000.0), me))
        assertNear(500.0, gap(me, square(500.0, -500.0, 1_000.0)))
        assertNear(0.0, gap(point(east = 500.0), square(-500.0, -500.0, 1_000.0)))
    }

    @Test
    fun `a line through an area touches it with no corner inside`() {
        val through = Shape(listOf(HOME.at(-2_000.0, 0.0), HOME.at(2_000.0, 0.0)))
        assertEquals(0.0, gap(through, square(-500.0, -500.0, 1_000.0)))
        val crossing = Shape(listOf(HOME.at(0.0, -2_000.0), HOME.at(0.0, 2_000.0)))
        assertEquals(0.0, gap(through, crossing))
    }

    @Test
    fun `an area of two corners is a line`() {
        val flat = Shape(listOf(HOME.at(-500.0, 100.0), HOME.at(500.0, 100.0)), closed = true)
        assertNear(100.0, gap(me, flat))
    }

    @Test
    fun `bears to the nearest point, and not at all from on or inside`() {
        assertEquals(0, bearing(HOME, point(north = 1_000.0)))
        assertNull(bearing(HOME, me))
        val east = Shape(listOf(HOME.at(1_000.0, -1_000.0), HOME.at(1_000.0, 1_000.0)))
        assertEquals(90, bearing(HOME, east))
        assertEquals(180, bearing(HOME, square(-500.0, -2_000.0, 1_000.0)))
        assertNull(bearing(HOME, square(-500.0, -500.0, 1_000.0)))
        assertNull(bearing(HOME, Shape(listOf(HOME.at(-1_000.0, 0.0), HOME.at(1_000.0, 0.0)))))
    }

    @Test
    fun `a valid shape has one to 500 points in range`() {
        assertTrue(me.valid && square(0.0, 0.0, 10.0).valid)
        assertFalse(Shape(emptyList()).valid)
        assertFalse(Shape(List(Shape.MAX_POINTS + 1) { HOME }).valid)
        assertTrue(Shape(List(Shape.MAX_POINTS) { HOME }).valid)
        listOf(Point(Double.NaN, 0.0), Point(0.0, Double.NaN), Point(91.0, 0.0), Point(0.0, -181.0), Point(Double.POSITIVE_INFINITY, 0.0))
            .forEach { assertFalse(Shape(listOf(HOME, it)).valid, "$it") }
    }

    @Test
    fun `a fix is old after two minutes`() {
        val fix = Fix(HOME.lat, HOME.lon, at = 1_000)
        assertEquals(HOME, fix.point)
        assertFalse(fix.isOld(1_000 + Fix.OLD_MS))
        assertTrue(fix.isOld(1_001 + Fix.OLD_MS))
    }
}
