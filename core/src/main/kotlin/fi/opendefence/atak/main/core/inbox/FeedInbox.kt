package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.item.Remarks
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.relevance.Freshness
import fi.opendefence.atak.main.core.relevance.distanceMeters
import fi.opendefence.atak.main.core.relevance.freshness

/** What last happened to an item that came through a feed. */
enum class FeedEdit {
    ADDED,

    /** A material edit ([FeedInbox.material]): moved over [FeedInbox.MOVED_M], or another symbol code or count. */
    CHANGED,

    /** Gone from the map: greyed for [FeedInbox.KEEP_GONE_MS]. */
    REMOVED,
}

/** An item someone else sent, through a feed or directly: its latest copy and description, and where its row stands. */
data class FeedItem(
    val sighting: Sighting,
    /** Its description, cleaned, without the date-time group its remarks may start with ([Remarks.split]); plain text. */
    val remarks: String?,
    val edit: FeedEdit,
    val unread: Boolean,
    /** The last material change, epoch milliseconds: rows list newest first by it. */
    val since: Long,
    /**
     * It arrived in a catch-up after offline time, and my feeds' history did not show this device alone adding it: folded
     * into one quiet line.
     */
    val caughtUp: Boolean,
    val goneAt: Long? = null,
    /** No notice or map label named its feed when its copy's wait ended: it came directly, until one names it. */
    val direct: Boolean = false,
    /** What its copy says of who wrote it, for [author]. */
    internal val facts: AuthorFacts? = null,
    /** The copy at its last material change, which the next copy is measured against, so slow drift still counts. */
    internal val baseline: Sighting = sighting,
    /** Removed, the row as it stood before: a copy back unchanged puts it back. */
    internal val before: FeedItem? = null,
    /** When its last material change began: with the copy its wait for a notice started from, if it waited. */
    internal val began: Long = since,
    /**
     * How old its observation was as its copy first reached this phone, milliseconds: kept through later changes. Zero
     * for a row read back unread at start, which only a mark that came fresh is.
     */
    internal val arrivedAge: Long = since - sighting.time,
) {
    val key: String get() = sighting.uid

    /** Who wrote it ([Author.of]), as its copy says; not known without [facts]. */
    val author: Author get() = facts?.let { Author.of(it.copy(fromFeed = !direct)) } ?: Author(Author.How.NONE)
}

/** What someone else did to a mark of mine, for FOR YOU. */
enum class MineKind {
    CHANGED,
    REMOVED,

    /** ATAK's own tools removed a mark I sent to roles here only: the phones keep it, and Remove from them too is offered. */
    REMOVED_HERE_ONLY,

    /**
     * A feed of my marks was deleted from the TAK server: one row for the feed, with how many of my marks went with it
     * ([MineNotice.count]).
     */
    FEED_GONE,
}

