package fi.opendefence.atak.main.api

import com.atakmap.android.maps.MapGroup
import com.atakmap.android.maps.MapItem
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.core.item.MetaKeys
import fi.opendefence.atak.main.core.send.Carriers

/**
 * Hides each fire request's and answer's point once it lapsed ([Carriers]), at start and every minute, since ATAK keeps
 * them, archived, past their stale. Only hides, so a point ATAK shows again with a copy is hidden again at the next
 * tick; never deletes one, so an answer can still come. On the map's thread; logs nothing.
 */
internal class LapsedCarriers {
    private val tick =
        object : Runnable {
            override fun run() {
                hide()
                MapView.getMapView()?.postDelayed(this, TICK_MS)
            }
        }

    /** Hides what lapsed, then again every minute until [stop]. */
    fun start() {
        hide()
        MapView.getMapView()?.postDelayed(tick, TICK_MS)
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
                                now,
                            )
                    if (lapsed) item.visible = false
                    return false
                }
            },
        )
    }

    private companion object {
        const val TICK_MS = 60_000L
    }
}
