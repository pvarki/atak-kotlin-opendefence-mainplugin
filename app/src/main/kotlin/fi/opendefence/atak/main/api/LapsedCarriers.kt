package fi.opendefence.atak.main.api

import com.atakmap.android.maps.MapGroup
import com.atakmap.android.maps.MapItem
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.core.item.MetaKeys
import fi.opendefence.atak.main.core.send.Carriers

/**
 * Hides each fire request's and answer's point once it lapsed ([Carriers]), at start, 10 s later and every minute,
 * since ATAK keeps them, archived, past their stale. Only hides, so a point ATAK shows again with a copy is hidden
 * again at the next tick; never deletes one, so an answer can still come. On the map's thread; logs nothing.
 */
internal class LapsedCarriers {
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
        MapView.getMapView()?.rootGroup?.deepForEachItem(
            object : MapGroup.MapItemsCallback {
                override fun onItemFunction(item: MapItem): Boolean {
                    val lapsed =
                        item.visible &&
                            Carriers.lapsed(
                                item.getMetaString(MetaKeys.REQUEST_KIND, null),
                                item.getMetaString(MetaKeys.ANSWER_KIND, null),
                                item.getMetaString(MetaKeys.SENT, null),
                                item.getMetaString(MetaKeys.REQUEST + "ts", null),
                                now,
                            )
                    if (lapsed) item.visible = false
                    return false
                }
            },
        )
    }

    private companion object {
        const val FIRST_MS = 10_000L
        const val TICK_MS = 60_000L
    }
}
