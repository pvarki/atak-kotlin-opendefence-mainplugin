package fi.opendefence.atak.main.marker

import com.atakmap.android.maps.MapEvent
import com.atakmap.android.maps.MapEventDispatcher
import com.atakmap.android.maps.MapItem
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.core.item.MetaKeys
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.symbol.CotTypes
import fi.opendefence.atak.main.core.symbol.followType

/**
 * Keeps each ODMain mark's symbol on its CoT type's side, and on its function when the type names another, where a client
 * that draws from the type shows it. ATAK takes a copy's type in first, and the marker then moves its code to the type's
 * side, but the copy's `__milicon` and `__milsym` are read after and put the copy's code back: another client's edit of
 * the type alone leaves the old symbol on ATAK. Once ATAK has taken a copy in, the code follows the type again: its side,
 * and its function through ATAK's own 2525C to 2525D table, [table].
 *
 * It runs on the thread that imported the copy, as ATAK's own detail handlers do, and is ODMain's first import listener,
 * which ATAK calls in the order they were added, so ODMain's own import listeners (the Inbox's, my marks') find the code
 * right; ATAK's refresh and persist of the item come before the import event and still see the copy's code. The change is
 * in memory only and never persisted: persisting would make Data Sync send the mark out again. So it runs on every import,
 * ATAK's put-back at start too, and once at start over the marks already on the map, for a plugin started after ATAK's
 * put-back or a mark that came in while ODMain was not following types.
 */
internal class TypeFollower(
    private val table: () -> CotTypes,
) {
    private val imports =
        object : MapEventDispatcher.MapEventDispatchListener {
            override fun onMapEvent(event: MapEvent) {
                val item = event.item ?: return
                follow(item)
            }
        }

    fun start() {
        val view = MapView.getMapView() ?: return
        view.mapEventDispatcher.addMapEventListener(MapEvent.ITEM_IMPORTED, imports)
        view.rootGroup?.deepFindItems(MetaKeys.KIND, OdmainDetail.OBSERVATION)?.forEach { follow(it) }
    }

    fun stop() {
        MapView.getMapView()?.mapEventDispatcher?.removeMapEventListener(MapEvent.ITEM_IMPORTED, imports)
    }

    private fun follow(item: MapItem) {
        if (item.getMetaString(MetaKeys.KIND, null) != OdmainDetail.OBSERVATION) return
        val code = item.getMetaString(MetaKeys.MILSYM, null) ?: return
        val type = item.type ?: return
        followType(code, type, table())?.let { item.setMetaString(MetaKeys.MILSYM, it) }
    }
}
