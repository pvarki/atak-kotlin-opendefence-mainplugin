package fi.opendefence.atak.main.send

import android.content.Intent
import com.atakmap.android.contact.Contacts
import com.atakmap.android.contact.IpConnector
import com.atakmap.android.ipc.AtakBroadcast
import fi.opendefence.atak.main.core.send.Feed

/**
 * The feeds Data Sync lets this user write, as it lists them among ATAK's contacts: one contact per subscribed feed
 * whose role can write, with an IP connector whose send intent is exactly Data Sync's SEND_TO_MISSION. Read in-process
 * and never cached (owner decision 5); names and uids are checked by `:core`'s Feed, and a contact that fails is left out.
 * Only Data Sync's own documented intents go out, with the extras its receiver reads (research, Data Sync 3.7.4).
 */
internal object DataSyncFeeds {
    /** Data Sync's own action on each of its feed contacts, as ATAK's contact list sends it. */
    const val SEND_TO_MISSION = "com.atakmap.android.datasync.SEND_TO_MISSION"

    // Data Sync's own feed list, a screen only.
    private const val SHOW_MISSIONS = "com.atakmap.android.datasync.SHOW_MISSIONS"

    // The uid of Data Sync's own group of feed contacts: whether Data Sync is loaded, only to say so.
    private const val GROUP = "DataSyncMissionsList"
    private const val CONTACT = "contactUID"
    private const val TARGET = "targetUID"
    private const val TARGETS = "targetsUID"
    private const val QUIET = "quiet"

    /** Data Sync's writable feeds now; empty when it lists none or is not loaded. */
    fun writable(): Set<Feed> {
        val contacts = Contacts.getInstance() ?: return emptySet()
        return contacts
            .getIndividualContactsByUuid(contacts.allIndividualContactUuids)
            .filterNotNull()
            .mapNotNullTo(HashSet()) { contact ->
                val ip = contact.getConnector(IpConnector.CONNECTOR_TYPE) as? IpConnector
                // getUid, never the deprecated getUID.
                if (ip?.sendIntent == SEND_TO_MISSION) Feed.of(contact.getUid(), contact.name) else null
            }
    }

    /** Whether Data Sync is loaded on this phone: its group of feed contacts is there. A hint for the words only. */
    fun loaded(): Boolean = Contacts.getInstance()?.getContactByUuid(GROUP) != null

    /**
     * Hands the items [uids], my marks or someone else's item, already on this map, to Data Sync for [feed], exactly as
     * ATAK's contact list does: Data Sync picks the server, sends large content as a package, queues while offline and
     * tracks each item. Quiet: no Data Sync dialog.
     */
    fun send(
        feed: Feed,
        uids: List<String>,
    ) {
        if (uids.isEmpty()) return
        val intent = Intent(SEND_TO_MISSION).putExtra(CONTACT, feed.contactUid).putExtra(QUIET, true)
        if (uids.size == 1) intent.putExtra(TARGET, uids[0]) else intent.putExtra(TARGETS, uids.toTypedArray())
        AtakBroadcast.getInstance().sendBroadcast(intent)
    }

    /** Opens Data Sync's own list of feeds, where the user subscribes. */
    fun showFeeds() = AtakBroadcast.getInstance().sendBroadcast(Intent(SHOW_MISSIONS))
}
