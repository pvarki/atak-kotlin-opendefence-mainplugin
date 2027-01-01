package fi.opendefence.atak.main.api

import com.atakmap.android.maps.MapGroup
import com.atakmap.android.maps.MapItem
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.Marker
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.item.MetaKeys
import fi.opendefence.atak.main.core.send.CarrierTally

/**
 * Keeps a fire request's or answer's point out of the user's way: it takes no tap, draws no label and stays out of the
 * overlay list. Does nothing to any other item. A phone without ODMain shows the point as a named point
 * (`contract/README.md`, Request fires).
 */
internal fun quiet(item: MapItem) {
    if (item.getMetaString(MetaKeys.REQUEST_KIND, null) == null && item.getMetaString(MetaKeys.ANSWER_KIND, null) == null) return
    item.setClickable(false)
    (item as? Marker)?.setTextRenderFlag(Marker.TEXT_STATE_NEVER_SHOW)
    item.setMetaBoolean("addToObjList", false) // not a mark: kept out of the overlay list
}

/**
 * Quiets each fire request's and answer's point ([quiet]), and hides it once it lapsed ([CarrierTally]), at start, 10 s
 * later and every minute, since ATAK keeps them, archived, past their stale. Only quiets and hides, so a point ATAK
 * shows again with a copy is quieted and hidden again at the next tick; never deletes one, so an answer can still come.
 * On the map's thread; logs its counts ([CarrierTally]) when they change, never a uid.
 */
internal class LapsedCarriers(
    private val log: PluginLog,
) {
    private val tally = CarrierTally()

    private val tick =
        object : Runnable {
            override fun run() {
                hide()
                MapView.getMapView()?.postDelayed(this, TICK_MS)
            }
        }

    /** Hides what lapsed, then again 10 s later and every minute until [stop]. */
    fun start() {
        hide()
        // ATAK republishes its saved items just after the plugins start, so the first pass after start comes early.
        MapView.getMapView()?.postDelayed(tick, FIRST_MS)
    }

    /** Stops the minute tick; what is hidden stays hidden. */
    fun stop() {
        MapView.getMapView()?.removeCallbacks(tick)
    }

    private fun hide() {
        val now = System.currentTimeMillis()
        val root = MapView.getMapView()?.rootGroup ?: return
        root.deepForEachItem(
            object : MapGroup.MapItemsCallback {
                override fun onItemFunction(item: MapItem): Boolean {
                    quiet(item)
                    val hide =
                        tally.note(
                            item.uid,
                            item.getMetaString(MetaKeys.REQUEST_KIND, null),
                            item.getMetaString(MetaKeys.ANSWER_KIND, null),
                            item.getMetaString(MetaKeys.SENT, null),
                            item.getMetaString(MetaKeys.REQUEST + "ts", null),
                            item.visible,
                            now,
                        )
                    if (hide) item.visible = false
                    return false
                }
            },
        )
        tally.end()?.let { log.info(it.line()) }
    }

    private companion object {
        const val FIRST_MS = 10_000L
        const val TICK_MS = 60_000L
    }
}
