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

    // Where [p] lands on the screen with [camera], its centre at [focus], the screen's top facing [rotation].
    private fun landed(
        camera: MapCamera,
        p: Point,
        focus: Px,
        rotation: Double = 0.0,
    ): Px {
        val north = (p.lat - camera.centre.lat) * perLat
        val east = (p.lon - camera.centre.lon) * perLat * Math.cos(Math.toRadians(camera.centre.lat))
        val turn = Math.toRadians(rotation)
        val right = east * Math.cos(turn) - north * Math.sin(turn)
        val up = east * Math.sin(turn) + north * Math.cos(turn)
        return Px((focus.x + right / camera.gsd).toFloat(), (focus.y - up / camera.gsd).toFloat())
    }

    private fun assertAt(
        expected: Px,
        actual: Px,
    ) {
        assertEquals(expected.x, actual.x, 2f)
        assertEquals(expected.y, actual.y, 2f)
    }

    private fun inside(
        p: Px,
        a: MapArea,
    ) = p.x >= a.left && p.x <= a.right && p.y >= a.top && p.y <= a.bottom

    // A phone upright, 1080 by 2000 pixels, its focus in the middle; and on its side, 2340 by 855.
    private val upright = MapArea(0f, 0f, 1080f, 2000f)
    private val middle = Px(540f, 1000f)
    private val turned = MapArea(0f, 0f, 2340f, 855f)
    private val turnedMiddle = Px(1170f, 427.5f)

    @Test
    fun `a point is flown to with its surroundings`() {
        val camera = MapFit.camera(listOf(at(1_000.0)), upright, null, middle, 0.0)!!
        assertEquals(MapFit.MIN_SPAN_M / 1080, camera.gsd, 1e-6)
        assertAt(middle, landed(camera, at(1_000.0), middle))
    }

    @Test
    fun `upright a point lands in the middle of the map above the card`() {
        val card = MapArea(0f, 1400f, 1080f, 2000f)
        val camera = MapFit.camera(listOf(at(1_000.0)), upright, card, middle, 0.0)!!
        assertAt(Px(540f, 700f), landed(camera, at(1_000.0), middle))
        assertEquals(MapFit.MIN_SPAN_M / 1080, camera.gsd, 1e-6)
    }

    @Test
    fun `on its side a point lands beside the card, on its right first`() {
        val card = MapArea(610f, 270f, 1730f, 650f)
        val camera = MapFit.camera(listOf(at(1_000.0)), turned, card, turnedMiddle, 0.0)!!
        assertAt(Px(2035f, 427.5f), landed(camera, at(1_000.0), turnedMiddle))
        assertEquals(MapFit.MIN_SPAN_M / 610, camera.gsd, 1e-6)
    }

    @Test
    fun `on its side a long line goes where it shows largest, above the card`() {
        val card = MapArea(610f, 300f, 1730f, 855f)
        val line = listOf(at(0.0, -10_000.0), at(500.0, 0.0), at(0.0, 10_000.0))
        val camera = MapFit.camera(line, turned, card, turnedMiddle, 0.0)!!
        val above = MapArea(0f, 0f, 2340f, 300f)
        for (p in line) assertTrue(inside(landed(camera, p, turnedMiddle), above), "$p")
        assertEquals(20_000.0 / MapFit.ROOM / 2340, camera.gsd, 1e-6)
    }

    @Test
    fun `a large area is shown whole with room, clear of the card`() {
        val card = MapArea(0f, 1400f, 1080f, 2000f)
        val area = listOf(at(0.0), at(0.0, 10_000.0), at(3_000.0, 10_000.0), at(3_000.0))
        val camera = MapFit.camera(area, upright, card, middle, 0.0)!!
        assertEquals(10_000.0 / MapFit.ROOM / 1080, camera.gsd, 1e-6)
        val room = MapArea(0f, 0f, 1080f, 1400f)
        for (p in area) assertTrue(inside(landed(camera, p, middle), room), "$p")
        assertAt(Px(540f, 700f), landed(camera, at(1_500.0, 5_000.0), middle))
    }

    @Test
    fun `a turned map keeps the point clear of the card`() {
        val card = MapArea(0f, 1400f, 1080f, 2000f)
        val camera = MapFit.camera(listOf(at(1_000.0)), upright, card, middle, 90.0)!!
        assertAt(Px(540f, 700f), landed(camera, at(1_000.0), middle, 90.0))
        assertTrue(camera.centre.lon < at(1_000.0).lon) // the screen's bottom faces west
    }

    @Test
    fun `a focus off the middle is kept`() {
        val focus = Px(700f, 900f)
        val camera = MapFit.camera(listOf(at(1_000.0)), upright, null, focus, 0.0)!!
        assertAt(middle, landed(camera, at(1_000.0), focus))
    }

    @Test
    fun `a card off the map leaves it whole, and one over all of it the map whole too`() {
        val off = MapArea(0f, 2100f, 1080f, 2600f)
        assertEquals(MapFit.camera(listOf(me), upright, null, middle, 0.0), MapFit.camera(listOf(me), upright, off, middle, 0.0))
        val all = MapArea(-10f, -10f, 1090f, 2010f)
        assertAt(middle, landed(MapFit.camera(listOf(me), upright, all, middle, 0.0)!!, me, middle))
    }

    @Test
    fun `only valid points are flown to`() {
        assertNull(MapFit.camera(emptyList(), upright, null, middle, 0.0))
        assertNull(MapFit.camera(listOf(Point(Double.NaN, 1.0)), upright, null, middle, 0.0))
        assertNull(MapFit.camera(listOf(me), MapArea(0f, 0f, 0f, 0f), null, middle, 0.0))
        assertEquals(
            MapFit.camera(listOf(me), upright, null, middle, 0.0),
            MapFit.camera(listOf(Point(200.0, 0.0), me), upright, null, middle, 0.0),
        )
    }

    @Test
    fun `a view near a pole stays on the globe`() {
        val camera = MapFit.camera(listOf(Point(89.999, 0.0)), upright, MapArea(0f, 0f, 1080f, 1900f), middle, 0.0)!!
        assertTrue(camera.centre.lat <= 90.0)
    }

    // Upright, ATAK's toolbar and side buttons off the map, the card's top where its last layout put it, and a marker's
    // margin; the room above the card.
    private val open = MapArea(135f, 202f, 945f, 1977f)
    private val card = MapArea(30f, 950f, 1050f, 1977f)
    private val clear = 112f
    private val above = MapArea(open.left, open.top, open.right, card.top)

    // How far [p] is inside [a], at its nearest edge.
    private fun depth(
        p: Px,
        a: MapArea,
    ) = minOf(p.x - a.left, a.right - p.x, p.y - a.top, a.bottom - p.y)

    @Test
    fun `an alert's item and I stay a marker's margin clear of the card and the edges, zoomed out no further`() {
        // A banner's enemy 800 m north-east of me, and a tall area by me: each marker at least the margin inside the
        // room, the nearest just that, and the area's outline inside it.
        val near = listOf(at(566.0, 566.0))
        val tall = listOf(at(0.0, 300.0), at(3_000.0, 300.0), at(3_000.0, 900.0))
        for (rotation in listOf(0.0, 90.0, 225.0)) {
            for (item in listOf(near, tall)) {
                val points = MapFit.withMe(item, me)
                val marks = MapFit.marks(item, me)
                val camera = MapFit.camera(points, open, card, middle, rotation, clear, marks)!!
                for (p in points) assertTrue(inside(landed(camera, p, middle, rotation), above), "$p at $rotation")
                val depths = marks.map { depth(landed(camera, it, middle, rotation), above) }
                assertTrue(depths.all { it >= clear - 2f }, "$depths at $rotation")
                if (camera != MapFit.camera(points, open, card, middle, rotation)) assertEquals(clear, depths.min(), 2f, "at $rotation")
            }
        }
    }

    @Test
    fun `a marker the fit already keeps clear of the edges is not zoomed out`() {
        val points = MapFit.withMe(listOf(at(566.0, 566.0)), me)
        val marks = MapFit.marks(listOf(at(566.0, 566.0)), me)
        val bare = MapFit.camera(points, open, card, middle, 0.0)!!
        assertEquals(bare, MapFit.camera(points, open, card, middle, 0.0, 10f, marks))
        assertTrue(bare.gsd < MapFit.camera(points, open, card, middle, 0.0, clear, marks)!!.gsd)
        val tiny = MapArea(0f, 0f, 100f, 100f)
        assertEquals(MapFit.camera(points, tiny, null, Px(50f, 50f), 0.0), MapFit.camera(points, tiny, null, Px(50f, 50f), 0.0, 60f, marks))
    }

    @Test
    fun `a lone point, a line and an area fly as large as without a margin`() {
        val point = listOf(at(1_000.0))
        val line = listOf(at(0.0, -10_000.0), at(500.0, 0.0), at(0.0, 10_000.0))
        val area = listOf(at(0.0), at(0.0, 10_000.0), at(3_000.0, 10_000.0), at(3_000.0))
        val turnedCard = MapArea(610f, 270f, 1730f, 650f)
        for (item in listOf(point, line, area)) {
            val marks = MapFit.marks(item, null)
            for (rotation in listOf(0.0, 90.0)) {
                assertEquals(
                    MapFit.camera(item, open, card, middle, rotation),
                    MapFit.camera(item, open, card, middle, rotation, clear, marks),
                )
                assertEquals(
                    MapFit.camera(item, turned, turnedCard, turnedMiddle, rotation),
                    MapFit.camera(item, turned, turnedCard, turnedMiddle, rotation, clear, marks),
                )
            }
        }
    }

    @Test
    fun `a lone point and I are markers, a line's or an area's outline never`() {
        val point = at(1_000.0)
        val area = listOf(at(0.0, 300.0), at(3_000.0, 300.0), at(3_000.0, 900.0))
        assertEquals(listOf(point), MapFit.marks(listOf(point), null))
        assertEquals(listOf(point, me), MapFit.marks(listOf(point), me))
        assertEquals(listOf(me), MapFit.marks(area, me))
        assertEquals(emptyList(), MapFit.marks(area, null))
        assertEquals(listOf(point), MapFit.marks(listOf(point, Point(Double.NaN, 0.0)), Point(Double.NaN, 0.0)))
        assertEquals(listOf(at(6_000.0)), MapFit.marks(listOf(at(6_000.0)), me), "I am too far to be kept in view")
        assertEquals(emptyList(), MapFit.marks(emptyList(), me))
    }

    @Test
    fun `an alert's item keeps me in view only when I am near`() {
        val near = listOf(at(4_000.0))
        assertEquals(near + me, MapFit.withMe(near, me))
        val far = listOf(at(6_000.0))
        assertEquals(far, MapFit.withMe(far, me))
        assertEquals(near, MapFit.withMe(near, null))
        assertEquals(near, MapFit.withMe(near, Point(Double.NaN, 0.0)))
        assertEquals(emptyList(), MapFit.withMe(emptyList(), me))
        val line = listOf(at(8_000.0, -1_000.0), at(4_500.0, 0.0), at(8_000.0, 1_000.0))
        assertEquals(line + me, MapFit.withMe(line, me))
    }
}
