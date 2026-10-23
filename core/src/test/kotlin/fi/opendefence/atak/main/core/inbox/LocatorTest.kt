package fi.opendefence.atak.main.core.inbox

import java.util.Locale
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocatorTest {
    private val me = Point(60.17, 24.94)
    private val perLat = 111_320.0

    // The point [north] and [east] metres from [me].
    private fun at(
        north: Double,
        east: Double = 0.0,
    ) = Point(me.lat + north / perLat, me.lon + east / (perLat * Math.cos(Math.toRadians(me.lat))))

    // A 200 by 100 pixel locator with a 10 pixel margin: the outer ring 40 pixels out.
    private fun locate(
        shape: Shape,
        from: Point? = me,
    ) = Locator.of(shape, from, 200f, 100f, 10f)!!

    private fun out(
        l: Locator,
        p: Px,
    ) = hypot((p.x - l.centre.x).toDouble(), (p.y - l.centre.y).toDouble())

    @Test
    fun `rings are the tightest round distances past the item`() {
        assertEquals(1_000.0 to 2, Locator.rings(1_400.0)) // 2 km out; 500 m four times reaches as far
        assertEquals(200.0 to 2, Locator.rings(300.0))
        assertEquals(500.0 to 3, Locator.rings(1_200.0))
        assertEquals(10.0 to 2, Locator.rings(0.0))
        assertEquals(5_000_000.0 to 4, Locator.rings(30_000_000.0))
    }

    @Test
    fun `a point lies at its true bearing and distance, north up`() {
        val l = locate(Shape(listOf(at(1_000.0, 1_000.0))))
        assertTrue(l.fromMe)
        assertEquals(Px(100f, 50f), l.centre)
        assertEquals(listOf(Ring(20f, 1_000.0), Ring(40f, 2_000.0)), l.rings)
        val p = l.points.single()
        assertEquals(p, l.anchor)
        assertTrue(p.x > l.centre.x && p.y < l.centre.y) // north-east: right and up
        assertEquals(hypot(1_000.0, 1_000.0) / 2_000.0 * 40.0, out(l, p), 0.5)
        assertFalse(l.closed)
    }

    @Test
    fun `every point of a shape lies inside the outer ring`() {
        val area = Shape(listOf(at(-3_000.0, 1_000.0), at(-3_000.0, 4_000.0), at(500.0, 4_000.0)), closed = true)
        val l = locate(area)
        assertTrue(l.closed)
        assertEquals(3, l.points.size)
        val outer =
            l.rings
                .last()
                .radius
                .toDouble()
        assertTrue(l.points.all { out(l, it) < outer })
        assertTrue(l.anchor.x > l.centre.x && l.anchor.y > l.centre.y) // its middle is south-east
    }

    @Test
    fun `without a fix a shape is about its middle`() {
        val line = Shape(listOf(at(1_000.0, -1_000.0), at(1_000.0, 1_000.0)))
        val l = locate(line, null)
        assertFalse(l.fromMe)
        assertEquals(l.centre, l.anchor)
        assertEquals(listOf(500.0, 1_000.0, 1_500.0), l.rings.map { it.metres })
        assertTrue(Locator.shows(line, null))
    }

    @Test
    fun `a lone point without a fix, or on me, has no locator`() {
        val point = Shape(listOf(at(1_000.0)))
        assertFalse(Locator.shows(point, null))
        assertNull(Locator.of(point, null, 200f, 100f, 10f))
        assertNull(Locator.of(point, Point(Double.NaN, 0.0), 200f, 100f, 10f))
        assertFalse(Locator.shows(Shape(listOf(me)), me))
        assertNull(Locator.of(Shape(listOf(me)), me, 200f, 100f, 10f))
        assertTrue(Locator.shows(point, me))
        assertFalse(Locator.shows(Shape(emptyList()), me))
    }

    @Test
    fun `a box too small still has a ring`() {
        val l = Locator.of(Shape(listOf(at(10.0))), me, 10f, 10f, 20f)!!
        assertEquals(1f, l.rings.last().radius)
    }

    @Test
    fun `a shape that is not valid has no locator`() {
        assertNull(Locator.of(Shape(emptyList()), me, 100f, 100f, 0f))
    }

    // The details' square upright, 120 dp at 2.8 pixels a dp: its north mark at the top left, my dot's halo, 13 dp,
    // and labels like '1.5 km', 117 pixels wide and 45 high with their backs.
    private val square = 337f
    private val north = PxBox(22f, 22f, 56f, 98f)
    private val halo = 45f
    private val symbol = 37f

    private fun square(
        shape: Shape,
        from: Point? = me,
        width: Float = square,
        item: Float = symbol,
    ): Pair<Locator, List<RingLabel>> {
        val l = Locator.of(shape, from, width, square, 22f)!!
        return l to l.labels(l.rings.map { 117f }, 45f, north, halo, item, 8f)
    }

    // A point [metres] from me at [bearing] degrees, east of north.
    private fun bearing(
        bearing: Int,
        metres: Double,
    ): Shape {
        val rad = Math.toRadians(bearing.toDouble())
        return Shape(listOf(at(metres * Math.cos(rad), metres * Math.sin(rad))))
    }

    @Test
    fun `ring labels never cover the north mark or my dot, whatever the item's bearing`() {
        for (metres in listOf(300.0, 1_100.0, 4_000.0)) {
            for (b in 0 until 360 step 5) {
                val (l, labels) = square(bearing(b, metres))
                val at = "$b° $metres m"
                assertEquals(l.rings.lastIndex, labels.first().ring, at) // the outer ring's always
                assertTrue(labels.none { it.box.meets(north) }, at)
                assertTrue(labels.none { it.box.meets(l.centre, halo) }, at)
                assertTrue(labels.all { it.box.left >= 0f && it.box.top >= 0f && it.box.right <= square && it.box.bottom <= square }, at)
                assertTrue(labels.zipWithNext().none { (a, c) -> a.box.meets(c.box, 8f) }, at)
            }
        }
    }

    @Test
    fun `ring labels go away from the item, and aside where the north mark is there`() {
        val (_, ne) = square(bearing(45, 1_100.0)) // the item north-east: labels south-west
        assertTrue(ne.all { it.box.left < square / 2 && it.box.top > square / 2 })
        val (_, se) = square(bearing(135, 1_100.0)) // south-east: north-west is the north mark's, so aside
        assertTrue(se.none { it.box.right < square / 2 && it.box.bottom < square / 2 })
        val (_, wide) = square(bearing(135, 1_100.0), width = 2.5f * square) // on its side north-west is clear
        assertTrue(wide.all { it.box.right < 1.25f * square && it.box.bottom < square / 2 })
    }

    @Test
    fun `ring labels keep clear of the item's symbol, and of no dot without a fix`() {
        val (l, labels) = square(bearing(135, 1_100.0))
        val item = PxBox(l.anchor.x - symbol, l.anchor.y - symbol, l.anchor.x + symbol, l.anchor.y + symbol)
        assertTrue(labels.none { it.box.meets(item) })
        val line = Shape(listOf(at(1_000.0, -1_000.0), at(1_000.0, 1_000.0)))
        val (free, around) = square(line, null, item = 0f) // a shape big enough to see has no symbol
        assertFalse(free.fromMe)
        assertTrue(around.size > 1) // the inner rings' labels too: no dot of mine to keep clear of
    }

    @Test
    fun `a box too small for any label labels none`() {
        val l = Locator.of(Shape(listOf(at(1_000.0))), me, 60f, 60f, 5f)!!
        assertTrue(l.labels(l.rings.map { 117f }, 45f, north, halo, symbol, 8f).isEmpty())
    }

    @Test
    fun `boxes meet where they overlap or come too close`() {
        val a = PxBox(0f, 0f, 10f, 10f)
        assertTrue(a.meets(PxBox(5f, 5f, 15f, 15f)))
        assertFalse(a.meets(PxBox(12f, 0f, 20f, 10f)))
        assertTrue(a.meets(PxBox(12f, 0f, 20f, 10f), 3f))
        assertTrue(a.meets(Px(12f, 5f), 3f))
        assertFalse(a.meets(Px(14f, 14f), 5f))
    }

    @Test
    fun `ring labels are round`() {
        assertEquals("50 m", Locator.label(50.0, Locale.ENGLISH))
        assertEquals("500 m", Locator.label(500.0, Locale.ENGLISH))
        assertEquals("1 km", Locator.label(1_000.0, Locale.ENGLISH))
        assertEquals("1.5 km", Locator.label(1_500.0, Locale.ENGLISH))
        assertEquals("1,5 km", Locator.label(1_500.0, Locale.forLanguageTag("fi")))
        assertEquals("15 km", Locator.label(15_000.0, Locale.ENGLISH))
    }
}
