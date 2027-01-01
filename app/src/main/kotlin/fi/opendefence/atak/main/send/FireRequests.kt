package fi.opendefence.atak.main.send

import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.maps.MapItem
import com.atakmap.android.maps.PointMapItem
import com.atakmap.coremap.cot.event.CotDetail
import com.atakmap.coremap.cot.event.CotEvent
import com.atakmap.coremap.cot.event.CotPoint
import com.atakmap.coremap.maps.time.CoordinatedTime
import fi.opendefence.atak.main.api.Fires
import fi.opendefence.atak.main.api.newToken
import fi.opendefence.atak.main.api.quiet
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.handoff.FiresForm
import fi.opendefence.atak.main.core.handoff.FiresOffer
import fi.opendefence.atak.main.core.handoff.UnitApi
import fi.opendefence.atak.main.core.item.OdmainDetail
import fi.opendefence.atak.main.core.item.Request
import fi.opendefence.atak.main.core.send.AskRefusal
import fi.opendefence.atak.main.core.send.Feed
import fi.opendefence.atak.main.core.send.FireRequest
import fi.opendefence.atak.main.core.send.FireTarget
import fi.opendefence.atak.main.core.send.OwnRequests
import fi.opendefence.atak.main.handoff.Handoffs
import fi.opendefence.atak.main.marker.MarkerEngine

/** What [FireRequests.ask] came to: a request made and sent, or why none was made. */
internal sealed interface Asked {
    /** The request [id] is on this map and has gone to Data Sync, or waits for a TAK server. */
    data class Sent(
        val id: String,
    ) : Asked

    /** Nothing was made, or nothing could be sent: [why]. */
    data class Refused(
        val why: AskRefusal,
    ) : Asked
}

