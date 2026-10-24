package fi.opendefence.atak.main.bar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import com.atakmap.android.maps.MapView
import com.atakmap.android.navigation.NavButtonManager
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.api.broadcast
import fi.opendefence.atak.main.api.discover
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.handoff.BarApi
import fi.opendefence.atak.main.core.handoff.BarOffer
import fi.opendefence.atak.main.core.handoff.BarRegistry
import fi.opendefence.atak.main.core.handoff.HandoffRegistry
import fi.opendefence.atak.main.marker.Look

/**
 * The family plugins' buttons on the thumb bar (`contract/IN-ATAK.md`, `P.BAR_OFFER`), first on its bottom row and
 * ordered by provider id: each its provider's label under the icon ATAK already holds for the provider's own toolbar
 * item, copied at the bar's fixed size and tinted white as ODMain's are, and its badge. ODMain never loads another
 * package's resources or code, and draws no picture a provider sends. A tap sends the provider only the button's topic
 * and key (`P.BAR_TAP`), and a DISCOVER: the provider replies nothing, and its answer to the DISCOVER shows it is there.
 * Use it on the view thread.
 */
internal class BarProviders(
    private val context: Context,
    private val look: Look,
    private val registry: BarRegistry,
    /** For the DISCOVER sent with a tap, with this start's nonce. */
    private val handoffs: HandoffRegistry,
    private val bar: ThumbBar,
    private val log: PluginLog,
) {
    // The buttons on the bar, each made once for its offer.
    private var shown: List<Pair<BarOffer, ThumbBar.Button>> = emptyList()
    private var stopped = false

    private val sweeper =
        object : Runnable {
            override fun run() {
                if (registry.sweep()) gone()
            }
        }

    /** The live buttons or their badges changed: the bar shows them as they are now. */
    fun changed() {
        if (stopped) return
        val live = registry.buttons
        if (live.map { it.offer } != shown.map { it.first }) {
            val made = shown.toMap()
            shown = live.map { it.offer to (made[it.offer] ?: button(it.offer)) }
            bar.providers(shown.map { it.second })
        }
        live.zip(shown).forEach { (held, button) -> button.second.badge(held.count, null) }
    }

    /** Takes the family plugins' buttons off and stops the timer. */
    fun stop() {
        stopped = true
        MapView.getMapView()?.removeCallbacks(sweeper)
        shown = emptyList()
        bar.providers(emptyList())
    }

    private fun button(offer: BarOffer): ThumbBar.Button {
        val id = offer.id
        return bar.Button(offer.labelIn(finnish()), picture(offer.icon), tap = { tapped(id) })
    }

    // The tap goes to the provider, which opens its own UI; the DISCOVER after it asks for the answer that shows it is
    // there, so a tap needs no reply. The tap's sweep may take a button off, this one or another; a tap on a button
    // still there goes out.
    private fun tapped(id: String) {
        val before = registry.buttons.size
        val tap = registry.tap(id)
        if (registry.buttons.size < before) gone()
        tap ?: return
        broadcast(BarApi.TAP, BarApi.encode(tap))
        discover(handoffs)
        MapView.getMapView()?.postDelayed(sweeper, BarRegistry.ANSWER_MS + SLACK_MS)
    }

    private fun gone() {
        log.info("a bar button went after ${BarRegistry.MAX_MISSES} missed taps")
        changed()
    }

    private fun finnish() = context.getString(R.string.handoff_language) == "fi"

    // ATAK's own picture for the toolbar item [reference], copied and drawn into the bar's icon box, its sides kept:
    // drawing the copy never touches the one on ATAK's toolbar. A picture that fails to copy or draw, such as a
    // recycled bitmap, leaves the button its label alone.
    private fun picture(reference: String): Drawable? {
        val image = NavButtonManager.getInstance()?.getModelByReference(reference)?.image ?: return null
        val size = look.dp(Look.BAR_ROW.icon)
        return try {
            val copy = image.constantState?.newDrawable(context.resources)?.mutate() ?: return null
            val width = copy.intrinsicWidth.takeIf { it > 0 } ?: size
            val height = copy.intrinsicHeight.takeIf { it > 0 } ?: size
            val scale = minOf(size.toFloat() / width, size.toFloat() / height)
            val w = (width * scale).toInt()
            val h = (height * scale).toInt()
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            copy.setBounds((size - w) / 2, (size - h) / 2, (size + w) / 2, (size + h) / 2)
            copy.draw(Canvas(bitmap))
            BitmapDrawable(context.resources, bitmap)
        } catch (_: RuntimeException) {
            null
        }
    }

    companion object {
        // After a tap's time is up, so its sweep counts it.
        private const val SLACK_MS = 100L

        /**
         * Whether ATAK holds a picture for the toolbar item [reference], one ODMain can copy. A lookup that fails is
         * none, as it also runs from a timer.
         */
        fun knows(reference: String): Boolean =
            try {
                NavButtonManager
                    .getInstance()
                    ?.getModelByReference(reference)
                    ?.image
                    ?.constantState != null
            } catch (_: RuntimeException) {
                false
            }
    }
}