/**
 * A FOR YOU row about my mark [uid]: its name after its placing stamp, [title], when NetText lets it show; the feed and
 * the device uid the latest change notice named (hints); and the roles it went to, for 'Remove from HQ too'. [count] is
 * how many marks it is about.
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
    val count: Int = 1,
) {
    init {
        require(count >= 1) { "a count" }
        require(isUid(uid) && (by == null || isUid(by))) { "uids" }
        require(title == null || ConfigText.isText(title, MAX_TITLE)) { "a title" }
        require(feed == null || ConfigText.isText(feed, MAX_TITLE)) { "a feed name" }
    }

    private companion object {
        const val MAX_TITLE = 64
    }
}

/**
 * What others sent that reached this map, beside the Inbox's enemy bands: the rows under Received, the catch-up fold,
 * and FOR YOU's notices about my marks. `:app` hands in only marks someone placed ([Incoming]).
 *
 * - **Source.** A copy waits [PENDING_MS] for a change notice naming its feed: with one, it is a row of that feed; with
 *   none, it is in the feed its map label names, or else it came directly. A later notice, a catch-up or the label
 *   moves a direct row to its feed. At most [MAX_PENDING] copies wait; one more drops the oldest, counted, [overflowed].
 * - **A catch-up waits for the history.** A copy that would make a caught-up row, Data Sync's after offline time or a
 *   notice's about an item on the map since before, is held instead ([waiting]) until [settle] hears from my feeds'
 *   history who added it: this device alone, every add of it naming this device, and the copy is dropped, no row; an
 *   add naming another device or none, and it folds quietly into the catch-up fold. With no add read yet it folds after
 *   [CATCH_UP_MS], so only a history that holds an add and names this device in all of them hides a copy. A copy of an
 *   item that has a row is applied at once, whoever added it. At most [MAX_ROWS] wait; one more folds the oldest at
 *   once, if it is still a mark.
 * - **A notice needs a real copy.** An item a notice names becomes a row only when its copy is on this map, or comes
 *   within [PENDING_MS]; a notice whose copy never comes is dropped and counted, [orphans], and one whose copy is no
 *   mark is dropped uncounted ([notMark]). A removal is only ever the map's own.
 * - **Back after a removal.** A copy of an item removed less than [KEEP_GONE_MS] ago is measured against its row as it
 *   stood before ([material]): unchanged, the row is back as it was, read or not, quietly; else unread, with its alert.
 * - **Seen log.** What came directly goes into [seen], read as its row is, until it turns out to be in a feed. After a
 *   start, a row comes back from it once its mark's copy is found on the map ([restored]).
 * - **Unread over a restart.** A row from a feed left unread is kept in [unread], for the bound server; after a start
 *   it comes back unread at its time, quietly, once its mark's copy is found, as a Direct row does ([restored]).
 *
 * Enemy marks the Inbox lists in a band are left out of the rows. A single-threaded state machine on the map's thread;
 * it never sends anything.
 */
