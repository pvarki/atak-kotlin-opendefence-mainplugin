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
    fun `without a fix the item is at the centre`() {
        val l = locate(Shape(listOf(at(1_000.0))), null)
        assertFalse(l.fromMe)
        assertEquals(l.centre, l.points.single())
        assertEquals(listOf(10.0, 20.0), l.rings.map { it.metres })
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
