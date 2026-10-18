package fi.opendefence.atak.main.core.send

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
 * The feed each item was last seen in, from change notices: it labels Inbox rows and names who changed my marks. At most
 * [cap] uids, the least recently used dropped. Memory only. Not thread-safe.
 */
class FeedTags(
    private val cap: Int = MAX,
) {
    // In access order: the first is the least recently used.
    private val tags = LinkedHashMap<String, FeedTag>(INITIAL, LOAD, true)

    val size: Int get() = tags.size

    /** Tags every item [change] names, at [at]. */
    fun note(
        change: FeedChange,
        at: Long,
    ) {
        for (c in change.changes) {
            tags[c.uid] = FeedTag(change.feed, at, c.creator, c.kind == ContentKind.REMOVED)
            if (tags.size > cap) tags.remove(tags.keys.first())
        }
    }

    operator fun get(uid: String): FeedTag? = tags[uid]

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
