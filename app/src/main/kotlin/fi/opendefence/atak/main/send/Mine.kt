package fi.opendefence.atak.main.send

import android.os.SystemClock
import com.atakmap.android.maps.MapEvent
import com.atakmap.android.maps.MapEventDispatcher
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.PluginLog
import fi.opendefence.atak.main.core.inbox.MineNotice
import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.item.ImportFrom
import fi.opendefence.atak.main.core.send.ContentKind
import fi.opendefence.atak.main.core.send.FeedChange
import fi.opendefence.atak.main.core.send.FeedTags
import fi.opendefence.atak.main.core.send.Flush
import fi.opendefence.atak.main.core.send.ForYou
import fi.opendefence.atak.main.core.send.Leaving
import fi.opendefence.atak.main.core.send.MarkKind
import fi.opendefence.atak.main.core.send.MyMark
import fi.opendefence.atak.main.core.send.MyMarks
import fi.opendefence.atak.main.core.send.MyMarksText
import fi.opendefence.atak.main.core.send.Removal
import fi.opendefence.atak.main.core.send.RemovedBy
import fi.opendefence.atak.main.core.symbol.Identity

/** A mark, line, area or route the user put on this map: what [Mine] records. */
internal data class Placing(
    val uid: String,
    /** The placement of several items it is part of, if any. */
    val setId: String?,
    val kind: MarkKind,
    val identity: Identity,
    /** Where it was before, when its uid was on the map already: an ORBAT unit placed again. */
    val previous: Point?,
)

/**
 * The marks this phone placed and where each went (`:core`'s [MyMarks]): what makes a mark mine. Kept in ATAK's private
 * files, `odmain/my_marks.txt`, where a preference import cannot write; still read strictly, a skipped line counted in
 * AUDIT. On the map's thread only; saved after every change. A mark of mine that leaves the map other than by ODMain's
 * Undo is kept as removed: by the feed when a fresh change notice says it left the feed, else by anyone (ATAK's own
 * trash, a remote delete). FOR YOU hears of it, and of a change another device made in a feed. A removal from a feed
 * with no notice saying it left waits for a read of that feed's history sent after it ([Leaving]); one from a feed TAK
 * no longer has is one FOR YOU row for the feed. Nothing waits once stopped. One that never went to a feed stops being
 * mine once another device's live copy replaces it.
 */
