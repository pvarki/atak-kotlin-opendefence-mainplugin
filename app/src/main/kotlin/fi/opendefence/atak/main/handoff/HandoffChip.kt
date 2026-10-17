package fi.opendefence.atak.main.handoff

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.handoff.Offer
import fi.opendefence.atak.main.marker.MarkerEngine

/**
 * The dock's chip after placing a mark a live offer takes: one offer is the hand-off glyph, its symbol and its label;
 * two are two labelled chips, the one used last on the left; three or more are one 'Request…' chip that opens the
 * chooser. A ✕ apart from them closes it. It only opens: it ignores taps for its first 600 ms, so a tap meant for
 * something else never hands on the new mark, and it is spent at the first tap.
 */
internal class HandoffChip(
    private val context: Context,
    private val engine: MarkerEngine,
) {
    private val look = engine.look

    /** The chip for [offers]: [pick] gets the offer tapped, or null for the chooser; [close] is the ✕. */
    fun view(
        offers: List<Offer>,
        label: (Offer) -> String,
        pick: (Offer?) -> Unit,
        close: () -> Unit,
    ): View {
        val shown = SystemClock.uptimeMillis()
        val row = LinearLayout(context)
        val glyph = context.getDrawable(R.drawable.ic_handoff)
        // Spent at the first tap that counts: every chip in the row goes grey.
        val once = { then: () -> Unit ->
            if (SystemClock.uptimeMillis() - shown >= GUARD_MS && row.isEnabled) {
                row.isEnabled = false
                (0 until row.childCount).forEach { row.getChildAt(it).apply { isEnabled = false }.alpha = SPENT }
                then()
            }
        }
        val chips =
            when (offers.size) {
                1 -> listOf(chip(label(offers[0]), icons(glyph, symbol(offers[0])), ONE_DP) { once { pick(offers[0]) } })
                2 -> offers.map { offer -> chip(label(offer), icons(symbol(offer)), TWO_DP) { once { pick(offer) } } }
                else -> listOf(chip(context.getString(R.string.handoff_request), icons(glyph), ONE_DP) { once { pick(null) } })
            }
        chips.forEach { row.addView(it, params()) }
        val cross = look.chip(CROSS, { once(close) })
        cross.contentDescription = context.getString(R.string.close)
        cross.minWidth = look.dp(TARGET_DP) // one glyph alone is narrower than a gloved finger
        cross.minimumWidth = look.dp(TARGET_DP)
        row.addView(cross, params())
        return row
    }

    // A long label is cut to one line; two chips and the ✕ still fit a phone held upright.
    private fun chip(
        text: String,
        icon: Drawable,
        widthDp: Int,
        onClick: () -> Unit,
    ): Button =
        look.chip(text, onClick).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = look.dp(widthDp)
            setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null)
            compoundDrawablePadding = look.dp(8)
        }

    private fun symbol(offer: Offer): Drawable? = engine.icon(offer.symbol.sidc, look.dp(ICON_DP))

    // The drawables side by side, each [ICON_DP] square: a chip takes one picture before its text.
    private fun icons(vararg drawables: Drawable?): Drawable {
        val size = look.dp(ICON_DP)
        val gap = look.dp(4)
        val shown = drawables.filterNotNull()
        val bitmap = Bitmap.createBitmap(maxOf(1, shown.size * (size + gap) - gap), size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        shown.forEachIndexed { index, drawable ->
            val left = index * (size + gap)
            drawable.setBounds(left, 0, left + size, size)
            drawable.draw(canvas)
        }
        return BitmapDrawable(context.resources, bitmap)
    }

    private fun params() =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = look.dp(4)
            marginEnd = look.dp(4)
        }

    private companion object {
        const val GUARD_MS = 600L // a tap landing as the chip appears is not for it
        const val ICON_DP = 24
        const val ONE_DP = 280
        const val TWO_DP = 150
        const val SPENT = 0.35f
        const val CROSS = "✕"
        const val TARGET_DP = 44 // gloves
    }
}
