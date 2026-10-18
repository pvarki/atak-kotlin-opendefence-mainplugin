package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.item.isCotType
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.item.splitStamp

/** What the seen log records of a mark. */
enum class SeenKind(
    internal val wire: String,
) {
    NEW("N"),
    CHANGED("C"),

    /** Always read. */
    REMOVED("R"),
}

/**
 * One entry of the [SeenLog]: a mark someone else sent that reached this phone directly. [at] is the phone's time of its
 * latest change, epoch milliseconds, and [count] the changes of its kind merged in. Its CoT type, [title] and [author]
 * (the callsign the author resolved to) are the sender's word; [title] and [author] passed [NetText] and are at most
 * [SeenLog.MAX_LABEL] characters. [toString] holds no uid or name: an entry is never logged.
 */
data class SeenEntry(
    val at: Long,
    val kind: SeenKind,
    val uid: String,
    val cotType: String? = null,
    val title: String? = null,
    val author: String? = null,
    val read: Boolean = true,
    val count: Int = 1,
) {
    init {
        require(at >= 0 && count in 1..SeenLog.MAX_COUNT && isUid(uid)) { "a time, a count and a uid" }
        require(read || kind != SeenKind.REMOVED) { "a removal is read" }
        require(cotType == null || isCotType(cotType)) { "a CoT type" }
        require(title == null || NetText.isText(title, SeenLog.MAX_LABEL)) { "a title" }
        require(author == null || NetText.isText(author, SeenLog.MAX_LABEL)) { "an author" }
    }

    override fun toString(): String = "SeenEntry(kind=$kind, count=$count, read=$read)"
}

/**
 * The seen log (owner decision D-B): what TAK Server cannot give and a restart must not lose. Those are the marks others
 * sent that reached this phone directly, not through a feed, for the last 24 h, with their read state, title and
 * author. Feed timelines come from the server's history alone and are never kept here. It never sends or fetches
 * anything; [SeenLogText] writes it down. Map thread only.
 *
 * - **Stamps.** An entry is stamped `max(now, last stamp)`, so a clock set back never reorders the log.
 * - **Merge.** A change of a uid within [MERGE_MS] of its latest entry, of the same kind, merges into it: 'changed ×n',
 *   at the new stamp, unread when either is.
 * - **Caps.** [MAX_ENTRIES], the oldest out first; older than 24 h out at [tick].
 * - **Read state.** The log owns RECEIVED's Direct rows' read state, and [ReadSet] the bands'. `:app` marks both in its
 *   one mark-read path (SightingWatcher.markRead), and gives [arrived] the Inbox's own unread for the mark, so the two
 *   agree.
 */
class SeenLog {
    private val list: MutableList<SeenEntry> = ArrayList() // oldest first
    private var last = 0L

    /** Every entry, oldest first. */
    val entries: List<SeenEntry> get() = list

    /**
     * When the log read back at the start was written, epoch milliseconds, or null: about when this phone last ran
     * ODMain. Feed rows newer than it arrive unread ([FeedTimeline.of]'s `since`).
     */
    var savedAt: Long? = null
        private set

    /**
     * A mark another phone sent reached this map directly at [now]: [kind] as the Inbox read it, its [cotType], its
     * [title] after its placing stamp and its [author] when [NetText] lets each show in [MAX_LABEL] characters, and
     * [unread] unless it is a removal. The entry it made or merged into, or null for a malformed uid.
     */
    fun arrived(
        kind: SeenKind,
        uid: String,
        cotType: String?,
        title: String?,
        author: String?,
        unread: Boolean,
        now: Long,
    ): SeenEntry? {
        if (!isUid(uid)) return null
        last = maxOf(now, last)
        val i = list.indexOfLast { it.uid == uid }
        val old = list.getOrNull(i)?.takeIf { it.kind == kind && last - it.at < MERGE_MS }
        if (old != null) list.removeAt(i)
        val entry =
            SeenEntry(
                last,
                kind,
                uid,
                cotType?.takeIf(::isCotType) ?: old?.cotType,
                title?.let { NetText.shown(splitStamp(it).second, MAX_LABEL) } ?: old?.title,
                NetText.shown(author, MAX_LABEL) ?: old?.author,
                read = (old?.read ?: true) && (!unread || kind == SeenKind.REMOVED),
                count = minOf((old?.count ?: 0) + 1, MAX_COUNT),
            )
        list.add(entry)
        if (list.size > MAX_ENTRIES) list.removeAt(0)
        return entry
    }

    /** Marks every entry of [uids] read; whether any was unread. */
    fun markRead(uids: Set<String>): Boolean {
        var changed = false
        for (i in list.indices) {
            val e = list[i]
            if (!e.read && e.uid in uids) {
                list[i] = e.copy(read = true)
                changed = true
            }
        }
        return changed
    }

    /** Drops the entries older than 24 h at [now]. */
    fun tick(now: Long) {
        list.removeAll { it.at < now - DAY_MS }
    }

    /** Takes [read] into an empty log, from text written at [savedAt]: the newest [MAX_ENTRIES]; how many it dropped. */
    internal fun restore(
        read: List<SeenEntry>,
        savedAt: Long,
    ): Int {
        val kept = read.sortedBy { it.at }.takeLast(MAX_ENTRIES)
        list += kept
        last = kept.lastOrNull()?.at ?: 0L
        this.savedAt = savedAt
        return read.size - kept.size
    }

    companion object {
        const val MAX_ENTRIES = 2_000
        const val MAX_COUNT = 9_999

        /** The longest title or author kept, as a row's title shows it. */
        const val MAX_LABEL = Display.MAX_TITLE
        const val MERGE_MS = 10 * 60_000L
        const val DAY_MS = 24 * 60 * 60_000L
    }
}
