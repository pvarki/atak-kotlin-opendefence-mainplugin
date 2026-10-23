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

/** Why nothing that came directly reached the [SeenLog] for a while. */
enum class GapKind(
    internal val wire: String,
) {
    /** ODMain did not run. */
    ATAK_OFF("A"),

    /** No TAK server was connected. */
    OFFLINE("O"),
}

/** A span, [from] to [to] epoch milliseconds, in which nothing that came directly reached the [SeenLog], for [kind]. */
data class SeenGap(
    val from: Long,
    val to: Long,
    val kind: GapKind,
) {
    init {
        require(from in 0 until to) { "a span" }
    }
}

/**
 * The seen log: what TAK Server cannot give and a restart must not lose. Those are the marks others
 * sent that reached this phone directly, not through a feed, for the last 7 days, with their read state, title and
 * author. Feed timelines come from the server's history alone and are never kept here. It never sends or fetches
 * anything; [SeenLogText] writes it down. At rest in ODMain's private files, so on a phone that is taken, it holds the
 * titles and author callsigns of what came directly for [KEEP_MS], 7 days, at most [MAX_ENTRIES] of them. Map thread
 * only.
 *
 * - **Stamps.** An entry is stamped `max(now, last stamp)`, so a clock set back never reorders the log.
 * - **Merge.** A change of a uid within [MERGE_MS] of its latest entry, of the same kind, merges into it: 'changed ×n',
 *   at the new stamp, unread when either is.
 * - **Caps.** [MAX_ENTRIES], the oldest out first; older than [KEEP_MS] out at [tick].
 * - **Gaps.** It says what it cannot hold: [since], when this phone began to watch, and the [gaps] of at least
 *   [MIN_GAP_MS] when ODMain did not run or no TAK server was connected, at most [MAX_GAPS]; a gap that ended over
 *   [KEEP_MS] ago goes at [tick]. So its timeline never reads as all clear.
 * - **Read state.** The log owns RECEIVED's Direct rows' read state, and [ReadSet] the bands'. [FeedInbox] records its
 *   Direct rows here with their own unread, and marks both in one call, so the two agree. A removal reads the mark.
 */
class SeenLog(
    since: Long = 0L,
) {
    private val list: MutableList<SeenEntry> = ArrayList() // oldest first
    private val spans: MutableList<SeenGap> = ArrayList() // oldest first
    private var last = 0L

    /** Every entry, oldest first. */
    val entries: List<SeenEntry> get() = list

    /** The spans in which nothing that came reached it ([gap]), oldest first. */
    val gaps: List<SeenGap> get() = spans

    /** From when this phone has watched what came directly, epoch milliseconds: nothing before it is here. */
    var since: Long = since
        private set

    /**
     * When the log read back at the start was written, epoch milliseconds, or null: about when this phone last ran
     * ODMain. Feed rows newer than it arrive unread ([FeedTimeline.of]'s `since`).
     */
    var savedAt: Long? = null
        private set

    /**
     * A mark another phone sent reached this map directly at [now]: [kind] as the Inbox read it, its [cotType], its
     * [title] after its placing stamp as a row's title keeps it ([Display.label]), its [author] when [NetText] lets it
     * show in [MAX_LABEL], and [unread] unless it is a removal. The entry it made or merged into, or null for a
     * malformed uid.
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
        if (kind == SeenKind.REMOVED) markRead(setOf(uid))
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
                title?.let { Display.label(splitStamp(it).second) } ?: old?.title,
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

    /** Undoes a [markRead] of [uid]: its newest entry is unread again, unless it is a removal. */
    fun markUnread(uid: String) {
        val i = list.indexOfLast { it.uid == uid }
        if (i >= 0 && list[i].kind != SeenKind.REMOVED) list[i] = list[i].copy(read = false)
    }

    /** Drops every entry of [uid]: it turned out to be in a feed, whose history the server keeps. */
    fun forget(uid: String) {
        list.removeAll { it.uid == uid }
    }

    /** Nothing that came directly reached it from [from] to [to], for [kind]: kept when [MIN_GAP_MS] or longer. */
    fun gap(
        from: Long,
        to: Long,
        kind: GapKind,
    ) {
        if (from < 0 || to - from < MIN_GAP_MS) return
        spans.add(SeenGap(from, to, kind))
        if (spans.size > MAX_GAPS) spans.removeAt(0)
    }

    /** Drops the entries older than [KEEP_MS] at [now], and the gaps that ended before. */
    fun tick(now: Long) {
        list.removeAll { it.at < now - KEEP_MS }
        spans.removeAll { it.to < now - KEEP_MS }
    }

    /**
     * Takes [read] and [gaps] into an empty log at the start, [now], from text written at [savedAt] by a log watching
     * [since]: the newest [MAX_ENTRIES] and [MAX_GAPS], and ODMain off from [savedAt] to now. Text written over
     * [KEEP_MS] ago watches from now. How many it dropped.
     */
    internal fun restore(
        read: List<SeenEntry>,
        gaps: List<SeenGap>,
        savedAt: Long,
        since: Long,
        now: Long,
    ): Int {
        val kept = read.sortedBy { it.at }.takeLast(MAX_ENTRIES)
        list += kept
        last = kept.lastOrNull()?.at ?: 0L
        val held = gaps.sortedBy { it.to }.takeLast(MAX_GAPS)
        spans += held
        this.savedAt = savedAt
        if (savedAt >= now - KEEP_MS) {
            this.since = since.coerceIn(now - KEEP_MS, savedAt)
            gap(savedAt, now, GapKind.ATAK_OFF)
        }
        return read.size - kept.size + gaps.size - held.size
    }

    companion object {
        const val MAX_ENTRIES = 2_000
        const val MAX_COUNT = 9_999

        /** The longest title or author kept, as a row's title shows it. */
        const val MAX_LABEL = Display.MAX_TITLE
        const val MERGE_MS = 10 * 60_000L
        const val MAX_GAPS = 64

        /** The shortest gap kept: a plugin reload, or a link lost for a tick, is none. */
        const val MIN_GAP_MS = 60_000L

        /** How long it keeps what came, across restarts too: 7 days, as Timelines show. */
        const val KEEP_MS = 7 * 24 * 60 * 60_000L
    }
}
