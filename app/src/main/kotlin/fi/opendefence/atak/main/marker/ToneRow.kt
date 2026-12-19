package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.widget.LinearLayout
import fi.opendefence.atak.main.core.inbox.Stripe
import fi.opendefence.atak.main.core.inbox.StripeStep
import fi.opendefence.atak.main.core.inbox.Tone
import fi.opendefence.atak.main.core.inbox.ToneColours

/**
 * An item row that draws the stripe of its [tone] over its background, before its children: the part of the row's rounded
 * shape that lies within [STRIPE_DP] of its left edge, so it follows the row's corners of [RADIUS_DP] ([Stripe]). A row with
 * no tone draws nothing. The colours are `:core`'s ([ToneColours]); the tint is the background's, which [Look.setTone] sets
 * with the tone. [outline] is the colour of the row's edge, if it has one, so that a new background keeps it.
 */
internal class ToneRow(
    context: Context,
) : LinearLayout(context) {
    /** The colour of the row's edge, if it has one. */
    var outline: Int? = null

    /** How the row looks: set through [Look.setTone], which sets the background and the muted lines with it. */
    var tone: Tone = Tone.NONE
        set(value) {
            field = value
            invalidate()
        }

    private val density = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var outlined = emptyList<StripeStep>()
    private var outlinedAt = -1

    // Whole pixels as [Look.dp] makes them, so the stripe meets the corners the background draws.
    private fun px(dp: Int): Float = (dp * density).toInt().toFloat()

    override fun onDraw(canvas: Canvas) {
        val stripe = ToneColours.stripe(tone) ?: return
        if (height != outlinedAt) {
            outlinedAt = height
            outlined = Stripe.outline(px(STRIPE_DP), px(RADIUS_DP), height.toFloat())
        }
        path.reset()
        for (step in outlined) {
            when (step) {
                is StripeStep.Move -> path.moveTo(step.x, step.y)
                is StripeStep.Line -> path.lineTo(step.x, step.y)
                is StripeStep.Curve -> path.cubicTo(step.x1, step.y1, step.x2, step.y2, step.x, step.y)
                StripeStep.Close -> path.close()
            }
        }
        paint.color = stripe
        canvas.drawPath(path, paint)
    }

    companion object {
        /** The corners of an item row. */
        const val RADIUS_DP = 12

        /** How wide the stripe is. */
        const val STRIPE_DP = 4
    }
}
