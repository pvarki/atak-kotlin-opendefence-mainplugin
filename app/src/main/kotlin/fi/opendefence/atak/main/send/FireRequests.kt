package fi.opendefence.atak.main.send

import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.maps.MapItem
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.PointMapItem
import com.atakmap.coremap.cot.event.CotDetail
import com.atakmap.coremap.cot.event.CotEvent
import com.atakmap.coremap.cot.event.CotPoint
import com.atakmap.coremap.maps.time.CoordinatedTime
import fi.opendefence.atak.main.api.Fires
import fi.opendefence.atak.main.api.newToken
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.handoff.AskWhy
import fi.opendefence.atak.main.core.handoff.UnitApi
import fi.opendefence.atak.main.core.handoff.fireTarget
import fi.opendefence.atak.main.core.item.Effect
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.item.Priority
import fi.opendefence.atak.main.core.send.Feed
import fi.opendefence.atak.main.core.send.FireRequest
import fi.opendefence.atak.main.core.send.FireTarget
import fi.opendefence.atak.main.core.send.OwnRequests
import fi.opendefence.atak.main.handoff.Handoffs
import fi.opendefence.atak.main.marker.MarkerEngine

/** What [FireRequests.ask] came to: a request made and sent, or why none was made. */
internal sealed interface Asked {
    /** The request [id] is on this map and has gone to Data Sync. */
    data class Sent(
        val id: String,
    ) : Asked

    /** Nothing was made, or nothing could be sent: [why]. */
    data class Refused(
        val why: AskWhy,
    ) : Asked
}

/**
 * Request fires (`contract/README.md`): a request for fires on a hostile or unknown point mark, anyone's, or on a drawn
 * area, as an event of its own, never the mark or the area. It goes on this map, so Data Sync can read it, then to the
 * feed [FireRequest.FEED], and with it the mark or area when this device placed it. One made is this device's own
 * ([OwnRequests]) and goes to the fires plugins ([Fires.deliver]) like one that arrives. Both ODMain's Request fires
 * sheet and a plugin's `P.FIRES_ASK` ask through [ask]. Counts only at AUDIT: never a token, an id, a uid, a name or a
 * position. On the map's thread.
 */
internal class FireRequests(
    private val engine: MarkerEngine,
    private val settings: Settings,
    private val log: PluginLog,
    private val own: OwnRequests,
    private val fires: Fires,
    /** Reads an item as the hand-off does: what a request may be about, and an area's centre. */
    private val handoffs: Handoffs,
    /** My marks: the mark or area one of them is, goes to the feed with the request. */
    private val mine: Mine,
) {
    private var asked = 0

    /**
     * Whether [item] may be asked about (`FireRequest.target`): a hostile or unknown point mark that is not this
     * device's own marker, a TAK contact or a machine's track, or a drawn area.
     */
    fun canAsk(item: MapItem): Boolean = handoffs.fireable(item)

    /** The one feed [FireRequest.FEED] Data Sync lets this user write, as now; null with none, or two of that name. */
    fun feed(): Feed? = DataSyncFeeds.writable().firstOrNull { it.name == FireRequest.FEED }

    /**
     * Asks for fires on the mark or area [uid] with [priority] and the [effect] wanted, and sends the request to the feed:
     * [Asked.Sent] only once the request is on this map and has gone to Data Sync, and the fires plugins have it. The
     * request's point is the mark's, or the centre of the area's bounds. When [uid] is a mark or an area this device
     * placed, it goes to the feed with the request; someone else's never does.
     * [Asked.Refused] with [AskWhy.MARK] when [uid] is not an item that may be asked about, [AskWhy.FEED] when the feed is
     * not writable now (nothing made) or the request did not reach the map (nothing sent).
     */
    fun ask(
        uid: String,
        priority: Priority,
        effect: Effect,
    ): Asked {
        val item = engine.find(uid) ?: return Asked.Refused(AskWhy.MARK)
        val read = handoffs.read(item) ?: return Asked.Refused(AskWhy.MARK)
        val kind = read.fireTarget() ?: return Asked.Refused(AskWhy.MARK)
        val area = kind == FireTarget.AREA
        // A mark's own point and height; an area's centre, as the hand-off takes it.
        val point = (item as? PointMapItem)?.point
        val lat = point?.latitude ?: read.lat
        val lon = point?.longitude ?: read.lon
        if (!lat.isFinite() || !lon.isFinite() || (!area && point == null)) return Asked.Refused(AskWhy.MARK)
        val feed = feed() ?: return Asked.Refused(AskWhy.FEED)
        val title = item.title.orEmpty()
        val name = FireRequest.title(title)
        val now = CoordinatedTime()
        // My unit as the Units API's `mine` answers it: only one the ORBAT in use holds.
        val unit = UnitApi.answer(settings.orbat(), settings.myUnitId())?.unit
        val request = FireRequest.request(newToken(), read.uid, priority, effect, now.milliseconds, unit, area)
        val requestUid = FireRequest.uid(request.id)
        val detail =
            CotDetail("detail").apply {
                addChild(CotDetail("contact").apply { setAttribute("callsign", name) })
                addChild(CotDetail(OdmainDetail.NAME).apply { OdmainDetail.encode(request).forEach { (k, v) -> setAttribute(k, v) } })
                addChild(CotDetail("archive")) // ATAK keeps archived items across restarts
                addChild(engine.author(now))
                addChild(CotDetail("remarks").apply { setInnerText(FireRequest.remarks(priority, effect)) })
            }
        val event =
            CotEvent().apply {
                this.uid = requestUid
                type = TYPE
                how = HOW
                time = now
                start = now
                stale = CoordinatedTime(now.milliseconds + FireRequest.LAPSE_S * MS_PER_S)
                val hae = point?.altitude?.takeIf { it.isFinite() } ?: CotPoint.UNKNOWN
                setPoint(CotPoint(lat, lon, hae, CotPoint.UNKNOWN, CotPoint.UNKNOWN))
                setDetail(detail)
            }
        // Mine before it reaches the map, so its echo on the map is known for mine; taken back if it never gets there.
        own.add(request, title, now.milliseconds)
        // On this map only: Data Sync reads the item from it. The internal dispatch is synchronous, so the item is there
        // now or not at all.
        CotMapComponent.getInternalDispatcher().dispatch(event)
        if (engine.find(requestUid) == null) {
            own.forget(request.id)
            log.audit("a request never reached the map")
            return Asked.Refused(AskWhy.FEED)
        }
        // What is asked about goes along when this device placed it, so every phone on the feed has it; never someone else's.
        DataSyncFeeds.send(feed, if (read.uid in mine) listOf(requestUid, read.uid) else listOf(requestUid))
        fires.deliver(request, Fires.Facts(MapView.getMapView()?.deviceCallsign, request.unit, lat, lon))
        fires.asked(request.id)
        asked++
        log.audit("asked for fires: $asked this run")
        return Asked.Sent(request.id)
    }

    private companion object {
        const val TYPE = "b-m-p-s-m"
        const val HOW = "h-e"
        const val MS_PER_S = 1_000L
    }
}
