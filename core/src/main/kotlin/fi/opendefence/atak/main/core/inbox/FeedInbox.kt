package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.item.Remarks
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.relevance.distanceMeters

/** What last happened to an item that came through a feed. */
enum class FeedEdit {
    ADDED,

    /** A material edit: moved over [FeedInbox.MOVED_M], or another type, identity, state or description. */
    CHANGED,

    /** Gone from the map: greyed for [FeedInbox.KEEP_GONE_MS]. */
    REMOVED,
}

/** An item that came through a feed: its latest copy and description, and where its row stands. */
data class FeedItem(
    val sighting: Sighting,
    /** Its description, cleaned, without the DTG its remarks may start with ([Remarks.split]); shown as plain text. */
    val remarks: String?,
    val edit: FeedEdit,
    val unread: Boolean,
    /** The last material change, epoch milliseconds: rows list newest first by it. */
    val since: Long,
    /** It arrived in a catch-up after offline time: folded into one quiet line. */
    val caughtUp: Boolean,
    val goneAt: Long? = null,
    /** The copy at its last material change, which the next copy is measured against, so slow drift still counts. */
    internal val baseline: Sighting = sighting,
    internal val baseRemarks: String? = remarks,
) {
    val key: String get() = sighting.uid
}

/** What someone else did to a mark of mine, for FOR YOU. */
enum class MineKind {
    CHANGED,
    REMOVED,

    /** ATAK's own tools removed a mark I sent to roles here only: the phones keep it, and Remove from them too is offered. */
    REMOVED_HERE_ONLY,
}

/**
 * A FOR YOU row about my mark [uid]: its name after its placing stamp, [title], when NetText lets it show; the feed and
 * the device uid the latest change notice named (hints); and the roles it went to, for 'Remove from HQ too'.
 */
data class MineNotice(
    val kind: MineKind,
    val uid: String,
    val title: String?,
    val feed: String?,
    val by: String?,
    val roles: List<String> = emptyList(),
    val unread: Boolean = true,
    val at: Long,
) {
    init {
        require(isUid(uid) && (by == null || isUid(by))) { "uids" }
        require(title == null || ConfigText.isText(title, MAX_TITLE)) { "a title" }
        require(feed == null || ConfigText.isText(feed, MAX_TITLE)) { "a feed name" }
    }

    private companion object {
        const val MAX_TITLE = 64
    }
}

/**
 * What arrived through feeds, beside the Inbox's enemy bands: rows under FROM FEEDS, the catch-up fold, and FOR YOU's
 * notices about my marks. An item counts once a change notice tagged it, or it came in a catch-up; a copy that arrives
 * before its notice waits [PENDING_MS] for it. Enemy marks the Inbox lists in a band are left out of FROM FEEDS. A
 * single-threaded state machine on the map's thread; it never sends anything.
 */
class FeedInbox {
    private val items = LinkedHashMap<String, FeedItem>()
    private val pending = LinkedHashMap<String, Pair<FeedItem, Long>>()
    private val mine = LinkedHashMap<String, MineNotice>()

    /**
     * A copy [s] of an item from the server at [now], with its [remarks]: [tagged] when a change notice named its feed,
     * [catchUp] when Data Sync fetched it after offline time. New is unread, unless caught up; a material edit is unread
     * again; anything else is silent.
     */
    fun seen(
        s: Sighting,
        remarks: String?,
        tagged: Boolean,
        catchUp: Boolean,
        now: Long,
    ): Change {
        if (!isUid(s.uid) || !s.shape.valid) return Change.IGNORED
        val text = Remarks.split(remarks).second
        val old = items[s.uid]?.takeIf { it.edit != FeedEdit.REMOVED }
        if (old == null && !tagged && !catchUp) {
            pending.remove(s.uid)
            pending[s.uid] = FeedItem(s, text, FeedEdit.ADDED, true, now, false) to now
            while (pending.size > MAX_PENDING) pending.remove(pending.keys.first())
            return Change.IGNORED
        }
        if (old == null) return add(FeedItem(s, text, FeedEdit.ADDED, !catchUp, now, catchUp))
        if (!material(old.baseline, old.baseRemarks, s, text)) {
            items[s.uid] = old.copy(sighting = s, remarks = text)
            return Change.SILENT
        }
        items[s.uid] = FeedItem(s, text, FeedEdit.CHANGED, !catchUp, now, old.caughtUp && catchUp)
        return if (catchUp) Change.SILENT else Change.ESCALATED
    }

