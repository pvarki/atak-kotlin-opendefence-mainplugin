package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.relevance.distanceMeters
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ItemPlaceTest {
    private val me = Point(60.17, 24.94)
    private val perLat = 111_320.0 // metres a degree of latitude, as the plane has it

    // The point [north] and [east] metres from [me].
    private fun at(
        north: Double,
        east: Double = 0.0,
    ) = Point(me.lat + north / perLat, me.lon + east / (perLat * Math.cos(Math.toRadians(me.lat))))

    private fun metres(
        a: Point,
        b: Point,
    ) = distanceMeters(a.lat, a.lon, b.lat, b.lon)

    @Test
    fun `the compass point is the nearest of eight`() {
        assertEquals(Compass.N, Compass.of(0))
        assertEquals(Compass.N, Compass.of(22))
        assertEquals(Compass.NE, Compass.of(23))
        assertEquals(Compass.E, Compass.of(90))
        assertEquals(Compass.S, Compass.of(180))
        assertEquals(Compass.SW, Compass.of(225))
        assertEquals(Compass.NW, Compass.of(337))
        assertEquals(Compass.N, Compass.of(338))
        assertEquals(Compass.N, Compass.of(359))
        assertEquals(Compass.NW, Compass.of(-45))
    }

    @Test
    fun `a point is measured from me`() {
        val w = Whereabouts.of(Shape(listOf(at(1_000.0))), me)!!
        assertEquals(at(1_000.0), w.centre)
        assertEquals(1_000.0, w.metres!!, 5.0)
        assertEquals(0, w.bearing)
        assertEquals(Compass.N, w.compass)
    }

    @Test
    fun `without a fix only the centre is known`() {
        val w = Whereabouts.of(Shape(listOf(at(1_000.0))), null)!!
        assertEquals(at(1_000.0), w.centre)
        assertNull(w.metres)
        assertNull(w.bearing)
        assertNull(w.compass)
        assertNull(Whereabouts.of(Shape(listOf(at(1_000.0))), Point(Double.NaN, 0.0))!!.metres)
    }

    @Test
    fun `inside an area there is no direction`() {
        val area = Shape(listOf(at(-500.0, -500.0), at(-500.0, 500.0), at(500.0, 500.0), at(500.0, -500.0)), closed = true)
        val w = Whereabouts.of(area, me)!!
        assertEquals(0.0, w.metres)
        assertNull(w.bearing)
        assertNull(w.compass)
        assertEquals(0.0, metres(me, w.centre), 5.0)
    }

    @Test
    fun `a line's centre is the middle of its bounds and its distance its nearest point`() {
        val line = Shape(listOf(at(1_000.0, 0.0), at(1_000.0, 2_000.0), at(3_000.0, 2_000.0)))
        val w = Whereabouts.of(line, me)!!
        assertEquals(0.0, metres(at(2_000.0, 1_000.0), w.centre), 5.0)
        assertEquals(1_000.0, w.metres!!, 5.0)
        assertEquals(Compass.N, w.compass)
    }

    @Test
    fun `a shape that is not valid has no place`() {
        assertNull(Whereabouts.of(Shape(emptyList()), me))
        assertNull(Whereabouts.of(Shape(listOf(Point(91.0, 0.0))), me))
    }

    @Test
    fun `a point is flown to with its surroundings`() {
        val (sw, ne) = MapFit.box(listOf(at(1_000.0)))
        assertEquals(MapFit.MIN_SPAN_M, metres(sw, Point(sw.lat, ne.lon)), 5.0)
        assertEquals(MapFit.MIN_SPAN_M, metres(sw, Point(ne.lat, sw.lon)), 5.0)
        assertEquals(0.0, metres(at(1_000.0), Point((sw.lat + ne.lat) / 2, (sw.lon + ne.lon) / 2)), 5.0)
    }

    @Test
    fun `a large area is flown to whole with room`() {
        val area = Shape(listOf(at(0.0), at(0.0, 10_000.0), at(3_000.0, 10_000.0)), closed = true).points
        val (sw, ne) = MapFit.box(area)
        assertEquals(10_000.0 / MapFit.ROOM, metres(sw, Point(sw.lat, ne.lon)), 50.0)
        assertEquals(MapFit.MIN_SPAN_M.coerceAtLeast(3_000.0 / MapFit.ROOM), metres(sw, Point(ne.lat, sw.lon)), 50.0)
        assertTrue(sw.lat < me.lat && ne.lat > at(3_000.0).lat && sw.lon < me.lon && ne.lon > at(0.0, 10_000.0).lon)
    }

    @Test
    fun `only valid points are flown to`() {
        assertEquals(emptyList(), MapFit.box(emptyList()))
        assertEquals(emptyList(), MapFit.box(listOf(Point(Double.NaN, 1.0))))
        assertEquals(MapFit.box(listOf(me)), MapFit.box(listOf(Point(200.0, 0.0), me)))
    }

    @Test
    fun `a box near a pole stays on the globe`() {
        val (_, ne) = MapFit.box(listOf(Point(89.999, 0.0)))
        assertEquals(90.0, ne.lat)
    }
}
