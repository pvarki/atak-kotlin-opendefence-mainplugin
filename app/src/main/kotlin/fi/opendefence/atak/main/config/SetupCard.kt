package fi.opendefence.atak.main.config

import android.content.Context
import android.view.View
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.config.Card
import fi.opendefence.atak.main.marker.MapDock
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.UnitPicker
import fi.opendefence.atak.main.marker.sayNoUnits

/**
 * The map card when a new setup is in use ([SetupSync.arrived]): for a few seconds, that it came, with My unit or who
 * published it now; when My unit is no longer in it, or the setup is the first from another TAK server, for longer,
 * Pick your unit, which opens the ORBAT picker. [picked] runs after a pick.
 */
internal class SetupCard(
    private val context: Context,
    private val engine: MarkerEngine,
    private val settings: Settings,
    private val picked: () -> Unit,
) {
    // The cards' timers still waiting, taken off the queue at [stop].
    private val pending = HashSet<Runnable>()

    /** Takes the timers off the queue: none runs after this. */
    fun stop() {
        MapView.getMapView()?.let { map -> pending.forEach { map.removeCallbacks(it) } }
        pending.clear()
    }

    fun show(card: Card) {
        val dock = engine.dock
        lateinit var view: View
        view =
            when (card) {
                is Card.UnitGone -> {
                    val text = context.getString(R.string.setup_unit_gone, card.oldLabel)
                    dock.card(text, context.getString(R.string.pick_your_unit)) {
                        dock.clear(MapDock.Slot.CARD, view)
                        pick()
                    }
                }

                is Card.NewServer -> {
                    dock.card(context.getString(R.string.setup_new_server), context.getString(R.string.pick_your_unit)) {
                        dock.clear(MapDock.Slot.CARD, view)
                        pick()
                    }
                }

                is Card.NewPublisher -> {
                    dock.card(context.getString(R.string.setup_new_publisher, card.now, card.was))
                }

                is Card.Updated -> {
                    val text = card.label?.let { context.getString(R.string.setup_new_unit, it) }
                    dock.card(text ?: context.getString(R.string.setup_new))
                }
            }
        dock.show(MapDock.Slot.CARD, view)
        val gone =
            object : Runnable {
                override fun run() {
                    pending.remove(this)
                    dock.clear(MapDock.Slot.CARD, view)
                }
            }
        pending.add(gone)
        MapView.getMapView()?.postDelayed(gone, if (card is Card.UnitGone || card is Card.NewServer) GONE_MS else NOTICE_MS)
    }

    private fun pick() {
        // A server change since the card showed may have left the built-in setup in use: its ORBAT is an example.
        if (!settings.inUse().unitsPublished) return sayNoUnits(context)
        UnitPicker(context, engine.look).show(settings.orbat(), null, null) { unit ->
            settings.setMyUnitId(unit.id)
            picked()
        }
    }

    private companion object {
        const val NOTICE_MS = 4_000L
        const val GONE_MS = 30_000L
    }
}
