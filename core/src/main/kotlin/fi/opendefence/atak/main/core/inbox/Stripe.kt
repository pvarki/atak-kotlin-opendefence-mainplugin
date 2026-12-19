package fi.opendefence.atak.main.core.inbox

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** One step of the stripe's outline, in the row's own pixels from its top left corner, as a path draws it. */
sealed interface StripeStep {
    data class Move(
        val x: Float,
        val y: Float,
    ) : StripeStep

    data class Line(
        val x: Float,
        val y: Float,
    ) : StripeStep

    /** A cubic curve through two control points to ([x], [y]). */
    data class Curve(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val x: Float,
        val y: Float,
    ) : StripeStep

    data object Close : StripeStep
}

/**
 * The stripe on the left edge of a row with a tone: the part of the row's rounded shape that lies within [width] of its left
 * edge. A vertical line that far from the edge cuts each corner's circle, and the stripe follows the two arcs from there to
 * the sides, so it never reaches outside the row's rounded corners. The arcs are drawn as the cubic curves that fit a circle's
 * arc, with the control length 4/3 times the tangent of a quarter of the arc.
 */
object Stripe {
    private const val CUBIC = 4.0 / 3.0
    private const val QUARTER = 4.0

    /**
     * The outline of the stripe of a row [height] px high with corners of [radius] px, [width] px wide, as steps from the top
     * of the cut down the corner's arc, along the side, and up the other corner's arc, closed by the cut. The radius is cut to
     * half the height, and the width to the radius. A row with no radius has a plain stripe.
     */
    fun outline(
        width: Float,
        radius: Float,
        height: Float,
    ): List<StripeStep> {
        val r = minOf(radius, height / 2)
        if (r <= 0f) return rectangle(width, height)
        val w = width.coerceIn(0f, r)
        // The cut meets the corner's circle, which is centred at (r, r), at angle a from the side: cos a = 1 - w/r.
        val c = 1.0 - w.toDouble() / r
        val s = sqrt(1.0 - c * c)
        val angle = atan2(s, c)
        val k = CUBIC * sin(angle / QUARTER) / cos(angle / QUARTER) * r
        val cutX = w
        val cutY = (r * (1.0 - s)).toFloat()
        val bend = k.toFloat()
        val sideways = s.toFloat() // the sine and the cosine of the arc's angle, as floats
        val downwards = c.toFloat()
        return listOf(
            StripeStep.Move(cutX, cutY),
            // Along the tangent at the cut, then up the side's tangent to the side's end of the arc.
            StripeStep.Curve(cutX - bend * sideways, cutY + bend * downwards, 0f, r - bend, 0f, r),
            StripeStep.Line(0f, height - r),
            StripeStep.Curve(0f, height - r + bend, cutX - bend * sideways, height - cutY - bend * downwards, cutX, height - cutY),
            StripeStep.Close,
        )
    }

    private fun rectangle(
        width: Float,
        height: Float,
    ): List<StripeStep> =
        listOf(
            StripeStep.Move(0f, 0f),
            StripeStep.Line(width, 0f),
            StripeStep.Line(width, height),
            StripeStep.Line(0f, height),
            StripeStep.Close,
        )
}