/**
 * Request fires (`contract/README.md`): a request to one fires plugin, for a point mark, anyone's, or a drawn area that the
 * plugin takes, with the values chosen in its sheet, as an event of its own, never the mark or the area. It goes on this map,
 * so Data Sync can read it, then to the feed [FireRequest.FEED], and with it the mark or area when this device placed it and
 * may send it there ([Sends.toFeed]; not one already in another feed). One made is this device's own ([OwnRequests]) and
 * goes to the plugin it names ([Fires.deliver]) like one that arrives. ODMain's Request sheet asks through [ask], after
 * asking the plugin for what the sheet shows through [form]. Counts only at AUDIT: never a token, an id, a uid, a name, a
 * value or a position. On the map's thread.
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
    /** Where my marks go: the mark or area that goes with a request goes as Send to… sends it. */
    private val sends: Sends,
) {
    private var asked = 0

    /**
     * The live fires plugins that take [item], in the order they first offered (`FireRequest.target`, then each plugin's
     * `ids` and `areas`): the target button shows only when there is one.
     */
    fun takers(item: MapItem): List<FiresOffer> = handoffs.fireItem(item)?.let(fires::takers).orEmpty()

    /** [offer]'s label in ODMain's language. */
    fun label(offer: FiresOffer): String = fires.label(offer)

    /** The one feed [FireRequest.FEED] Data Sync lets this user write, as now; null with none, or two of that name. */
    fun feed(): Feed? = named().singleOrNull()

    /** Whether Data Sync lets this user write two feeds named [FireRequest.FEED], on two servers: [feed] is null then. */
    fun twoFeeds(): Boolean = named().size > 1

    /** Whether a request made now waits for a TAK server: there is a feed to send to, and nothing to send it through yet. */
    fun offline(): Boolean = feed()?.let { !DataSyncFeeds.live(it) } == true

    // The name is matched exactly first, else ignoring case: Data Sync lower-cases a name typed in its Create dialog.
    private fun named(): List<Feed> = Feed.named(FireRequest.FEED, DataSyncFeeds.writable())

    /**
     * Asks the plugin [provider] what its sheet shows for the item [uid] ([Fires.form]): [answer] gets it within 500 ms, or
     * null when the item or the plugin is gone, or the plugin says nothing in time.
     */
    fun form(
        uid: String,
        provider: String,
        answer: (FiresForm?) -> Unit,
    ) {
        val item = engine.find(uid) ?: return answer(null)
        val read = handoffs.fireItem(item) ?: return answer(null)
        if (fires.takers(read).none { it.provider == provider }) return answer(null)
        val snapshot = handoffs.snapshot(item) ?: return answer(null)
        fires.form(provider, snapshot, read.kind == FireTarget.AREA, answer)
    }

    /**
     * Asks the plugin [provider] for the mark or area [uid] with the [values] chosen in its sheet, in the order of its
     * choices, and their [labels], and sends the request to the feed: [Asked.Sent] only once the request is on this map and
     * has gone to Data Sync, and the plugin it names has it, or, with no TAK server connected, is held for one
     * ([Fires.send]). The request's point is the mark's, or the centre of the area's
     * bounds. When [uid] is a mark or an area this device placed, it goes to the feed with the request, as Send to… sends
     * it, unless it is already in another feed; someone else's never does. [Asked.Refused] with [AskRefusal.ITEM] when [uid]
     * is not an item that may be asked about, [AskRefusal.PLUGIN] when no live plugin [provider] takes it now, or
     * [AskRefusal.FEED] when the feed is not writable now, or there are two of that name (nothing made), or the request did
     * not reach the map (nothing sent).
     */
    fun ask(
        uid: String,
        provider: String,
        values: List<String>,
        labels: List<String>,
    ): Asked {
        val item = engine.find(uid) ?: return Asked.Refused(AskRefusal.ITEM)
        val read = handoffs.read(item) ?: return Asked.Refused(AskRefusal.ITEM)
        val target = handoffs.fireItem(item) ?: return Asked.Refused(AskRefusal.ITEM)
        val offer = fires.takers(target).firstOrNull { it.provider == provider } ?: return Asked.Refused(AskRefusal.PLUGIN)
        if (!Request.isValues(values) || labels.size != values.size) return Asked.Refused(AskRefusal.PLUGIN)
        val area = target.kind == FireTarget.AREA
        // A mark's own point and height; an area's centre, as the hand-off takes it.
        val point = (item as? PointMapItem)?.point
        val lat = point?.latitude ?: read.lat
        val lon = point?.longitude ?: read.lon
        if (!lat.isFinite() || !lon.isFinite() || (!area && point == null)) return Asked.Refused(AskRefusal.ITEM)
        val feed = feed() ?: return Asked.Refused(AskRefusal.FEED)
        val title = item.title.orEmpty()
        val label = fires.label(offer)
        val name = FireRequest.title(label, title)
        val now = CoordinatedTime()
        // My unit as the Units API's `mine` answers it: only one the ORBAT in use holds.
        val unit = UnitApi.answer(settings.orbat(), settings.myUnitId())?.unit
        val request = FireRequest.request(newToken(), read.uid, offer.provider, values, now.milliseconds, unit, area)
        val requestUid = FireRequest.uid(request.id)
        val remarks = FireRequest.remarks(labels)
        val detail =
            CotDetail("detail").apply {
                addChild(CotDetail("contact").apply { setAttribute("callsign", name) })
                addChild(CotDetail(OdmainDetail.NAME).apply { OdmainDetail.encode(request).forEach { (k, v) -> setAttribute(k, v) } })
                addChild(CotDetail("archive")) // ATAK keeps archived items across restarts
                addChild(engine.author(now))
                if (remarks.isNotEmpty()) addChild(CotDetail("remarks").apply { setInnerText(remarks) })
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
        repeat(own.add(request, label, title, now.milliseconds)) { handoffs.refusals.note("held requests over the limit") }
        // On this map only: Data Sync reads the item from it. The internal dispatch is synchronous, so the item is there
        // now or not at all.
        CotMapComponent.getInternalDispatcher().dispatch(event)
        val made = engine.find(requestUid)
        if (made == null) {
            own.forget(request.id)
            log.audit("a request never reached the map")
            return Asked.Refused(AskRefusal.FEED)
        }
        quiet(made)
        // What is asked about goes along when this device placed it, so every phone on the feed has it; never someone else's.
        // As Send to… sends it, so Mine records it and a mark already in another feed stays there: the request goes without.
        if (read.uid in mine) sends.toFeed(listOf(read.uid), feed, remember = false)
        settings.setLastFires(offer.provider)
        // To the feed and the plugin now, or held until a TAK server is connected ([Fires.send]).
        fires.send(request, feed)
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
