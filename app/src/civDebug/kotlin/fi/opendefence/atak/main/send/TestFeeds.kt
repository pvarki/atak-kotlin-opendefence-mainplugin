package fi.opendefence.atak.main.send

import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.importexport.CotEventFactory
import com.atakmap.android.maps.MapView
import com.atakmap.commoncommo.CoTSendMethod
import com.atakmap.coremap.cot.event.CotDetail
import com.atakmap.coremap.cot.event.CotEvent
import com.atakmap.coremap.cot.event.CotPoint
import com.atakmap.coremap.maps.time.CoordinatedTime
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.send.Feed
import fi.opendefence.atak.main.core.send.FeedChanges

/**
 * A test feed for debug builds only, for phones on developer ATAK where Data Sync cannot load: while Data Sync is not
 * loaded, one feed `FIRES` that sends each item's event straight to everyone connected to the TAK server. The event is
 * ATAK's own for the item, so every detail handler, ODMain's included, writes its detail; and, for every 50 items, a
 * change notice in TAK Server's shape naming FIRES, so receivers read them as in that feed. A release build has none:
 * the civRelease [TestFeeds] has no feed and sends nothing.
 */
internal object TestFeeds {
    private const val NAME = "FIRES"
    private const val CONTACT = "odmain-test-fires"
    private const val NOTICE = "odmain-test-fires-notice"
    private const val HOW = "h-g-i-g-o"
    private const val NOTICE_STALE_MS = 60_000L
    private val log = PluginLog("OdMain")

    @Volatile
    private var logged = false

    /** The one test feed while Data Sync is not loaded, else none. */
    fun writable(): Set<Feed> {
        if (DataSyncFeeds.loaded()) return emptySet()
        return setOfNotNull(Feed.of(CONTACT, NAME))
    }

    // An item that went, as the notice names it.
    private class Sent(
        val uid: String,
        val type: String?,
        val title: String?,
    )

    /**
     * Sends the items [uids] that are on the map to everyone connected, when [feed] is the test feed; false for any
     * other feed. An item gone, or one ATAK makes no event of, is skipped. Then, for every 50 items that went, one
     * change notice in TAK Server's shape naming FIRES, to the TAK server only (a notice is the server's word, never
     * the mesh's), so receivers read the items as in that feed; none when no item went. Logs the use once per run,
     * nothing of the items.
     */
    fun send(
        feed: Feed,
        uids: List<String>,
    ): Boolean {
        // Never once Data Sync is loaded: a test feed picked before it loaded goes nowhere.
        if (feed.contactUid != CONTACT || feed.name != NAME || DataSyncFeeds.loaded()) return false
        if (!logged) {
            logged = true
            log.audit("test feed in use, debug build")
        }
        val root = MapView.getMapView()?.rootGroup ?: return true
        val dispatcher = CotMapComponent.getExternalDispatcher()
        val sent = ArrayList<Sent>()
        for (uid in uids) {
            val item = root.deepFindUID(uid) ?: continue
            val event = CotEventFactory.createCotEvent(item) ?: continue
            dispatcher.dispatchToBroadcast(event)
            sent.add(Sent(uid, item.type, item.title))
        }
        val device = MapView.getDeviceUid()?.takeIf { it.isNotEmpty() }
        for (group in sent.chunked(FeedChanges.MAX_CHANGES)) {
            dispatcher.dispatchToBroadcast(notice(group, device), CoTSendMethod.TAK_SERVER)
        }
        return true
    }

    // The feed change notice TAK Server sends with Data Sync for [items] added to FIRES by [device]: a `t-x-m-c` with a
    // `<mission type="CHANGE">` and one `<MissionChange>` per item (`contract/feed-change/accept.txt`, an add by a phone).
    private fun notice(
        items: List<Sent>,
        device: String?,
    ): CotEvent {
        val changes =
            CotDetail("MissionChanges").apply {
                for (item in items) {
                    addChild(
                        CotDetail("MissionChange").apply {
                            addChild(CotDetail("type").apply { setInnerText("ADD_CONTENT") })
                            addChild(CotDetail("contentUid").apply { setInnerText(item.uid) })
                            device?.let { id -> addChild(CotDetail("creatorUid").apply { setInnerText(id) }) }
                            addChild(CotDetail("missionName").apply { setInnerText(NAME) })
                            addChild(
                                CotDetail("details").apply {
                                    item.type?.let { setAttribute("type", it) }
                                    item.title?.let { setAttribute("callsign", it) }
                                },
                            )
                        },
                    )
                }
            }
        val mission =
            CotDetail("mission").apply {
                setAttribute("type", "CHANGE")
                setAttribute("tool", "public")
                setAttribute("name", NAME)
                device?.let { setAttribute("authorUid", it) }
                addChild(changes)
            }
        val now = CoordinatedTime()
        return CotEvent().apply {
            uid = NOTICE
            type = FeedChanges.TYPE
            how = HOW
            time = now
            start = now
            stale = CoordinatedTime(now.milliseconds + NOTICE_STALE_MS)
            setPoint(CotPoint(0.0, 0.0, CotPoint.UNKNOWN, CotPoint.UNKNOWN, CotPoint.UNKNOWN))
            setDetail(CotDetail("detail").apply { addChild(mission) })
        }
    }
}
