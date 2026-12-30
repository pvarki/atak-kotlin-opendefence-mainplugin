package fi.opendefence.atak.main.send

import android.content.Intent
import com.atakmap.android.contact.Contacts
import com.atakmap.android.contact.IndividualContact
import com.atakmap.android.contact.IpConnector
import com.atakmap.android.cot.CotMapComponent
import com.atakmap.android.ipc.AtakBroadcast
import fi.opendefence.atak.main.core.send.Feed
import fi.opendefence.atak.main.core.send.TimelineLink

/**
 * The feeds Data Sync lets this user write, as it lists them among ATAK's contacts ([writable]): one contact per feed it
 * holds whose role can write, with an IP connector whose send intent is exactly Data Sync's SEND_TO_MISSION. A feed this
 * device left keeps its contact, and TAK keeps listing this device as its subscriber, so nothing read says it was left:
 * a send that TAK's change notice did not confirm marks the feed ([FeedReach]) until a notice from it comes. The
 * contacts are read in-process at each call; names and uids are checked by `:core`'s Feed, and a contact that fails is
 * left out.
 * Only Data Sync's own documented intents go out, with the extras its receiver reads (Data Sync 3.7.4);
 * SHOW_TIMELINE's are those of Data Sync's own calls to it.
 */
internal object DataSyncFeeds {
    /** Data Sync's own action on each of its feed contacts, as ATAK's contact list sends it. */
    const val SEND_TO_MISSION = "com.atakmap.android.datasync.SEND_TO_MISSION"

    // Data Sync's own feed list, a screen only.
    private const val SHOW_MISSIONS = "com.atakmap.android.datasync.SHOW_MISSIONS"

    // Data Sync's own timeline, a screen only: never with showAvailableUIDs, which starts downloads.
    private const val SHOW_TIMELINE = "com.atakmap.android.datasync.timeline.SHOW_TIMELINE"
    private const val MISSION = "mission"
    private const val ITEM = "item"
    private const val SCROLL_TOP = "scrollTop"

    // The uid of Data Sync's own group of feed contacts: whether Data Sync is loaded, only to say so.
    private const val GROUP = "DataSyncMissionsList"
    private const val CONTACT = "contactUID"
    private const val TARGET = "targetUID"
    private const val TARGETS = "targetsUID"
    private const val QUIET = "quiet"

    /**
     * Data Sync's writable feeds now, and the debug builds' test feed, whatever TAK says of them; empty when it lists
     * none or is not loaded.
     */
    fun writable(): Set<Feed> = dataSyncFeeds() + TestFeeds.writable()

    /**
     * Whether a send to [feed] goes now: a TAK server that holds the feed is connected ([serverUp]), as Data Sync drops a
     * send made while it is not, or the debug builds' test feed goes over the mesh. Else a request, an answer or a mark
     * is held for one.
     */
    fun live(feed: Feed): Boolean = serverUp(feed) || feed in TestFeeds.writable()

    /**
     * Whether a connected TAK server holds [feed]: one at the feed's host, or any when its contact uid shows none
     * ([Feed.serverUp]). With two servers connected, one being up says nothing of a feed on the other.
     */
    fun serverUp(feed: Feed): Boolean =
        feed.serverUp(
            CotMapComponent
                .getInstance()
                ?.servers
                .orEmpty()
                .filter { it?.isConnected == true }
                .map { it?.connectString.orEmpty() },
        )

    private fun dataSyncFeeds(): Set<Feed> {
        val contacts = Contacts.getInstance() ?: return emptySet()
        // Every contact, never getAllIndividualContactUuids: its filter skips Data Sync's feed contacts (ATAK-NOTES.md).
        return contacts.allContacts
            .filterIsInstance<IndividualContact>()
            .mapNotNullTo(HashSet()) { contact ->
                val ip = contact.getConnector(IpConnector.CONNECTOR_TYPE) as? IpConnector
                // getUid, never the deprecated getUID.
                if (ip?.sendIntent == SEND_TO_MISSION) Feed.of(contact.getUid(), contact.name) else null
            }
    }

    /** Whether Data Sync is loaded on this phone: its group of feed contacts is there. Whether its words and controls show. */
    fun loaded(): Boolean = Contacts.getInstance()?.getContactByUuid(GROUP) != null

    /**
     * Hands the items [uids], my marks or someone else's item, already on this map, to Data Sync for [feed], exactly as
     * ATAK's contact list does: Data Sync picks the server, sends large content as a package and tracks each item. With
     * no TAK server connected it drops the send, and ATAK asks the user to set one up (ATAK-NOTES.md). Quiet: no Data
     * Sync dialog. True when the debug builds' [TestFeeds] took the items, which no change notice ever confirms; false
     * when Data Sync has them, or [uids] is empty.
     */
    fun send(
        feed: Feed,
        uids: List<String>,
    ): Boolean {
        if (uids.isEmpty()) return false
        if (TestFeeds.send(feed, uids)) return true
        val intent = Intent(SEND_TO_MISSION).putExtra(CONTACT, feed.contactUid).putExtra(QUIET, true)
        if (uids.size == 1) intent.putExtra(TARGET, uids[0]) else intent.putExtra(TARGETS, uids.toTypedArray())
        AtakBroadcast.getInstance().sendBroadcast(intent)
        return false
    }

    /** Opens Data Sync's own list of feeds, where the user subscribes. */
    fun showFeeds() = AtakBroadcast.getInstance().sendBroadcast(Intent(SHOW_MISSIONS))

    /**
     * Opens Data Sync's own timeline, full screen and in English ([TimelineLink]): of [feed] on the TAK [server], when
     * known, if Data Sync lets this user write it, else of every feed; at the item [item], else at the top. Data Sync
     * opens its timeline by default from then on.
     */
    fun showTimeline(
        feed: String,
        server: String?,
        item: String?,
    ) {
        val link = TimelineLink.of(feed, server, writable(), item)
        val intent = Intent(SHOW_TIMELINE).putExtra(MISSION, link.mission)
        if (link.item != null) intent.putExtra(ITEM, link.item) else intent.putExtra(SCROLL_TOP, true)
        AtakBroadcast.getInstance().sendBroadcast(intent)
    }
}
