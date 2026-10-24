package fi.opendefence.atak.main.inbox

import android.graphics.Paint
import android.graphics.Typeface

// The paints the Inbox's own drawings use, sized in px: each view turns its dp and sp into px itself.

/** An anti-aliased line [width] px wide, never thinner than a pixel. */
internal fun strokePaint(
    colour: Int,
    width: Float,
) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = colour
    style = Paint.Style.STROKE
    strokeWidth = maxOf(1f, width)
}

/** An anti-aliased fill. */
internal fun solidPaint(colour: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colour }

/** Anti-aliased text [size] px tall, in [face] if given. */
internal fun textPaint(
    size: Float,
    colour: Int,
    face: Typeface? = null,
) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    textSize = size
    color = colour
    face?.let { typeface = it }
}

/** [colour] at [alpha], 0 to 255. */
internal fun seeThrough(
    colour: Int,
    alpha: Int,
) = (alpha shl ALPHA_SHIFT) or (colour and RGB)

private const val ALPHA_SHIFT = 24
private const val RGB = 0xFFFFFF
