package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.relevance.LabelStatus

/**
 * What TAK's latest change notice, or my feed's history, said about an item: its [feed], when the notice came or the
 * history was read (the phone's epoch milliseconds), the device that made the change, if given, and whether it left
 * the feed. A display hint, the sender's word.
 */
data class FeedTag(
    val feed: String,
    val at: Long,
    val creator: String?,
    val removed: Boolean,
)

/**
 * The feed each item was last seen in, from change notices: it labels Inbox rows and map labels and names who changed
 * my marks. It also keeps what Data Sync fetched in a catch-up, which is in a feed it does not name, someone else's
 * items this phone sent to a feed, and what my feeds' server history last said of each item, for the map labels and
 * the feed an Inbox row names. At most [cap] uids of each, the least recently used dropped. Memory only. Not thread-safe.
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

    // What my feeds' history last said of each uid, as of the read, in access order.
    private val listed = LinkedHashMap<String, FeedTag>(INITIAL, LOAD, true)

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

    /** What my feeds' history last said of [uid], as of its read. */
    fun history(uid: String): FeedTag? = listed[uid]

    /** Data Sync's catch-up fetched [uid] at [at]: it is in a feed. */
    fun caughtUp(
        uid: String,
        at: Long,
    ) {
        caught[uid] = at
        if (caught.size > cap) caught.remove(caught.keys.first())
    }

    /**
     * My feed [feed]'s history, read at [at], gave [rows], newest first: each item's newest row says whether it was in
     * [feed] then, for its map label. The server's times only order the rows. It never makes an Inbox row: [get] is the
     * notices' alone.
     */
    fun listed(
        feed: String,
        rows: List<HistoryRow>,
        at: Long,
    ) {
        for (r in rows.distinctBy { it.change.uid }) {
            val uid = r.change.uid
            listed[uid] = after(listed[uid], FeedTag(feed, at, r.change.creator, r.change.kind == ContentKind.REMOVED))
            if (listed.size > cap) listed.remove(listed.keys.first())
        }
    }

    /**
     * What the label of someone else's item [uid] says: its feed while the latest notice or my
     * feeds' history has it there, where a removal takes it out of its own feed only; in a feed, unnamed, when Data
     * Sync's catch-up fetched it since; else LOCAL, not known to be in a feed.
     */
    fun status(uid: String): LabelStatus {
        val notice = tags[uid]
        val history = listed[uid]
        val tag =
            when {
                notice == null || history == null -> notice ?: history
                notice.at > history.at -> after(history, notice)
                else -> after(notice, history)
            }
        val caughtAt = caught[uid]
        return when {
            tag != null && !tag.removed -> LabelStatus.InFeed(tag.feed)
            caughtAt != null && (tag == null || caughtAt > tag.at) -> LabelStatus.InFeed(null)
            else -> LabelStatus.Local
        }
    }

    /** The feed an Inbox row of someone else's item [uid] names: as its label says, else the one a notice took it out of. */
    fun rowFeed(uid: String): String? = (status(uid) as? LabelStatus.InFeed)?.feed ?: tags[uid]?.feed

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

        // What [old] becomes with [new], newer: an add in any feed replaces it, a removal only a tag of its own feed.
        private fun after(
            old: FeedTag?,
            new: FeedTag,
        ): FeedTag = if (old == null || !new.removed || old.removed || old.feed == new.feed) new else old
    }
}