    /** A change notice named the feed of [uid] at [now]: a copy waiting for it becomes a row. */
    fun tagged(
        uid: String,
        now: Long,
    ): Change {
        val (item, at) = pending.remove(uid) ?: return Change.IGNORED
        if (now - at !in 0 until PENDING_MS) return Change.IGNORED
        return add(item.copy(since = now))
    }

    /** [uid] left the map at [now]: its row is greyed, off the unread, for [KEEP_GONE_MS]. */
    fun removed(
        uid: String,
        now: Long,
    ): Change {
        pending.remove(uid)
        val item = items[uid]?.takeIf { it.edit != FeedEdit.REMOVED } ?: return Change.IGNORED
        items[uid] = item.copy(edit = FeedEdit.REMOVED, unread = false, goneAt = now)
        return Change.REMOVED
    }

    /** Takes FOR YOU's [notice]: one per mark, the latest; at most [MAX_MINE]. */
    fun note(notice: MineNotice): Change {
        mine.remove(notice.uid)
        mine[notice.uid] = notice
        while (mine.size > MAX_MINE) mine.remove(mine.keys.first())
        return Change.RAISED
    }

    /** The tick at [now]: removed rows go after [KEEP_GONE_MS], copies stop waiting, FOR YOU lapses after a day. */
    fun tick(now: Long) {
        items.values.removeAll { it.goneAt != null && now - it.goneAt !in 0 until KEEP_GONE_MS }
        pending.values.removeAll { now - it.second !in 0 until PENDING_MS }
        mine.values.removeAll { now - it.at !in 0 until MINE_MS }
    }

    /** Marks [keys] read, rows and notices alike; whether anything changed. */
    fun markRead(keys: Collection<String>): Boolean {
        var changed = false
        for (key in keys) {
            val item = items[key]
            if (item != null && item.unread) {
                items[key] = item.copy(unread = false)
                changed = true
            }
            val notice = mine[key]
            if (notice != null && notice.unread) {
                mine[key] = notice.copy(unread = false)
                changed = true
            }
        }
        return changed
    }

    /** FROM FEEDS, newest first: every row not caught up, except the enemy marks the Inbox [listed] in a band. */
    fun rows(listed: Set<String>): List<FeedItem> =
        items.values.filter { !it.caughtUp && it.key !in listed }.sortedByDescending { it.since }

    /** The catch-up fold, 'Caught up from feeds · n', newest first. */
    fun caughtUp(): List<FeedItem> = items.values.filter { it.caughtUp }.sortedByDescending { it.since }

    /** FOR YOU's notices about my marks, newest first. */
    fun mine(): List<MineNotice> = mine.values.sortedByDescending { it.at }

    /** Whether [change] to [key] offers the gate a feed alert: new or materially changed, live and unread. */
    fun alert(
        key: String,
        change: Change,
    ): Level? = Level.FEED.takeIf { (change == Change.RAISED || change == Change.ESCALATED) && items[key]?.unread == true }

    private fun add(item: FeedItem): Change {
        items.remove(item.key)
        items[item.key] = item
        while (items.size > MAX_ROWS) items.remove(items.values.minWith(EVICT).key)
        return if (item.caughtUp) Change.SILENT else Change.RAISED
    }

    companion object {
        const val MAX_ROWS = 200
        const val MAX_MINE = 50
        const val MAX_PENDING = 64
        const val PENDING_MS = 30_000L
        const val KEEP_GONE_MS = 10 * 60_000L
        const val MINE_MS = 24 * 60 * 60_000L

        /** A move longer than this is a material edit. */
        const val MOVED_M = 50.0

        // Removed rows first, then read ones, each oldest first.
        private val EVICT = compareBy<FeedItem>({ it.edit != FeedEdit.REMOVED }, { it.unread }, { it.since })

        /**
         * Whether [new] is a material edit of [old]: moved over [MOVED_M], or another type, code, identity, state or
         * description. Anything less never brings a row back unread.
         */
        fun material(
            old: Sighting,
            oldRemarks: String?,
            new: Sighting,
            newRemarks: String?,
        ): Boolean {
            val a = old.points.first()
            val b = new.points.first()
            return distanceMeters(a.lat, a.lon, b.lat, b.lon) > MOVED_M || old.cotType != new.cotType || old.sidc != new.sidc ||
                old.identity != new.identity || old.status != new.status || Remarks.value(oldRemarks) != Remarks.value(newRemarks)
        }
    }
}
