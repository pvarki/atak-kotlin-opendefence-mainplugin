package fi.opendefence.atak.main.inbox

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import com.atakmap.android.maps.MapView
import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.main.core.inbox.SpotPulse
import kotlin.math.roundToInt

/**
 * A brief mark over the [map] at [spot], where an item not on the map last was, so the eye finds the place a fly landed
 * on: the item's [symbol] on a dark disc, ringed in its identity's [colour] (hostile red, friendly cyan, unknown
 * yellow, neutral green; white where it has none, as a drawing), never my position's blue and white, held there with
 * rings spreading from it ([SpotPulse]), for a few seconds, then it takes itself off. Drawn on a view laid over the map
 * just above it, under ODMain's cards, following the map as it moves; it takes no touch and TalkBack passes it by, as
 * the card says the item is not on the map. It adds nothing to the map, ATAK's or any plugin's, so there is nothing to
 * share, save or send.
 */
@SuppressLint("ViewConstructor") // built in code for one spot; never inflated from XML
internal class SpotMark(
    context: Context,
    private val map: MapView,
    private val spot: GeoPoint,
    colour: Int?,
    symbol: Drawable?,
) : View(context) {
    private val symbol = symbol?.mutate() // its own alpha, not the shared picture's
    private val density = context.resources.displayMetrics.density
    private val start = SystemClock.uptimeMillis()
    private val moving = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled()
    private val mapAt = IntArray(2)
    private val at = IntArray(2)
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val outline = stroke(Color.BLACK, RING_DP + 2 * SHADE_DP)
    private val ring = stroke(colour ?: Color.WHITE, RING_DP)
    private val shade = stroke(Color.BLACK, WAVE_DP + 2 * SHADE_DP)
    private val wave = stroke(colour ?: Color.WHITE, WAVE_DP)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Puts it on the map's host, just above the map, so ODMain's cards and ATAK's views stay over it. */
    fun show(host: ViewGroup) {
        val holder = generateSequence(map as View) { it.parent as? View }.firstOrNull { it.parent === host } ?: return
        val match = ViewGroup.LayoutParams.MATCH_PARENT
        host.addView(this, host.indexOfChild(holder) + 1, ViewGroup.LayoutParams(match, match))
    }

    /** Takes it off, if it is on. */
    fun stop() {
        (parent as? ViewGroup)?.removeView(this)
    }

    override fun onDraw(canvas: Canvas) {
        val elapsed = SystemClock.uptimeMillis() - start
        if (!SpotPulse.showing(elapsed)) {
            post(
                object : Runnable {
                    override fun run() = stop()
                },
            )
            return
        }
        postInvalidateOnAnimation()
        val p = map.forward(spot) ?: return
        map.getLocationInWindow(mapAt)
        getLocationInWindow(at)
        val x = p.x + mapAt[0] - at[0]
        val y = p.y + mapAt[1] - at[1]
        val held = dp(HELD_DP)
        for (w in SpotPulse.waves(elapsed, moving)) {
            val r = held + (dp(WIDEST_DP) - held) * w.spread
            shade.alpha = (w.alpha * SHADE_ALPHA).toInt()
            wave.alpha = (w.alpha * WAVE_ALPHA).toInt()
            canvas.drawCircle(x, y, r, shade)
            canvas.drawCircle(x, y, r, wave)
        }
        val fade = SpotPulse.held(elapsed)
        disc.alpha = (fade * DISC_ALPHA).toInt()
        outline.alpha = (fade * EDGE_ALPHA).toInt()
        ring.alpha = (fade * OPAQUE).toInt()
        canvas.drawCircle(x, y, held, disc)
        canvas.drawCircle(x, y, held, outline)
        canvas.drawCircle(x, y, held, ring)
        symbol?.let { draw(canvas, it, x, y, (fade * OPAQUE).toInt()) }
    }

    // [symbol] fitted in a square [SYMBOL_DP] wide centred on [x], [y], at [alpha].
    private fun draw(
        canvas: Canvas,
        symbol: Drawable,
        x: Float,
        y: Float,
        alpha: Int,
    ) {
        val size = dp(SYMBOL_DP)
        val w = symbol.intrinsicWidth.takeIf { it > 0 }?.toFloat() ?: size
        val h = symbol.intrinsicHeight.takeIf { it > 0 }?.toFloat() ?: size
        val scale = minOf(size / w, size / h)
        val hw = w * scale / 2
        val hh = h * scale / 2
        symbol.setBounds((x - hw).roundToInt(), (y - hh).roundToInt(), (x + hw).roundToInt(), (y + hh).roundToInt())
        symbol.alpha = alpha
        symbol.draw(canvas)
    }

    private fun dp(value: Float) = value * density

    private fun stroke(
        colour: Int,
        widthDp: Float,
    ) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colour
        style = Paint.Style.STROKE
        strokeWidth = dp(widthDp)
    }

    private companion object {
        const val HELD_DP = 19f
        const val SYMBOL_DP = 24f // inside the held ring
        const val WIDEST_DP = 56f
        const val RING_DP = 3.5f
        const val WAVE_DP = 2.5f
        const val SHADE_DP = 1.2f // a dark edge either side of each ring, so it reads over light imagery and blue alike
        const val WAVE_ALPHA = 230
        const val SHADE_ALPHA = 110
        const val EDGE_ALPHA = 170
        const val DISC_ALPHA = 140 // under the symbol, so it reads over any imagery
        const val OPAQUE = 255
    }
}
