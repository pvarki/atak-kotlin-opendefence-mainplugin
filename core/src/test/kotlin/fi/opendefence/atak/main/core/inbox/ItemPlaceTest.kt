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
        assertEquals(Compass.N, w.compass)
    }

    @Test
    fun `without a fix only the centre is known`() {
        val w = Whereabouts.of(Shape(listOf(at(1_000.0))), null)!!
        assertEquals(at(1_000.0), w.centre)
        assertNull(w.metres)
        assertNull(w.compass)
        assertNull(Whereabouts.of(Shape(listOf(at(1_000.0))), Point(Double.NaN, 0.0))!!.metres)
    }

    @Test
    fun `inside an area there is no direction`() {
        val area = Shape(listOf(at(-500.0, -500.0), at(-500.0, 500.0), at(500.0, 500.0), at(500.0, -500.0)), closed = true)
        val w = Whereabouts.of(area, me)!!
        assertEquals(0.0, w.metres)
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

    // A phone upright, 1080 by 1004 px of map at 2.8125 px a dp: ATAK's toolbar and side buttons off it, and the marker
    // popup low on the screen, opened by a plugin at a point and its error circle. The room is the map above the popup,
    // 810 by 243 px (288 by 87 dp), whose middle is where the point goes; the focus is the map's own middle.
    private val shown = MapArea(135f, 203f, 945f, 981f)
    private val low = MapArea(34f, 446f, 1046f, 2124f)
    private val shownRoom = MapArea(135f, 203f, 945f, 446f)
    private val shownFocus = Px(540f, 502f)
    private val roomHeight = 243.0
    private val spot = at(1_000.0, 300.0)

    private fun markOpen(
        ce: Int?,
        rotation: Double = 0.0,
    ) = MapFit.markOpen(spot, ce, shown, low, shownFocus, rotation)!!

    @Test
    fun `a mark open's ring fills the map above a low popup`() {
        val camera = markOpen(61)
        assertAt(Px(540f, 324.5f), landed(camera, spot, shownFocus))
        assertEquals(MapFit.RING_SPAN_M / roomHeight, camera.gsd, 1e-6)
        val ring = MapFit.ring(spot, 61.0).map { landed(camera, it, shownFocus) }
        for (p in ring) assertTrue(inside(p, shownRoom), "$p")
        // The circle's radius is at least 0.4 of the room's height.
        assertTrue(61.0 / camera.gsd >= 0.4 * roomHeight)
    }

    @Test
    fun `a small error radius keeps the least span`() {
        for (ce in listOf(0, 5)) {
            val camera = markOpen(ce)
            assertEquals(MapFit.RING_SPAN_M / roomHeight, camera.gsd, 1e-6, "ce $ce")
            assertAt(Px(540f, 324.5f), landed(camera, spot, shownFocus))
        }
    }

    @Test
    fun `a large error radius is shown whole`() {
        val camera = markOpen(100)
        assertEquals(200.0 / MapFit.ROOM / roomHeight, camera.gsd, 1e-6)
        for (p in MapFit.ring(spot, 100.0)) assertTrue(inside(landed(camera, p, shownFocus), shownRoom), "$p")
    }

    @Test
    fun `without an error radius the point flies with its surroundings above the popup`() {
        val camera = markOpen(null)
        assertEquals(MapFit.MIN_SPAN_M / roomHeight, camera.gsd, 1e-6)
        assertAt(Px(540f, 324.5f), landed(camera, spot, shownFocus))
    }

    @Test
    fun `a turned map keeps the ring above the popup`() {
        val camera = markOpen(61, rotation = 30.0)
        assertAt(Px(540f, 324.5f), landed(camera, spot, shownFocus, 30.0))
        for (p in MapFit.ring(spot, 61.0)) assertTrue(inside(landed(camera, p, shownFocus, 30.0), shownRoom), "$p")
    }

    @Test
    fun `a map turned any way fits the whole circle above the popup`() {
        // The circle itself, not its four compass points: its top and bottom, left and right, in the room.
        for (rotation in listOf(0.0, 30.0, 45.0, 58.0, 90.0, 135.0, 200.0, 315.0)) {
            for (ce in listOf(61, 100, 300)) {
                val camera = markOpen(ce, rotation)
                val centre = landed(camera, spot, shownFocus, rotation)
                val radius = ce / camera.gsd
                val why = "ce $ce at $rotation"
                assertTrue(centre.y - radius >= shownRoom.top - 0.5 && centre.y + radius <= shownRoom.bottom + 0.5, why)
                assertTrue(centre.x - radius >= shownRoom.left - 0.5 && centre.x + radius <= shownRoom.right + 0.5, why)
            }
        }
    }

    @Test
    fun `a ring turned with the map lies up, right, down and left on the screen`() {
        val flat = MapCamera(me, 1.0)
        val origin = Px(0f, 0f)
        for (rotation in listOf(0.0, 45.0, 120.0, 310.0)) {
            val ring = MapFit.ring(me, 61.0, rotation).map { landed(flat, it, origin, rotation) }
            assertAt(Px(0f, -61f), ring[0])
            assertAt(Px(61f, 0f), ring[1])
            assertAt(Px(0f, 61f), ring[2])
            assertAt(Px(-61f, 0f), ring[3])
        }
    }

    @Test
    fun `a room under 80 dp still shows the point and its circle`() {
        // Three-button navigation: the popup's top at 380 px leaves 177 px (63 dp) of map above it. The point is at the
        // room's middle, so no marker margin applies, and the 61 m circle is drawn 72 px (25 dp) in radius.
        val short = MapArea(34f, 380f, 1046f, 2124f)
        val room = MapArea(135f, 203f, 945f, 380f)
        val camera = MapFit.markOpen(spot, 61, shown, short, shownFocus, 0.0)!!
        assertEquals(MapFit.RING_SPAN_M / 177.0, camera.gsd, 1e-6)
        assertAt(Px(540f, 291.5f), landed(camera, spot, shownFocus))
        for (p in MapFit.ring(spot, 61.0)) assertTrue(inside(landed(camera, p, shownFocus), room), "$p")
        assertEquals(72.0, 61.0 / camera.gsd, 0.5)
    }

    @Test
    fun `a ring lies its radius away on four sides`() {
        val ring = MapFit.ring(me, 61.0)
        // North, east, south and west, in the plane's own metres.
        val north = ring.map { (it.lat - me.lat) * perLat }
        val east = ring.map { (it.lon - me.lon) * perLat * Math.cos(Math.toRadians(me.lat)) }
        assertEquals(listOf(61.0, 0.0, -61.0, 0.0), north.map { Math.round(it * 100) / 100.0 })
        assertEquals(listOf(0.0, 61.0, 0.0, -61.0), east.map { Math.round(it * 100) / 100.0 })
        for (i in ring.indices) assertEquals(61.0, Math.hypot(north[i], east[i]), 0.01)
        // The sphere the great-circle distance measures is a little smaller than the plane.
        for (p in ring) assertEquals(61.0, metres(me, p), 0.2)
    }

    @Test
    fun `a popup over the whole map leaves the map alone`() {
        // A phone on its side, 2340 by 1080 px: the wide popup, 800 dp, leaves no room above, beside or below it, so the
        // map is not moved to a point the popup covers. This pins the known landscape limit.
        val side = MapArea(135f, 203f, 2205f, 1058f)
        val wide = MapArea(45f, 0f, 2295f, 1080f)
        val focus = Px(1170f, 540f)
        assertNull(MapFit.markOpen(spot, 61, side, wide, focus, 0.0))
        assertNull(MapFit.markOpen(spot, null, side, wide, focus, 0.0))
    }

    @Test
    fun `a sliver of map above a popup is no room`() {
        // The popup's top 8 px under the map's top: ce 61 would be fitted into an 8 px strip, 18.75 m a pixel, and the
        // map zoomed out a hundred times for it. A room under the least is left alone, one of exactly the least is used.
        val sliver = MapArea(34f, 211f, 1046f, 2124f)
        assertEquals(MapFit.RING_SPAN_M / 8.0, MapFit.markOpen(spot, 61, shown, sliver, shownFocus, 0.0)!!.gsd, 1e-6, "no least")
        assertNull(MapFit.markOpen(spot, 61, shown, sliver, shownFocus, 0.0, least = 90f))
        assertNull(MapFit.markOpen(spot, null, shown, sliver, shownFocus, 0.0, least = 90f))
        val exact = MapArea(34f, 293f, 1046f, 2124f) // 90 px of room
        assertEquals(MapFit.RING_SPAN_M / 90.0, MapFit.markOpen(spot, 61, shown, exact, shownFocus, 0.0, least = 90f)!!.gsd, 1e-6)
        assertNull(MapFit.markOpen(spot, 61, shown, MapArea(34f, 292f, 1046f, 2124f), shownFocus, 0.0, least = 90f))
    }

    @Test
    fun `a band left beside or below a popup that is not the whole map is no room`() {
        // A popup on a phone's side a little shorter than the map's open part leaves a band under it, 18 px tall.
        val side = MapArea(135f, 203f, 2205f, 1058f)
        val popup = MapArea(45f, 0f, 2295f, 1040f)
        val focus = Px(1170f, 540f)
        assertNull(MapFit.markOpen(spot, 61, side, popup, focus, 0.0, least = 90f))
        assertEquals(MapFit.RING_SPAN_M / 18.0, MapFit.markOpen(spot, 61, side, popup, focus, 0.0)!!.gsd, 1e-6, "no least")
        // The same beside it: 20 px of map right of a card that covers the rest, over the map's whole height.
        val tall = MapArea(135f, 203f, 925f, 981f)
        assertNull(MapFit.markOpen(spot, 61, shown, tall, shownFocus, 0.0, least = 90f))
    }

    @Test
    fun `a room that is big enough is used whatever the least`() {
        assertEquals(markOpen(61), MapFit.markOpen(spot, 61, shown, low, shownFocus, 0.0, least = 90f))
        assertEquals(markOpen(null), MapFit.markOpen(spot, null, shown, low, shownFocus, 0.0, least = 90f))
    }

    @Test
    fun `a popup off the map leaves the whole map to the point`() {
        val camera = MapFit.markOpen(spot, 61, shown, null, shownFocus, 0.0)!!
        assertEquals(MapFit.RING_SPAN_M / shown.height, camera.gsd, 1e-6)
        assertAt(Px(540f, 592f), landed(camera, spot, shownFocus))
    }
}
