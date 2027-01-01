package fi.opendefence.atak.main.inbox

import android.graphics.drawable.Drawable
import fi.opendefence.atak.main.core.inbox.Author
import fi.opendefence.atak.main.core.inbox.EntryKind
import fi.opendefence.atak.main.core.inbox.FeedEdit
import fi.opendefence.atak.main.core.inbox.FeedMark
import fi.opendefence.atak.main.core.inbox.FeedState
import fi.opendefence.atak.main.core.inbox.LaneFolds
import fi.opendefence.atak.main.core.inbox.MarkBy
import fi.opendefence.atak.main.core.inbox.ReceivedRow
import fi.opendefence.atak.main.core.inbox.SeenEntry
import fi.opendefence.atak.main.core.inbox.SeenKind
import fi.opendefence.atak.main.core.inbox.TimelineAxis
import fi.opendefence.atak.main.core.inbox.TimelineEntry
import fi.opendefence.atak.main.core.inbox.TimelineLanes
import fi.opendefence.atak.main.core.inbox.TimelineLine
import fi.opendefence.atak.main.core.send.HistoryRow
import fi.opendefence.atak.main.marker.Look
import fi.opendefence.atak.main.server.FeedReader

/** The words a lane, its status and its marks are made of. */
internal interface LaneWords {
    /** What a lane with no change says: 'No changes'. */
    fun noChanges(): String

    /** What a feed's lane says it does not know before its first read, where its status is not brief. */
    fun notLoaded(): String

    /** Direct's name. */
    fun direct(): String

    /** A feed's lane status over its timeline [line]: how its last read went, where that is not all of them. [empty]: it holds no mark. */
    fun status(
        state: FeedState,
        line: TimelineLine,
        empty: Boolean,
    ): String?

    /** [status] in a form short enough for a folded lane's line, if it has one. */
    fun brief(line: TimelineLine): String?

    /** What Direct's lane does not know before [time], when this phone began to watch. */
    fun before(time: Long): String

    /** An hour's [n] files' changes, in words and in few. */
    fun files(n: Int): String

    fun filesShort(n: Int): String

    /** Who added an item: 'By ALFA-2' or 'By you'. */
    fun by(by: MarkBy): String

    /** What [became] of an item, [count] times. */
    fun what(
        became: Became,
        count: Int,
    ): String

    /** What became of an item and when: 'Changed ×3, 1449', or with its full DTG on an earlier day. */
    fun changed(
        what: String,
        at: Long,
    ): String
}

/** What a lane's taps do, for the sheet that shows it. */
internal interface LaneActions {
    /** A mark was tapped: the details of [item], whose Close and go to opens the card of [uid], from the timeline [state] if any. */
    fun mark(
        item: MarkItem,
        uid: String,
        state: FeedState?,
    )

    /** A feed lane's ⓘ was tapped, its timeline's [line] being so. */
    fun feedInfo(
        state: FeedState,
        line: TimelineLine,
    )

    /** Direct's ⓘ was tapped. */
    fun directInfo()

    /** A lane was read: the Inbox's row follows. */
    fun read()
}

/**
 * The lanes of one build of Timelines, from my feeds' history and the seen log: a feed's lane with a mark for each
 * change of the time the axis reaches, Direct's with a mark for each of what came directly, as the build [stand]s.
 * Their words are [words]'. [received], with the timelines given to [index], tells who added each item. A change shown
 * unread joins [outlined], and stays outlined once read, as it follows the reads; [focusItem] in my feed [focusFeed] has
 * its marks filled. What the lanes do when tapped, [actions] does. One per build.
 */