class FeedInbox(
    /** What came directly, kept for the Direct timeline: as read back at start. */
    val seen: SeenLog = SeenLog(),
    /**
     * The unread rows from a feed as read back at start ([UnreadSet]): each comes back once its mark's copy is found.
     */
    private val back: UnreadSet? = null,
) {
    private val items = LinkedHashMap<String, FeedItem>()
    private val pending = LinkedHashMap<String, Pair<FeedItem, Long>>()
    private val catching = LinkedHashMap<String, Pair<FeedItem, Long>>() // catch-up copies with no row, and when each came
    private val awaited = LinkedHashMap<String, Long>() // the uids a notice named before their copy came, and when
    private val mine = LinkedHashMap<String, MineNotice>()
    private var unseen = false // a catch-up came since the fold was last opened
    private var keptFor: String? = null // the server the rows are saved for, once one was bound
    private val oldServer = HashSet<String>() // rows held when the bound server changed: never saved for another

    /** The notices that named an item whose copy never came within [PENDING_MS]: dropped, for the AUDIT count. */
    var orphans: Int = 0
        private set

    /** The copies that stopped waiting for their notice over [MAX_PENDING]: dropped, for the AUDIT count. */
    var overflowed: Int = 0
        private set

    /** The catch-up copies of this device's own items that [settle] dropped, for the info count: no row was made. */
    var ownLeftOut: Int = 0
        private set

    /** The catch-up copies that folded with no history naming who added them: [CATCH_UP_MS] ran out, or the cap. */
    var waitedOut: Int = 0
        private set

    /** Whether the catch-up fold holds items not seen yet: one unit on the badge until it is opened. */
    val foldUnseen: Boolean get() = unseen && items.values.any { it.caughtUp }

    /**
     * A copy [s] of a mark someone else sent, at [now], with its [remarks] and [facts] of who wrote it: [tagged] when a
     * change notice named its feed just now, [catchUp] when Data Sync fetched it after offline time. A new one waits
     * for its notice, unless one came within [PENDING_MS] before it; new is unread, unless caught up, which waits for the
     * history instead ([settle]); a material edit is unread again; anything else is silent, a removed row back as it
     * was. A notice or a catch-up moves a direct row to its feed. A copy waiting for the history takes a newer catch-up
     * or a live copy that changed nothing material in its place, and a live material change makes it a live row. The
     * change is [Change.IGNORED] while a copy waits, but [Change.SILENT] when it made the cap fold the oldest waiting copy,
     * which [isMark] says is still a mark on the map; every uid is, unless told.
     */
    fun seen(
        s: Sighting,
        remarks: String?,
        tagged: Boolean,
        catchUp: Boolean,
        now: Long,
        facts: AuthorFacts? = null,
        isMark: (String) -> Boolean = { true },
    ): Change {
        if (!isUid(s.uid) || !s.shape.valid) return Change.IGNORED
        val text = Remarks.split(remarks).second
        val noticedAt = awaited.remove(s.uid)
        val noticed = tagged || (noticedAt != null && now - noticedAt in 0 until PENDING_MS)
        if (noticedAt != null && !noticed) orphans++ // its copy came too late
        val gone = items[s.uid]?.before
        val old = gone ?: items[s.uid]?.takeIf { it.edit != FeedEdit.REMOVED }
        val waited = pending.remove(s.uid)
        val holding = catching[s.uid].takeIf { old == null }
        if (holding != null) return again(holding, s, text, catchUp, now, facts)
        if (old == null && catchUp) return hold(FeedItem(s, text, FeedEdit.ADDED, false, now, true, facts = facts), now, isMark)
        if (old == null && !noticed) {
            val came = FeedItem(s, text, FeedEdit.ADDED, true, now, false, facts = facts ?: waited?.first?.facts)
            val item = waited?.let { came.copy(arrivedAge = it.first.arrivedAge) } ?: came
            pending[s.uid] = item to (waited?.second ?: now)
            while (pending.size > MAX_PENDING) {
                pending.remove(pending.keys.first())
                overflowed++
            }
            return Change.IGNORED
        }
        if (old == null) return add(FeedItem(s, text, FeedEdit.ADDED, true, now, false, facts = facts))
        val direct = old.direct && !noticed && !catchUp
        if (old.direct && !direct) seen.forget(s.uid)
        if (!material(old.baseline, s)) {
            val kept = old.copy(sighting = s, remarks = text, direct = direct, facts = facts ?: old.facts)
            items[s.uid] = kept
            if (gone != null && direct) record(if (kept.edit == FeedEdit.ADDED) SeenKind.NEW else SeenKind.CHANGED, kept, now)
            return Change.SILENT
        }
        val caughtUp = old.caughtUp && catchUp
        val changed =
            FeedItem(s, text, FeedEdit.CHANGED, !catchUp || old.unread, now, caughtUp, direct = direct, facts = facts ?: old.facts)
                .copy(arrivedAge = old.arrivedAge)
        items[s.uid] = changed
        if (caughtUp) unseen = true
        if (direct) record(SeenKind.CHANGED, changed, now)
        return if (catchUp) Change.SILENT else Change.ESCALATED
    }

    /**
     * A change notice named the feed of [uid] at [now]: a copy waiting for it becomes a row, a row that came directly
     * moves to its feed, and an item not here waits [PENDING_MS] for its copy. One whose catch-up copy waits for the
     * history is nothing new: ignored, and no orphan.
     */
    fun tagged(
        uid: String,
        now: Long,
    ): Change {
        pending.remove(uid)?.let { return add(it.first.copy(since = now, began = it.second)) }
        if (uid in catching) return Change.IGNORED
        val held = items[uid]?.takeIf { it.edit != FeedEdit.REMOVED }
        if (held == null) {
            awaited.remove(uid)
            awaited[uid] = now
            if (awaited.size > MAX_AWAITED) {
                awaited.remove(awaited.keys.first())
                orphans++
            }
            return Change.IGNORED
        }
        if (!held.direct) return Change.IGNORED
        items[uid] = held.copy(direct = false)
        seen.forget(uid)
        return Change.SILENT
    }

    /**
     * The copy of [uid] came and is no mark: a request's or an answer's point, a card a family plugin hides, or a
     * device. A notice that named it waits for it no more, and is no orphan.
     */
    fun notMark(uid: String) {
        awaited.remove(uid)
    }

    /**
     * After a start, [s], the copy on the map of a mark the [seen] log says came directly, or one [back] says was an
     * unread row from a feed, with its [remarks] and [facts] of who wrote it: a direct row comes back as the log's
     * newest entry of it left it, new or changed, read or not, at its time; a row from a feed, unread, at the time it
     * last changed. Quiet, since it came before ODMain started; not when a row or a waiting copy holds it, or that log
     * entry is its removal. A mark removed and added again arrives fresh: its arrival is the log's first entry of it
     * since that removal.
     */
    fun restored(
        s: Sighting,
        remarks: String?,
        facts: AuthorFacts? = null,
    ): Change {
        if (s.uid in items || s.uid in pending || s.uid in catching || !s.shape.valid) return Change.IGNORED
        val last = seen.entries.lastOrNull { it.uid == s.uid }
        if (last == null) {
            val since = back?.get(s.uid) ?: return Change.IGNORED
            val text = Remarks.split(remarks).second
            add(FeedItem(s, text, FeedEdit.ADDED, true, since, false, facts = facts, arrivedAge = 0))
            return Change.SILENT
        }
        if (last.kind == SeenKind.REMOVED) return Change.IGNORED
        val edit = if (last.kind == SeenKind.NEW) FeedEdit.ADDED else FeedEdit.CHANGED
        val back = FeedItem(s, Remarks.split(remarks).second, edit, !last.read, last.at, false, direct = true, facts = facts)
        // Read, it may have arrived stale: its age is that of the log's first entry of it since any removal, not of its
        // last change.
        val run = seen.entries.filter { it.uid == s.uid }
        val arrived = run.drop(run.indexOfLast { it.kind == SeenKind.REMOVED } + 1).first().at
        add(back.copy(arrivedAge = if (last.read) arrived - s.time else 0))
        return Change.SILENT
    }

    /**
     * The rows from a feed still unread, and those read back at start whose mark has not come back yet, for [server]:
     * what [UnreadSet] keeps over a restart. Direct rows are the seen log's; caught-up rows are read. Rows held when the
     * bound server changed are left out, so one server's rows are never saved under another's name: the first server
     * bound after start is no change.
     */
    fun unread(server: String): UnreadSet {
        if (server.isNotEmpty() && server != keptFor) {
            if (!keptFor.isNullOrEmpty()) {
                oldServer += items.keys
                oldServer += pending.keys
                oldServer += catching.keys
            }
            keptFor = server
        }
        oldServer.retainAll { it in items || it in pending || it in catching }
        val set = UnreadSet(server)
        back?.takeIf { it.server == server }?.let { b ->
            for (uid in b.uids) b[uid]?.let { set.add(uid, it) }
        }
        for (item in items.values) {
            if (item.unread && !item.direct && !item.caughtUp && item.key !in oldServer) set.add(item.key, item.since)
        }
        return set
    }

    /** [uid] left the map at [now]: its row is greyed, off the unread, for [KEEP_GONE_MS]. */
    fun removed(
        uid: String,
        now: Long,
    ): Change {
        pending.remove(uid)
        catching.remove(uid)
        val item = items[uid]?.takeIf { it.edit != FeedEdit.REMOVED } ?: return Change.IGNORED
        val gone = item.copy(edit = FeedEdit.REMOVED, unread = false, goneAt = now, before = item)
        items[uid] = gone
        if (item.direct) record(SeenKind.REMOVED, gone, now)
        return Change.REMOVED
    }

    /**
     * This device changed [s] on its own map, as ATAK's details editor does: a live row takes its title and symbol,
     * quietly, read or unread as it was; what the next copy is measured against stays. [Change.SILENT] when the row
     * changed, else [Change.IGNORED].
     */
    fun local(s: Sighting): Change {
        val item = items[s.uid]?.takeIf { it.edit != FeedEdit.REMOVED } ?: return Change.IGNORED
        val shown =
            item.sighting.copy(
                title = s.title,
                sidc = s.sidc,
                cotType = s.cotType,
                identity = s.identity,
                status = s.status,
                echelon = s.echelon,
                count = s.count,
            )
        if (shown == item.sighting) return Change.IGNORED
        items[s.uid] = item.copy(sighting = shown)
        return Change.SILENT
    }

    /** Takes FOR YOU's [notice]: one per mark, the latest; at most [MAX_MINE]. */
    fun note(notice: MineNotice): Change {
        mine.remove(notice.uid)
        mine[notice.uid] = notice
        while (mine.size > MAX_MINE) mine.remove(mine.keys.first())
        return Change.RAISED
    }

    /**
     * The tick at [now]: a copy whose wait for its notice is over is a row, while [isMark] says its uid is still a mark
     * on the map, not a device whose first position came before its contact: of its feed when [inFeed] says its map
     * label names one, else direct; a direct row [inFeed] now names moves to its feed; a notice whose copy never came
     * is dropped and counted; removed rows go after [KEEP_GONE_MS]; FOR YOU keeps a day, the seen log 7 days. The rows
     * it made.
     */
    fun tick(
        now: Long,
        isMark: (String) -> Boolean,
        inFeed: (String) -> Boolean,
    ): Map<String, Change> {
        items.values.removeAll { it.goneAt != null && now - it.goneAt !in 0 until KEEP_GONE_MS }
        for (item in items.values.filter { it.direct && inFeed(it.key) }) {
            items[item.key] = item.copy(direct = false, before = item.before?.copy(direct = false))
            seen.forget(item.key)
        }
        val made = LinkedHashMap<String, Change>()
        for ((uid, waited) in pending.filterValues { now - it.second !in 0 until PENDING_MS }) {
            pending.remove(uid)
            if (!isMark(uid)) continue
            val item = waited.first.copy(direct = !inFeed(uid), began = waited.second)
            made[uid] = add(item)
            if (item.direct) record(SeenKind.NEW, item, item.since)
        }
        val awaiting = awaited.size
        awaited.values.removeAll { now - it !in 0 until PENDING_MS }
        orphans += awaiting - awaited.size
        mine.values.removeAll { now - it.at !in 0 until MINE_MS }
        seen.tick(now)
        return made
    }

    /**
     * The catch-up copies that wait for my feeds' history, at [now], settled by [ownAdds], what that history says so far
     * of each uid ([MyFeeds.ownAdds]): true when every add of it names this device, false when any names another device
     * or none, absent when no add of it is read. A copy this device alone added is dropped, counted, [ownLeftOut]; one
     * with an add by another device or none becomes a caught-up row, quiet, at the time it came, while [isMark] says its
     * uid is still a mark on the map; one with no add read waits [CATCH_UP_MS] and then becomes a row as well, counted,
     * [waitedOut]; a clock set back ends that wait. The rows it made.
     */
    fun settle(
        now: Long,
        isMark: (String) -> Boolean,
        ownAdds: Map<String, Boolean>,
    ): Map<String, Change> {
        val made = LinkedHashMap<String, Change>()
        for ((uid, waited) in catching.entries.toList()) {
            val (item, came) = waited
            val own = ownAdds[uid]
            if (own == null && now - came in 0 until CATCH_UP_MS) continue
            catching.remove(uid)
            if (own == true) {
                ownLeftOut++
                continue
            }
            if (!isMark(uid)) continue
            if (own == null) waitedOut++
            made[uid] = add(item.copy(since = came, began = came))
        }
        return made
    }

    /** Marks [keys] read, rows, notices and the seen log alike; whether anything changed. */
    fun markRead(keys: Collection<String>): Boolean {
        var changed = seen.markRead(keys.toSet())
        for (key in keys) {
            val item = items[key]
            if (item != null && (item.unread || item.before?.unread == true)) {
                items[key] = item.copy(unread = false, before = item.before?.copy(unread = false))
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

    /** Undoes a [markRead] of RECEIVED's rows [keys]: those still live are unread again, in the seen log too. */
    fun markUnread(keys: Collection<String>) {
        for (key in keys) {
            val item = items[key]?.takeIf { it.edit != FeedEdit.REMOVED && !it.unread } ?: continue
            items[key] = item.copy(unread = true)
            if (item.direct) seen.markUnread(key)
        }
    }

    /** The catch-up fold was opened: its unit leaves the badge. Whether it was there. */
    fun foldOpened(): Boolean = foldUnseen.also { unseen = false }

    /** Received, newest first: every row not caught up, except the enemy marks the Inbox [listed] in a band. */
    fun rows(listed: Set<String>): List<FeedItem> =
        items.values.filter { !it.caughtUp && it.key !in listed }.sortedByDescending { it.since }

    /** The keys of every row, [rows] and [caughtUp], in no order, as a copy. */
    fun keys(): Set<String> = HashSet(items.keys)

    /** The catch-up fold, 'Caught up from feeds (n)', newest first. */
    fun caughtUp(): List<FeedItem> = items.values.filter { it.caughtUp }.sortedByDescending { it.since }

    /** FOR YOU's notices about my marks, newest first. */
    fun mine(): List<MineNotice> = mine.values.sortedByDescending { it.at }

    /** The row of [key], live, removed or caught up; null when none. */
    operator fun get(key: String): FeedItem? = items[key]

    /** Whether it holds [uid]: a row, live, removed or caught up, or a copy waiting for its notice or for the history. */
    operator fun contains(uid: String): Boolean = uid in items || uid in pending || uid in catching

    /** The uids whose catch-up copies wait for my feeds' history ([settle]): no row yet, so not in [keys], as a copy. */
    fun waiting(): Set<String> = HashSet(catching.keys)

    /**
     * Whether [change] to [key] at [now] offers the gate a feed alert: new or materially changed, live and unread, from a
     * feed or, once its wait is over, directly; never for an observation already stale by [lifetime], as its map label
     * tells it ([freshness]), which still lists, unread. Nor when a band raised its own alert for this change: its last
     * one, [bandAlert] ([Inbox.alerted]), came between the copy the change began with, less [IMPORT_LAG_MS], and [now].
     * One alert per change.
     */
    fun alert(
        key: String,
        change: Change,
        now: Long,
        lifetime: Long,
        bandAlert: Long? = null,
    ): Level? {
        if (change != Change.RAISED && change != Change.ESCALATED) return null
        val item = items[key]?.takeIf { it.unread } ?: return null
        if (bandAlert != null && bandAlert in item.began - IMPORT_LAG_MS..now) return null
        val s = item.sighting
        return Level.FEED.takeIf { freshness(s.cotType, s.time, now, lifetime) != Freshness.STALE }
    }

    // [item], a new catch-up copy that came at [now], waits for the history; over [MAX_ROWS] the oldest folds at once, unless
    // [isMark] says it left the map: a removal of a waiting copy is not heard, so none can grey its row.
    private fun hold(
        item: FeedItem,
        now: Long,
        isMark: (String) -> Boolean,
    ): Change {
        catching[item.key] = item to now
        var folded = false
        while (catching.size > MAX_ROWS) {
            val (oldest, came) = catching.remove(catching.keys.first()) ?: break
            if (!isMark(oldest.key)) continue
            add(oldest.copy(since = came, began = came))
            waitedOut++
            folded = true
        }
        return if (folded) Change.SILENT else Change.IGNORED
    }

    // A copy [s] of an item whose copy [held] waits, with the time it came: a live one that changed materially makes the
    // live row it would beside a row; any other takes its place, and the wait goes on from the time it began.
    private fun again(
        held: Pair<FeedItem, Long>,
        s: Sighting,
        text: String?,
        catchUp: Boolean,
        now: Long,
        facts: AuthorFacts?,
    ): Change {
        val (item, came) = held
        val changed = material(item.baseline, s)
        if (changed && !catchUp) {
            catching.remove(s.uid)
            val live = FeedItem(s, text, FeedEdit.CHANGED, true, now, false, facts = facts ?: item.facts)
            add(live.copy(arrivedAge = item.arrivedAge))
            return Change.ESCALATED
        }
        val baseline = if (changed) s else item.baseline
        catching[s.uid] = item.copy(sighting = s, remarks = text, facts = facts ?: item.facts, baseline = baseline) to came
        return Change.IGNORED
    }

    private fun add(item: FeedItem): Change {
        back?.remove(item.key) // a row holds its uid from here on, whichever way it came
        items.remove(item.key)
        items[item.key] = item
        while (items.size > MAX_ROWS) items.remove(items.values.minWith(EVICT).key)
        if (item.caughtUp) unseen = true
        return if (item.caughtUp) Change.SILENT else Change.RAISED
    }

    // [item], which came directly, in the seen log at [at]: [kind], read as its row is; a longer author's name kept cut.
    private fun record(
        kind: SeenKind,
        item: FeedItem,
        at: Long,
    ) {
        val author = item.author.byName?.let { Display.ellipsised(it, SeenLog.MAX_LABEL) }
        seen.arrived(kind, item.key, item.sighting.cotType, item.sighting.title, author, item.unread, at)
    }

    companion object {
        const val MAX_ROWS = 200
        const val MAX_MINE = 50
        const val MAX_PENDING = 64
        const val MAX_AWAITED = 2_000
        const val PENDING_MS = 30_000L

        /** How long a catch-up copy waits for my feeds' history to hold an add of it: a timed round and a minute. */
        const val CATCH_UP_MS = FeedPoll.POLL_MS + 60_000L

        /**
         * Whether an item ATAK took in at [updated], epoch milliseconds, is live at [now]: taken in within
         * [PENDING_MS], not on the map since before, as when a feed is copied or caught up.
         */
        fun isFresh(
            updated: Long,
            now: Long,
        ): Boolean = now - updated in 0 until PENDING_MS

        const val KEEP_GONE_MS = 10 * 60_000L
        const val MINE_MS = 24 * 60 * 60_000L

        /** ATAK adds an item to the map, which the bands take, a moment before it imports it, which Received takes. */
        internal const val IMPORT_LAG_MS = 1_000L

        /** A move longer than this is a material edit, here and in the Inbox's bands, and shows there as 'moved N m'. */
        const val MOVED_M = 50.0

        // Removed rows first, then read ones, each oldest first.
        private val EVICT = compareBy<FeedItem>({ it.edit != FeedEdit.REMOVED }, { it.unread }, { it.since })

        /**
         * Whether [new] is a material edit of [old]: moved over [MOVED_M], or another symbol code (type, code, identity,
         * state) or count, whatever its time. Anything less, a name or a description too, never brings an item back
         * unread, here or in the Inbox's bands.
         */
        fun material(
            old: Sighting,
            new: Sighting,
        ): Boolean {
            val a = old.points.first()
            val b = new.points.first()
            return distanceMeters(a.lat, a.lon, b.lat, b.lon) > MOVED_M || old.cotType != new.cotType || old.sidc != new.sidc ||
                old.identity != new.identity || old.status != new.status || old.count != new.count
        }
    }
}
