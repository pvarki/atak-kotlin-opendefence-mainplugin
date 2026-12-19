package fi.opendefence.atak.main.core.inbox

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StripeTest {
    private val width = 12f // a 4 dp stripe on a row with 12 dp corners, at 3 px to the dp
    private val radius = 36f
    private val height = 216f

    private fun steps(
        w: Float = width,
        r: Float = radius,
        h: Float = height,
    ) = Stripe.outline(w, r, h)

    // The point of the cubic from [a] through [b] and [c] to [d] at [t].
    private fun cubic(
        a: Pair<Float, Float>,
        curve: StripeStep.Curve,
        t: Float,
    ): Pair<Float, Float> {
        val u = 1 - t

        fun at(
            p0: Float,
            p1: Float,
            p2: Float,
            p3: Float,
        ) = u * u * u * p0 + 3 * u * u * t * p1 + 3 * u * t * t * p2 + t * t * t * p3
        return at(a.first, curve.x1, curve.x2, curve.x) to at(a.second, curve.y1, curve.y2, curve.y)
    }

    @Test
    fun `the stripe is cut by a line one width from the edge and ends in the two corners' arcs`() {
        val out = steps()
        val move = out[0] as StripeStep.Move
        val top = out[1] as StripeStep.Curve
        val bottom = out[3] as StripeStep.Curve
        assertEquals(5, out.size)
        assertEquals(width, move.x)
        assertEquals(36f * (1f - 0.745356f), move.y, 0.01f) // the cut meets the circle at sqrt(1 - (2/3)^2) of its radius
        assertEquals(StripeStep.Line(0f, height - radius), out[2])
        assertEquals(0f, top.x)
        assertEquals(radius, top.y)
        assertEquals(width, bottom.x)
        assertEquals(height - move.y, bottom.y, 0.001f)
        assertEquals(StripeStep.Close, out[4])
    }

    @Test
    fun `each arc lies on its corner's circle`() {
        val out = steps()
        val move = out[0] as StripeStep.Move
        val top = out[1] as StripeStep.Curve
        val bottom = out[3] as StripeStep.Curve
        for (i in 0..10) {
            val t = i / 10f
            val up = cubic(move.x to move.y, top, t)
            assertEquals(radius, hypot(up.first - radius, up.second - radius), 0.1f, "top at $t")
            val down = cubic(0f to height - radius, bottom, t)
            assertEquals(radius, hypot(down.first - radius, down.second - (height - radius)), 0.1f, "bottom at $t")
        }
    }

    @Test
    fun `no point of the stripe lies right of the cut, and it is the same at the top and the bottom`() {
        val out = steps()
        val top = out[1] as StripeStep.Curve
        val bottom = out[3] as StripeStep.Curve
        assertTrue(listOf(top.x1, top.x2, top.x, bottom.x1, bottom.x2, bottom.x).all { it in 0f..width }, "$top $bottom")
        assertEquals(top.x1, bottom.x2, 0.001f)
        assertEquals(top.y1, height - bottom.y2, 0.001f)
        assertEquals(top.y2, height - bottom.y1, 0.001f)
    }

    @Test
    fun `a stripe as wide as the radius meets the top of the corner, one of no width is a line`() {
        val full = steps(w = radius)
        assertEquals(0f, (full[0] as StripeStep.Move).y, 0.001f)
        assertEquals(radius, (full[0] as StripeStep.Move).x)
        val none = steps(w = 0f)
        assertEquals(StripeStep.Move(0f, radius), none[0])
        assertTrue(abs((none[1] as StripeStep.Curve).y1 - radius) < 0.001f)
    }

    @Test
    fun `a stripe wider than the radius is cut to it, and the radius to half the height`() {
        assertEquals(steps(w = radius), steps(w = radius * 3))
        val squat = steps(r = 100f, h = 40f)
        assertEquals(StripeStep.Line(0f, 20f), squat[2], "the radius is cut to 20")
    }

    @Test
    fun `a row with no radius has a plain stripe`() {
        assertEquals(
            listOf(
                StripeStep.Move(0f, 0f),
                StripeStep.Line(width, 0f),
                StripeStep.Line(width, height),
                StripeStep.Line(0f, height),
                StripeStep.Close,
            ),
            steps(r = 0f),
        )
    }
}
