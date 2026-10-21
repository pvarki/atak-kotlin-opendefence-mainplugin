package fi.opendefence.atak.main.core.fire

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ArrowTest {
    private val line = listOf(Xy(0.0, 0.0), Xy(0.0, 100.0), Xy(0.0, 200.0))

    @Test
    fun `an arrow ends in barbs back from its tip`() {
        val drawn = arrow(line)
        assertEquals(line, drawn.take(3))
        assertEquals(line.last(), drawn[4])
        val barbs = listOf(drawn[3], drawn[5])
        assertTrue(barbs.all { it.y < 200.0 && it.distanceTo(line.last()) in 39.9..40.1 }, "$barbs")
        assertTrue(barbs[0].x * barbs[1].x < 0, "one each side")
    }

    @Test
    fun `an axis is its centreline from the tip, its width the back of its arrowhead`() {
        assertEquals(line.reversed(), axis(line))
        val back = axisBack(line)
        assertEquals(185.0, back.y, 0.01, "back from the tip by half of 30 m, the narrowest")
        assertEquals(-15.0, back.x, 0.01, "out from the shaft by as much, on its left")
    }

    @Test
    fun `a corner doubled onto the tip does not turn the head`() {
        val tapped = listOf(Xy(0.0, 0.0), Xy(200.0, 0.0), Xy(201.0, 1.0)) // drawn east, its end tapped again
        val arrowed = arrow(tapped)
        val barbs = listOf(arrowed[3], arrowed[5])
        assertTrue(barbs.all { it.x < 201.0 }, "back from the tip: $barbs")
        assertTrue((barbs[0].y - 1.0) * (barbs[1].y - 1.0) < 0, "one each side")
        assertEquals(listOf(Xy(201.0, 1.0), Xy(0.0, 0.0)), axis(tapped), "ATAK points the head along the first two")
        val back = axisBack(listOf(Xy(0.0, 0.0), Xy(200.0, 0.0), Xy(200.0, 0.0)))
        assertEquals(185.0, back.x, 0.01, "back along the shaft")
        assertEquals(15.0, back.y, 0.01, "on its left")
    }

    @Test
    fun `a support by fire points its arrows ahead from the position's ends`() {
        val drawn = supportByFire(listOf(Xy(100.0, 0.0), Xy(-100.0, 0.0)), facing = 0.0) // drawn east to west, facing north
        assertEquals(listOf(Xy(-100.0, 0.0), Xy(100.0, 0.0)), drawn.takeLast(2).reversed(), "left end, then right, from the west")
        assertEquals(120.0, drawn[0].y, 0.01)
        assertEquals(-100.0, drawn[0].x, 0.01)
        assertEquals(100.0, drawn[1].x, 0.01)
    }
}
