package fi.opendefence.atak.main.send

import android.content.Context
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.PointMapItem
import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.item.ItemFacts
import fi.opendefence.atak.main.core.item.MarkReader
import fi.opendefence.atak.main.core.item.splitStamp
import fi.opendefence.atak.main.core.send.Access
import fi.opendefence.atak.main.core.send.MarkKind
import fi.opendefence.atak.main.core.symbol.Status
import fi.opendefence.atak.main.marker.Editing
import fi.opendefence.atak.main.marker.LockSheet
import fi.opendefence.atak.main.marker.MILSYM_CP
import fi.opendefence.atak.main.marker.Mark
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.MarkerTool

/**
 * Edit on a mark of mine (owner decision 5: only my own marks, and only while Data Sync lists its feed as writable,
 * read at the tap and again at Save, never cached). The popup of the tool for its identity opens on the mark as it is
 * now, a feed owner's changes included. Save changes it here; in a feed, Data Sync re-publishes it there; sent only to
 * role phones, it goes again to those recorded, which reaches those online now.
 */
internal class MarkEdit(
    private val context: Context,
    private val engine: MarkerEngine,
    private val mine: Mine,
    private val tools: List<MarkerTool>,
) {
    /** Edit on my mark [uid], or the lock sheet when its feed no longer takes my changes. */
    fun open(uid: String) = start(uid, copy = false)

    /** Edit a copy of my mark [uid]: the popup on a new mark, only here, with its content. */
    fun copy(uid: String) = start(uid, copy = true)

    private fun start(
        uid: String,
        copy: Boolean,
    ) {
        val my = mine[uid] ?: return
        val item = engine.find(uid) ?: return
        val feed = my.feed
        val point = my.kind == MarkKind.POINT
        locked(uid)?.let { name -> if (!copy) return LockSheet.show(context, engine.look, name, if (point) ({ copy(uid) }) else null) }
        val at = if (point) (item as? PointMapItem)?.point ?: return else null
        val metas = MarkReader.KEYS.mapNotNull { key -> item.getMetaString(key, null)?.let { key to it } }.toMap()
        val fill = MarkReader.read(ItemFacts(item.title, item.remarks, metas))
        val header =
            when {
                feed != null -> context.getString(R.string.edit_in, feed.name)
                my.labelled -> context.getString(R.string.edit_not_sent)
                else -> context.getString(R.string.builder_edit)
            }
        val roles =
            my.roles
                ?.roles
                ?.joinToString(", ")
                ?.takeIf { feed == null }
        val caption =
            feed?.takeIf { my.canUpdate }?.let { context.getString(R.string.edit_updates, it.name) }
                ?: roles?.let { context.getString(R.string.edit_resends, it) }
        val editing =
            Editing(uid, fill, my.identity, at, header, caption, {
                locked(
                    uid,
                )
            }, { mark, to -> save(uid, mark, to) }, { name, remarks, state ->
                saveShape(uid, name, remarks, state)
            })
        tools.firstOrNull { my.identity in it.identities }?.edit(editing, copy)
    }

    // The feed of my mark [uid] that Data Sync no longer lists as writable, read now; null while I may change it.
    private fun locked(uid: String): String? {
        val my = mine[uid] ?: return null
        val feed = my.feed ?: return null
        return feed.name.takeIf { my.access(DataSyncFeeds.writable()) == Access.LOCKED }
    }

    private fun save(
        uid: String,
        mark: Mark,
        at: GeoPoint,
    ) {
        engine.update(mark, at)
        if (!republish(uid)) resend(uid)
    }

    // A line, an area or a route: its name, an older one's stamp gone even when the name stays, and what its graphic
    // shows when that was its name.
    private fun saveShape(
        uid: String,
        name: String?,
        remarks: String,
        state: Status,
    ) {
        val item = engine.find(uid) ?: return
        val old = item.title?.let { splitStamp(it).second }
        if (name != null && old != null && item.getMetaString(DESIGNATION, null) == old) item.setMetaString(DESIGNATION, name)
        (name ?: old)?.let { item.title = it }
        item.remarks = remarks
        // ATAK drops a graphic's control point, an axis's width, when its code changes: it is put back as it was.
        val control = MILSYM_CP.filter(item::hasMetaValue).associateWith { item.getMetaDouble(it, Double.NaN) }
        item.getMetaString(MILSYM, null)?.let { MarkReader.withStatus(it, state) }?.let { item.setMetaString(MILSYM, it) }
        control.forEach { (k, v) -> item.setMetaDouble(k, v) }
        if (!republish(uid)) {
            engine.persist(uid)
            resend(uid)
        }
    }

    // Sent only to role phones, never to a feed: the change goes to the phones recorded, once the map holds it.
    private fun resend(uid: String) {
        val sent = mine[uid]?.takeIf { it.feed == null }?.roles ?: return
        val later =
            object : Runnable {
                override fun run() {
                    engine.sendTo(uid, sent.uids.toList(), sent.roles)
                }
            }
        MapView.getMapView()?.post(later)
    }

    // In a feed, Data Sync re-publishes my mark there and it waits for TAK's notice; false when it is only here.
    private fun republish(uid: String): Boolean {
        val my = mine[uid] ?: return false
        val feed = my.feed?.takeIf { my.canUpdate } ?: return false
        engine.republish(uid)
        mine.change { it.sending(uid, feed, System.currentTimeMillis()) }
        return true
    }

    private companion object {
        const val MILSYM = "milsym"
        const val DESIGNATION = "milsym.modifier.T"
    }
}
