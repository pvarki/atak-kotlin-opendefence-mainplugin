package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.relevance.LabelStatus

/**
 * What TAK's latest change notice said about an item: its [feed], when the notice came (epoch milliseconds), the device
 * that made the change, if given, and whether it left the feed. A display hint, the sender's word.
 */
data class FeedTag(
    val feed: String,
    val at: Long,
    val creator: String?,
    val removed: Boolean,
)

/**
 * The feed each item was last seen in, from change notices: it labels Inbox rows and map labels and names who changed
 * my marks. It also keeps what Data Sync fetched in a catch-up, which is in a feed it does not name, and someone else's
 * items this phone sent to a feed. At most [cap] uids of each, the least recently used dropped. Memory only. Not
 * thread-safe.
 */
class FeedTags(
    private val cap: Int = MAX,
) {
    // In access order: the first is the least recently used.
    private val tags = LinkedHashMap<String, FeedTag>(INITIAL, LOAD, true)

    // When Data Sync's catch-up last fetched each uid, in access order.
    private val caught = LinkedHashMap<String, Long>(INITIAL, LOAD, true)

    // Someone else's items this phone handed to Data Sync for a feed, in access order: TAK's notice may never come.
    private val sent = LinkedHashMap<String, String>(INITIAL, LOAD, true)

    val size: Int get() = tags.size

    /** Tags every item [change] names, at [at]. */
    fun note(
        change: FeedChange,
        at: Long,
    ) {
        for (c in change.changes) {
            tags[c.uid] = FeedTag(change.feed, at, c.creator, c.kind == ContentKind.REMOVED)
            sent.remove(c.uid) // the notice has the last word
            if (tags.size > cap) tags.remove(tags.keys.first())
        }
    }

    operator fun get(uid: String): FeedTag? = tags[uid]

    /** Data Sync's catch-up fetched [uid] at [at]: it is in a feed. */
    fun caughtUp(
        uid: String,
        at: Long,
    ) {
        caught[uid] = at
        if (caught.size > cap) caught.remove(caught.keys.first())
    }

    /**
     * What the label of someone else's item [uid] says (owner, 2026-10-18): its feed while the latest notice has it
     * there; in a feed, unnamed, when Data Sync's catch-up fetched it since; else LOCAL, not known to be in a feed.
     */
    fun status(uid: String): LabelStatus {
        val tag = tags[uid]
        val caughtAt = caught[uid]
        return when {
            tag != null && !tag.removed -> LabelStatus.InFeed(tag.feed)
            caughtAt != null && (tag == null || caughtAt > tag.at) -> LabelStatus.InFeed(null)
            else -> LabelStatus.Local
        }
    }

    /** This phone handed someone else's item [uid] to Data Sync for [feed]: its label waits for TAK's notice. */
    fun sent(
        uid: String,
        feed: String,
    ) {
        sent[uid] = feed
        if (sent.size > cap) sent.remove(sent.keys.first())
    }

    /**
     * The feed someone else's item [uid] is in, for Send to…, which sends it to one feed only: as its label says, or as
     * this phone sent it there. Null while it is LOCAL.
     */
    fun feedOf(uid: String): LabelStatus.InFeed? = status(uid) as? LabelStatus.InFeed ?: sent[uid]?.let { LabelStatus.InFeed(it) }

    /** The feeds tagged, the most recent first, at most [max]. */
    fun feeds(max: Int): List<String> =
        tags.values
            .sortedByDescending { it.at }
            .map { it.feed }
            .distinct()
            .take(max)

    companion object {
        const val MAX = 2_000
        private const val INITIAL = 16
        private const val LOAD = 0.75f
    }
}