internal class TimelineLaneBuilder(
    private val look: Look,
    private val text: InboxText,
    private val watcher: SightingWatcher,
    private val reader: FeedReader,
    private val words: LaneWords,
    private val stand: Stand,
    private val focusFeed: String?,
    private val focusItem: String?,
    private val outlined: MutableSet<String>,
    private val received: List<ReceivedRow>,
    private val actions: LaneActions,
) {
    private val seen = watcher.feeds.seen // what came directly, Direct's lane
    private var indexed: List<FeedState> = emptyList() // the timelines the lanes were built from, for who added each
    private var authorOf: (String) -> Author? = { null } // who added each item, by uid, as indexed
    private val authors = HashMap<String, String?>() // who added each item, in a pill's words, by uid, as built

    /**
     * Who added each item the lanes hold, as the Inbox gives it, from Received's rows as built and my feeds' history and
     * the timelines [states] ([SightingWatcher.authors]): one pass over their rows, so a long history stays quick.
     */
    fun index(states: List<FeedState>) {
        indexed = states
        authorOf = watcher.authors(received, states)
        authors.clear()
    }

    /** The lane of a feed not mine, read once as [state]: it joins those built, and its items' authors are indexed. */
    fun other(state: FeedState): Lane {
        index(indexed + state)
        return feedLane(state, mine = false)
    }

    /**
     * [state]'s lane: each change of the time the axis reaches a mark; its name, with how its last read went where that
     * is not all of them, that it reads older changes while it does, and where a cap or an older read left them out,
     * that it does not show them. Mine, it is read once on screen, and it unfolds to read further back while the
     * Timeline history reaches past what it holds, though it has no change.
     */
    fun feedLane(
        state: FeedState,
        mine: Boolean,
    ): Lane {
        val found = HashMap<String, Boolean>() // the map is asked for each item once
        val focused = focusItem?.takeIf { mine && state.feed.guid == focusFeed }
        val marks =
            state.timeline?.let { TimelineLanes.feed(it, stand.local, stand.now, stand.history.ms, watcher::carrier) }.orEmpty().map { m ->
                val e = m.entry
                if (e == null) {
                    files(m)
                } else {
                    val uid = e.row.change.uid
                    feedMark(m.at, e, state, focused, found.getOrPut(uid) { text.onMap(uid) })
                }
            }
        val line = state.line(reader.connected, stand.history)
        val status = words.status(state, line, marks.isEmpty())
        val shown = state.timeline?.rows.orEmpty()
        val read =
            if (mine) {
                {
                    reader.mine.read(state.feed, shown)
                    actions.read()
                }
            } else {
                null
            }
        val brief = words.brief(line)
        val back = mine && state.readsBack(stand.history)
        return Lane(
            state.feed.guid,
            state.feed.name,
            marks.any { it.unread },
            status,
            marks,
            read,
            brief,
            state.timeline?.from,
            brief ?: words.notLoaded(),
            back,
        ) { actions.feedInfo(state, line) }
    }

    /**
     * Direct's lane: what came straight to this phone in the time the axis reaches, as the seen log holds it; its info
     * says what it cannot know: before it began to watch, and while ODMain did not run or no TAK server was connected,
     * for longer than a quick restart. Read once on screen.
     */
    fun directLane(): Lane {
        val marks = TimelineLanes.direct(seen, stand.now, stand.history.ms).map(::seenMark)
        val status = words.noChanges().takeIf { marks.isEmpty() }
        val shown = marks.filter { it.unread }.mapNotNull { it.uid }
        val read = {
            watcher.markRead(shown)
            actions.read()
        }
        return Lane(
            LaneFolds.DIRECT,
            words.direct(),
            marks.any { it.unread },
            status,
            marks,
            read,
            known = seen.since,
            unknown = words.before(seen.since),
        ) { actions.directInfo() }
    }

    /**
     * An item's symbol as the Inbox shows it: its copy's, else the frame its CoT [type] gives, or a line's or an area's
     * plain glyph. A new picture each time.
     */
    fun icon(
        uid: String?,
        type: String?,
    ): Drawable? {
        val size = look.dp(ICON_DP)
        return uid?.let { watcher.feeds[it] }?.let { text.icon(it.sighting, size) } ?: text.frame(type, size, uid)
    }

    // One change of [state]'s lane, the entry [e] at [at]: the item [focused] filled; its details open on a tap, and one
    // on the map ([there]), or whose history gives a place, offers its card there.
    private fun feedMark(
        at: Long,
        e: TimelineEntry,
        state: FeedState,
        focused: String?,
        there: Boolean,
    ): LaneMark {
        val change = e.row.change
        val removed = e.kind == EntryKind.REMOVED
        val key = key(e.row)
        if (e.unread) outlined.add(key)
        val title = text.title(change)
        val became = became(e.kind == EntryKind.NEW, removed)
        val what = words.what(became, e.count)
        val item = {
            MarkItem(
                change.uid,
                title,
                icon(change.uid, change.type),
                became,
                words.changed(what, at),
                at,
                state.feed.name,
                state,
                e.where,
                sender = null,
                opens = there || e.where != null,
            )
        }
        return LaneMark(
            at,
            icon(change.uid, change.type),
            TimelineAxis.short(title),
            title,
            became,
            what,
            count = e.count,
            unread = e.unread || key in outlined,
            focused = change.uid == focused,
            tap = { actions.mark(item(), change.uid, state) },
            uid = change.uid,
            type = change.type,
            by = by(change.uid, null),
        )
    }

    // An hour's files' changes: counted, never named, one small muted mark at the newest that opens nothing.
    private fun files(m: FeedMark): LaneMark {
        val full = words.files(m.files)
        return LaneMark(m.at, null, words.filesShort(m.files), full, Became.FILES, full, count = m.files)
    }

    // One entry of Direct's lane: its details open on a tap, and a mark still a row of Received offers its card.
    private fun seenMark(e: SeenEntry): LaneMark {
        val live = e.kind != SeenKind.REMOVED && watcher.feeds[e.uid]?.let { it.edit != FeedEdit.REMOVED } == true
        val key = key(e)
        if (!e.read) outlined.add(key)
        val title = text.title(e)
        val removed = e.kind == SeenKind.REMOVED
        val became = became(e.kind == SeenKind.NEW, removed)
        val what = words.what(became, e.count)
        val direct = words.direct()
        val item = {
            MarkItem(
                e.uid,
                title,
                icon(e.uid, e.cotType),
                became,
                words.changed(what, e.at),
                e.at,
                direct,
                null,
                null,
                e.author,
                opens = live,
            )
        }
        return LaneMark(
            e.at,
            icon(e.uid, e.cotType),
            TimelineAxis.short(title),
            title,
            became,
            what,
            count = e.count,
            unread = !e.read || key in outlined,
            tap = { actions.mark(item(), e.uid, null) },
            uid = e.uid,
            type = e.cotType,
            by = by(e.uid, e.author),
        )
    }

    // Who added the item [uid] in a pill's words, 'By ALFA-2' or 'By you', as the Inbox gives it, else the seen log's
    // [sender]; none where unknown. Asked once a build.
    private fun by(
        uid: String,
        sender: String?,
    ): String? {
        if (uid in authors) return authors[uid]
        val named = MarkBy.of(authorOf(uid), sender)?.let { words.by(it) }
        authors[uid] = named
        return named
    }

    // What became of an item, for its mark.
    private fun became(
        new: Boolean,
        removed: Boolean,
    ): Became =
        when {
            new -> Became.NEW
            removed -> Became.REMOVED
            else -> Became.CHANGED
        }

    // The key of a change among those shown unread, one scheme for both lanes: the lane Direct's or a feed's, the item,
    // the time, and for a feed what else makes the change one: its kind and its creator.
    private fun key(row: HistoryRow): String =
        keyed("feed", row.change.uid, row.serverTime, "${row.change.kind}|${row.change.creator.orEmpty()}")

    private fun key(e: SeenEntry): String = keyed("direct", e.uid, e.at, "")

    private fun keyed(
        lane: String,
        uid: String,
        at: Long,
        more: String,
    ): String = "$lane|$uid|$at|$more"

    private companion object {
        const val ICON_DP = 24
    }
}
