package fi.opendefence.atak.main.send

import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.importexport.CotEventFactory
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.send.Feed

/**
 * A test feed for debug builds only, for phones on developer ATAK where Data Sync cannot load: while Data Sync is not
 * loaded, one feed `FIRES` that sends each item's event straight to everyone connected to the TAK server. The event is
 * ATAK's own for the item, so every detail handler, ODMain's included, writes its detail. A release build has none:
 * the civRelease [TestFeeds] has no feed and sends nothing.
 */
internal object TestFeeds {
    private const val NAME = "FIRES"
    private const val CONTACT = "odmain-test-fires"
    private val log = PluginLog("OdMain")

    @Volatile
    private var logged = false

    /** The one test feed while Data Sync is not loaded, else none. */
    fun writable(): Set<Feed> {
        if (DataSyncFeeds.loaded()) return emptySet()
        return setOfNotNull(Feed.of(CONTACT, NAME))
    }

    /**
     * Sends the items [uids] that are on the map to everyone connected, when [feed] is the test feed; false for any
     * other feed. An item gone, or one ATAK makes no event of, is skipped. Logs the use once per run, nothing of the items.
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
        for (uid in uids) {
            val item = root.deepFindUID(uid) ?: continue
            val event = CotEventFactory.createCotEvent(item) ?: continue
            dispatcher.dispatchToBroadcast(event)
        }
        return true
    }
}