internal class Mine(
    private val settings: Settings,
    private val log: PluginLog,
    /** What TAK's change notices last said about each item: who changed or removed it, a hint. */
    private val tags: FeedTags,
    /** Whether the bound TAK server is connected: a removal waits for its feed's history only then. */
    private val serverUp: () -> Boolean,
) {
    /** My marks as they stand. */
    var marks = MyMarks()
        private set

    /** Told after every change: the card and the labels follow. */
    var onChange: (() -> Unit)? = null

    /** FOR YOU's notice about a mark of mine, and whether it offers a banner: only when a fresh notice names who. */
    var onNotice: ((MineNotice, Boolean) -> Unit)? = null

    // My marks' uids, for the event threads: a copy, replaced whole after each change.
    @Volatile private var uids: Set<String> = emptySet()

    // Copies of my marks from the network that came before the change notice saying who, by uid: when and their title.
    private val waiting = LinkedHashMap<String, Pair<Long, String?>>()

    // My marks off the map that may have left their feed with no word on who: until a history read of that feed sent
    // after they went, the feed found gone, [Leaving.WAIT_MS], or stop.
    private val leaving = Leaving()

    // The map-thread work the event threads posted and that has not run yet: [stop] runs it, so no removal of a mark of
    // mine is lost, and none runs after. [stopped] is set and read under its lock, so none is added once stop took it.
    private val pending = LinkedHashSet<Later>()
    private var stopped = false

    // Its work runs once, from the map's queue or from [stop], whichever takes it out of [pending] first.
    private inner class Later(
        private val work: () -> Unit,
    ) : Runnable {
        override fun run() {
            if (synchronized(pending) { pending.remove(this) }) work()
        }
    }

    // Runs [work] on the map's thread after [delayMs]; never once stopped.
    private fun later(
        delayMs: Long,
        work: () -> Unit,
    ) {
        val later = Later(work)
        synchronized(pending) {
            if (stopped) return
            pending.add(later)
        }
        MapView.getMapView()?.postDelayed(later, delayMs)
    }

    // Map events can come on other threads: each goes to the map's thread before my marks are read.
    private val removals =
        object : MapEventDispatcher.MapEventDispatchListener {
            override fun onMapEvent(event: MapEvent) {
                val item = event.item ?: return
                val uid = item.uid?.takeIf { it in uids } ?: return
                val title = item.title
                // A little later, so a change notice that came with the removal is read first, whichever ATAK ran first.
                later(ATTRIBUTE_MS) { gone(uid, title) }
            }
        }

    // A copy of a mark of mine from the network: someone else's change, or a catch-up.
    private val imports =
        object : MapEventDispatcher.MapEventDispatchListener {
            override fun onMapEvent(event: MapEvent) {
                val item = event.item ?: return
                val uid = item.uid?.takeIf { it in uids } ?: return
                val from = event.extras?.getString(ImportFrom.KEY)?.takeIf { ImportFrom.isNetwork(it, uid) } ?: return
                val title = item.title
                later(0) { imported(uid, ImportFrom.isCatchUp(from, uid), title) }
            }
        }

    fun start() {
        synchronized(pending) { stopped = false }
        val parsed = MyMarksText.parse(settings.myMarks())
        marks = parsed.value
        if (parsed.skipped > 0) log.audit("skipped ${parsed.skipped} malformed or surplus lines of my marks")
        uids = marks.all.mapTo(HashSet()) { it.uid }
        MapView.getMapView()?.mapEventDispatcher?.apply {
            addMapEventListener(MapEvent.ITEM_REMOVED, removals)
            addMapEventListener(MapEvent.ITEM_IMPORTED, imports)
        }
    }

    fun stop() {
        MapView.getMapView()?.mapEventDispatcher?.apply {
            removeMapEventListener(MapEvent.ITEM_REMOVED, removals)
            removeMapEventListener(MapEvent.ITEM_IMPORTED, imports)
        }
        onChange = null
        onNotice = null
        // What is still waiting runs now, its changes saved; nothing posted runs after: one an event thread posts once
        // this has taken them finds itself out of [pending], and does nothing.
        val waiting =
            synchronized(pending) {
                stopped = true
                pending.toList()
            }
        waiting.forEach {
            MapView.getMapView()?.removeCallbacks(it)
            it.run()
        }
        settle(flush = Flush.ALL)
    }

    // My mark [uid], called [title], left the map, not by ODMain's Undo: gone from its group to another is not gone. With
    // no word yet on who removed it from its feed, and the bound server connected, it waits for the feed's history
    // ([leaving]), never once stopped: nothing runs later then, so it is decided now.
    private fun gone(
        uid: String,
        title: String?,
    ) {
        leaving.cancel(uid)
        if (onMap(uid)) return
        val wait = serverUp() && synchronized(pending) { !stopped }
        val removal = removal(uid, title, wait) ?: return
        if (removal.waits) {
            leaving.wait(uid, title, SystemClock.elapsedRealtime())
            later(Leaving.WAIT_MS) { settle(flush = Flush.DUE) }
        } else {
            apply(uid, removal)
        }
    }

    private fun onMap(uid: String) = MapView.getMapView()?.rootGroup?.deepFindUID(uid) != null

    private fun removal(
        uid: String,
        title: String?,
        wait: Boolean,
    ) = ForYou.removed(
        marks[uid],
        false,
        tags[uid],
        MapView.getDeviceUid().orEmpty(),
        title,
        System.currentTimeMillis(),
        tags.history(uid),
        wait,
    )

    private fun apply(
        uid: String,
        removal: Removal,
    ) {
        change { it.removed(uid, removal.by) }
        removal.notice?.let { onNotice?.invoke(it, removal.alert) }
    }

    /**
     * A round ended: [read] names my feeds whose history came, by name, with when its read was sent, and [gone] those
     * TAK no longer has, the same ([Leaving.settle]). My marks waiting in a feed gone left with it: one FOR YOU row per
     * feed, also those that leave the map after the round that found it gone. Those in a feed read by a read sent after
     * they left are decided by what it said.
     */
    fun historyRead(
        read: Map<String, Long>,
        gone: Map<String, Long>,
    ) = settle(read, gone)

    // Decides what the waiting marks of [leaving] have come to: the marks of a feed gone in one row per feed, the others
    // with what is known now. A mark back on the map is let go.
    private fun settle(
        read: Map<String, Long> = emptyMap(),
        gone: Map<String, Long> = emptyMap(),
        flush: Flush = Flush.NONE,
    ) {
        leaving.dropIf { onMap(it) }
        val settled = leaving.settle(SystemClock.elapsedRealtime(), { marks[it]?.feed?.name }, read, gone, flush)
        val now = System.currentTimeMillis()
        for ((feed, uids) in settled.gone) {
            val went = uids.filter { uid -> marks[uid] != null && change { it.removed(uid, RemovedBy.FEED) } }
            if (went.isEmpty()) continue
            val (key, count) = leaving.row(feed, went)
            onNotice?.invoke(ForYou.feedGone(key, count, feed, now), false)
        }
        for ((uid, title) in settled.decided) removal(uid, title, false)?.let { apply(uid, it) }
    }

    // My mark [uid], called [title], came in from the network: another device's change in a feed is FOR YOU's; a live
    // copy of one that never went to a feed (the same ORBAT unit placed elsewhere) is theirs now, no longer mine.
    private fun imported(
        uid: String,
        catchUp: Boolean,
        title: String?,
    ) {
        if (!catchUp && change { it.replaced(uid) }) return log.info("another device's copy replaced a mark of mine never sent")
        val me = MapView.getDeviceUid().orEmpty()
        val now = System.currentTimeMillis()
        val notice = ForYou.changed(marks[uid], true, catchUp, tags[uid], me, title, now)
        if (notice != null) return onNotice?.invoke(notice, true) ?: Unit
        if (catchUp) return
        waiting.remove(uid)
        waiting[uid] = now to title
        while (waiting.size > MAX_WAITING) waiting.remove(waiting.keys.first())
    }

    operator fun contains(uid: String): Boolean = uid in marks

    operator fun get(uid: String): MyMark? = marks[uid]

    /** The user placed a mark: it is only here. */
    fun placed(placing: Placing) {
        marks.place(placing.uid, placing.setId, placing.kind, placing.identity, System.currentTimeMillis(), placing.previous)
        changed()
    }

    /**
     * TAK's change notice [notice], from the configured server [connect], at [at]: a change this device made to a mark
     * of mine confirms it arrived in the feed, or left it. A hint: it only ever confirms what I sent or removed, and a
     * mark sent with ATAK's own Send takes the Data Sync contact of that feed.
     */
    fun noticed(
        notice: FeedChange,
        connect: String,
        at: Long,
    ) {
        val me = MapView.getDeviceUid() ?: return
        for (c in notice.changes) {
            if (c.kind == ContentKind.ADDED && c.creator != me) changedBefore(c.uid, me)
            val mark = marks[c.uid]?.takeIf { c.creator == me } ?: continue
            when (c.kind) {
                ContentKind.ADDED -> {
                    val contact = if (mark.feed == null) DataSyncFeeds.writable().firstOrNull { it.matches(connect, notice.feed) } else null
                    change { it.confirmAdded(c.uid, connect, notice.feed, at, contact) }
                }

                ContentKind.REMOVED -> {
                    change { it.confirmRemoved(c.uid, connect, notice.feed) }
                }
            }
        }
    }

    // A copy of my mark [uid] from the network came just before the notice naming another device: FOR YOU's after all.
    private fun changedBefore(
        uid: String,
        me: String,
    ) {
        val (at, title) = waiting.remove(uid) ?: return
        val now = System.currentTimeMillis()
        if (now - at !in 0..ForYou.FRESH_MS) return
        ForYou.changed(marks[uid], true, false, tags[uid], me, title, now)?.let { onNotice?.invoke(it, true) }
    }

    /** Applies [change] to my marks; saves and tells when it changed something, which it returns. */
    fun change(change: (MyMarks) -> Boolean): Boolean {
        val changed = change(marks)
        if (changed) changed()
        return changed
    }

    private fun changed() {
        settings.setMyMarks(MyMarksText.format(marks))
        uids = marks.all.mapTo(HashSet()) { it.uid }
        onChange?.invoke()
    }

    private companion object {
        const val ATTRIBUTE_MS = 2_000L
        const val MAX_WAITING = 64
    }
}
