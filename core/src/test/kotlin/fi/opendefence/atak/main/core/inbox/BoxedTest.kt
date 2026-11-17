package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BoxedTest {
    private val me = Boxed(point())

    @Test
    fun `overlapping and near boxes may reach, far ones may not`() {
        assertTrue(me.mayReach(Boxed(square(-500.0, -500.0, 1_000.0)), 0.0), "inside")
        assertTrue(me.mayReach(Boxed(point(east = 150.0, north = 100.0)), 200.0))
        assertFalse(me.mayReach(Boxed(point(east = 3_000.0, north = 4_000.0)), 1_000.0))
        assertFalse(me.mayReach(Boxed(point(north = 5_000.0)), 4_000.0))
        assertFalse(me.mayReach(Boxed(square(2_000.0, 0.0, 500.0)), 0.0), "2 km apart")
    }

    @Test
    fun `a box is measured to its nearest side, not its middle`() {
        val long = Boxed(Shape(listOf(HOME.at(-10_000.0, 3_000.0), HOME.at(10_000.0, 3_000.0))))
        assertTrue(me.mayReach(long, 3_100.0))
        assertFalse(me.mayReach(long, 2_900.0))
    }

    @Test
    fun `the limit is kept with a hair of slack for the sphere`() {
        // gap measures two points on the sphere, a tenth of a percent shorter than the flat map
        assertTrue(me.mayReach(Boxed(point(north = 1_001.0)), 1_000.0))
        assertFalse(me.mayReach(Boxed(point(north = 1_100.0)), 1_000.0))
    }

    @Test
    fun `longitudes meet round the antimeridian`() {
        val west = Boxed(Shape(listOf(Point(10.0, 179.999))))
        val east = Boxed(Shape(listOf(Point(10.0, -179.999))))
        assertTrue(west.mayReach(east, 300.0), "about 220 m apart")
        assertFalse(west.mayReach(east, 100.0))
        assertFalse(west.mayReach(Boxed(Shape(listOf(Point(10.0, -178.0)))), 100_000.0), "2 degrees is over 200 km")
    }

    @Test
    fun `a box half the world wide holds every longitude`() {
        val wide = Boxed(Shape(listOf(Point(10.0, -100.0), Point(10.0, 100.0))))
        val seam = Boxed(Shape(listOf(Point(10.0, 179.0), Point(10.0, -179.0))))
        val elsewhere = Boxed(Shape(listOf(Point(10.0, 150.0))))
        assertTrue(wide.mayReach(elsewhere, 1_000.0))
        assertTrue(elsewhere.mayReach(wide, 1_000.0))
        assertTrue(Boxed(Shape(listOf(Point(10.0, 0.0)))).mayReach(seam, 1_000.0), "a line across the seam holds every longitude")
        assertFalse(wide.mayReach(Boxed(Shape(listOf(Point(20.0, 150.0)))), 1_000.0), "but not every latitude")
    }

    @Test
    fun `near a pole only latitude tells`() {
        val pole = Boxed(Shape(listOf(Point(89.9999, 0.0))))
        assertTrue(pole.mayReach(Boxed(Shape(listOf(Point(89.9999, 90.0)))), 1_000.0), "a degree of longitude is a fifth of a metre there")
        assertFalse(pole.mayReach(Boxed(Shape(listOf(Point(89.0, 0.0)))), 1_000.0))
    }
}
