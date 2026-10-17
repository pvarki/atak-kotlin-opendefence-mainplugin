package fi.opendefence.atak.main.api

import android.os.SystemClock
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.Tally

/**
 * The hand-off's refusals of what other plugins and the network send, counted for the AUDIT log through a [Tally]: the
 * first of a kind at once, then one count a period, and a count still held once its period is over or when ODMain
 * stops. Kinds and counts only, never content. Use it on the thread ATAK delivers broadcasts on.
 */
internal class Refusals(
    private val log: PluginLog,
) {
    private val tally = Tally()
    private var waiting = false

    private val flush =
        object : Runnable {
            override fun run() {
                waiting = false
                tell(tally.due(SystemClock.elapsedRealtime()))
                if (tally.holding) later()
            }
        }

    /** Counts one refusal of [kind], a fixed phrase such as `malformed offers`. */
    fun note(kind: String) {
        val count = tally.note(kind, SystemClock.elapsedRealtime())
        if (count != null) tell(mapOf(kind to count)) else later()
    }

    /** Tells every count held and stops the timer. */
    fun stop() {
        MapView.getMapView()?.removeCallbacks(flush)
        waiting = false
        tell(tally.drain())
    }

    // A count held now is due within one period of it.
    private fun later() {
        if (!waiting) waiting = MapView.getMapView()?.postDelayed(flush, tally.periodMs) == true
    }

    private fun tell(counts: Map<String, Int>) = counts.forEach { (kind, count) -> log.audit("hand-off: refused $count $kind") }
}
