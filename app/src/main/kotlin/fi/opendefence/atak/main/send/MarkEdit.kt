package fi.opendefence.atak.main.send

import android.content.Context
import android.widget.Toast
import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.PointMapItem
import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.core.item.ItemFacts
import fi.opendefence.atak.main.core.item.MarkReader
import fi.opendefence.atak.main.core.item.MetaKeys
import fi.opendefence.atak.main.core.item.splitStamp
import fi.opendefence.atak.main.core.send.Access
import fi.opendefence.atak.main.core.send.MarkKind
import fi.opendefence.atak.main.core.send.SendState
import fi.opendefence.atak.main.core.symbol.Status
import fi.opendefence.atak.main.marker.Editing
import fi.opendefence.atak.main.marker.LockSheet
import fi.opendefence.atak.main.marker.MILSYM_CP
import fi.opendefence.atak.main.marker.Mark
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.MarkerTool
import fi.opendefence.atak.main.marker.forAtak

/**
 * Edit on a mark of mine (only my own marks, and only while Data Sync lists its feed as writable,
 * read at the tap and again at Save, never cached). The marker popup opens on the mark as it is now, on its side, a
 * feed owner's changes included. Save changes it here; in a feed, it goes there as Send to… sends it, held while
 * offline; sent only to role phones, it goes again to those recorded, which reaches those online now.
 */
internal class MarkEdit(
    private val context: Context,
    private val engine: MarkerEngine,
    private val mine: Mine,
    private val tool: MarkerTool,
    private val sends: Sends,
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
        val fill = MarkReader.read(ItemFacts(item.title, item.remarks, metas, item.type), engine.cotTypes)
        // Neither its code nor its type tells what it is: Edit would show and save something else.
        if (point && fill.symbol == null && fill.colour == null) return refuse()
        val header =
            when {
                feed != null && my.feedHasIt -> context.getString(R.string.edit_in, feed.name)
                my.labelled -> context.getString(R.string.edit_not_sent)
                else -> context.getString(R.string.builder_edit)
            }
        val roles =
            my.roles
                ?.roles
                ?.joinToString(", ")
                ?.takeIf { feed == null }
        val caption =
            when {
                feed == null -> roles?.let { context.getString(R.string.edit_resends, it) }
                my.state is SendState.Queued || (my.canUpdate && !connected()) -> context.getString(R.string.edit_held, feed.name)
                my.canUpdate -> context.getString(R.string.edit_updates, feed.name)
                else -> null
            }
        val editing =
            Editing(
                uid = uid,
                fill = fill,
                identity = fill.symbol?.identity ?: my.identity,
                at = at,
                header = header,
                caption = caption,
                locked = { locked(uid) },
                save = { mark, to -> save(uid, mark, to) },
                saveShape = { name, remarks, state -> saveShape(uid, name, remarks, state) },
            )
        tool.edit(editing, copy)
    }

    private fun refuse() {
        val host = MapView.getMapView()?.context ?: return
        Toast.makeText(host, context.getString(R.string.edit_unreadable), Toast.LENGTH_LONG).show()
    }

    // Whether a TAK server is connected, as Sends.connected asks.
    private fun connected(): Boolean = CotMapComponent.getInstance()?.isServerConnected == true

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
        publish(uid)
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
        if (name != null && old != null && item.getMetaString(MetaKeys.DESIGNATION, null) == old) {
            item.setMetaString(MetaKeys.DESIGNATION, name)
        }
        (name ?: old)?.let { item.title = it }
        item.remarks = remarks
        // ATAK drops a graphic's control point, an axis's width, when its code changes: it is put back as it was.
        val control = MILSYM_CP.filter(item::hasMetaValue).associateWith { item.getMetaDouble(it, Double.NaN) }
        // Its code in this line's version, as ATAK holds it, whichever version the sender's phone kept.
        item.getMetaString(MetaKeys.MILSYM, null)?.let { MarkReader.withStatus(it, state) }?.let { code ->
            item.setMetaString(MetaKeys.MILSYM, forAtak(code))
        }
        control.forEach { (k, v) -> item.setMetaDouble(k, v) }
        engine.commit(uid)
        publish(uid)
    }

    // Sent only to role phones, never to a feed: the change goes to the phones recorded, once the map holds it.
    private fun resend(uid: String) {
        val sent = mine[uid]?.takeIf { it.feed == null }?.roles ?: return
        engine.later { engine.sendTo(uid, sent.uids.toList(), sent.roles) }
    }

    // The change goes where the mark went, once the map holds it: to its feed with the marks placed with it, held while
    // offline; sent only to role phones, to those recorded.
    private fun publish(uid: String) {
        val my = mine[uid] ?: return
        if (my.feed != null) engine.later { sends.update(uid) } else resend(uid)
    }
}
