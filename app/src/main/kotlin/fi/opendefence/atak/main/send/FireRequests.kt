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
import fi.opendefence.atak.main.core.item.Effect
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.item.Priority
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.send.Feed
import fi.opendefence.atak.main.core.send.FireRequest
import fi.opendefence.atak.main.core.send.OwnRequests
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
 * Request fires (`contract/README.md`): a request for fires on a hostile or unknown point mark, anyone's, as an event
 * of its own, never the mark. It goes on this map, so Data Sync can read it, then to the feed [FireRequest.FEED]. One
 * made is this device's own ([OwnRequests]) and goes to the fires plugins ([Fires.deliver]) like one that arrives. Both
 * ODMain's Send to… and a plugin's `P.FIRES_ASK` ask through [ask]. Counts only at AUDIT: never a token, an id, a uid, a
 * name or a position. On the map's thread.
 */
internal class FireRequests(
    private val engine: MarkerEngine,
    private val settings: Settings,
    private val log: PluginLog,
    private val own: OwnRequests,
    private val fires: Fires,
) {
    private var asked = 0

    /**
     * Whether [mark] may be asked about: a point with a valid uid, hostile (`a-h-`) or unknown (`a-u-`), and not this
     * device's own marker.
     */
    fun canAsk(mark: MapItem): Boolean {
        val type = mark.type.orEmpty()
        val uid = mark.uid.orEmpty()
        return mark is PointMapItem && isUid(uid) && uid != MapView.getDeviceUid() && (type.startsWith(HOSTILE) || type.startsWith(UNKNOWN))
    }

    /** The one feed [FireRequest.FEED] Data Sync lets this user write, as now; null with none, or two of that name. */
    fun feed(): Feed? = DataSyncFeeds.writable().firstOrNull { it.name == FireRequest.FEED }

    /**
     * Asks for fires on the mark [uid] with [priority] and the [effect] wanted, and sends the request to the feed:
     * [Asked.Sent] only once the request is on this map and has gone to Data Sync, and the fires plugins have it.
     * [Asked.Refused] with [AskWhy.MARK] when [uid] is not a mark that may be asked about, [AskWhy.FEED] when the feed is
     * not writable now (nothing made) or the request did not reach the map (nothing sent).
     */
    fun ask(
        uid: String,
        priority: Priority,
        effect: Effect,
    ): Asked {
        val mark = engine.find(uid)?.takeIf(::canAsk) ?: return Asked.Refused(AskWhy.MARK)
        val feed = feed() ?: return Asked.Refused(AskWhy.FEED)
        val title = mark.title.orEmpty()
        val name = FireRequest.title(title)
        val now = CoordinatedTime()
        // My unit as the Units API's `mine` answers it: only one the ORBAT in use holds.
        val unit = UnitApi.answer(settings.orbat(), settings.myUnitId())?.unit
        val request = FireRequest.request(newToken(), mark.uid, priority, effect, now.milliseconds, unit)
        val requestUid = FireRequest.uid(request.id)
        val point = (mark as PointMapItem).point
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
                val hae = point.altitude.takeIf { it.isFinite() } ?: CotPoint.UNKNOWN
                setPoint(CotPoint(point.latitude, point.longitude, hae, CotPoint.UNKNOWN, CotPoint.UNKNOWN))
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
        DataSyncFeeds.send(feed, listOf(requestUid))
        fires.deliver(request, Fires.Facts(MapView.getMapView()?.deviceCallsign, request.unit, point.latitude, point.longitude))
        fires.asked(request.id)
        asked++
        log.audit("asked for fires: $asked this run")
        return Asked.Sent(request.id)
    }

    private companion object {
        const val HOSTILE = "a-h-"
        const val UNKNOWN = "a-u-"
        const val TYPE = "b-m-p-s-m"
        const val HOW = "h-e"
        const val MS_PER_S = 1_000L
    }
}
