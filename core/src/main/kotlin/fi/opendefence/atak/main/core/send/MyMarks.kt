package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.handoff.Call
import fi.opendefence.atak.main.core.handoff.Offer
import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.symbol.Identity

/**
 * The marks this phone placed and where each went: what makes a mark mine. A single-threaded state machine: `:app`
 * calls it on the map's thread and saves it after a change. It holds at most [cap] marks, dropping removed ones first,
 * then settled ones, each oldest first.
 */
class MyMarks(
    private val cap: Int = MAX,
) {
    private val marks = LinkedHashMap<String, MyMark>()

    /** Marks dropped over the cap since this was made: counted as skipped when read back. */
    internal var evicted = 0
        private set

    operator fun get(uid: String): MyMark? = marks[uid]

    operator fun contains(uid: String): Boolean = uid in marks

    /** Every mark held, oldest placed first. */
    val all: List<MyMark> get() = marks.values.toList()

    /** Takes in a mark read back from the local preference. */
    internal fun restore(mark: MyMark) = put(mark)

    /** Every mark, the one the cap would drop last first. */
    internal fun byValue(): List<MyMark> = marks.values.sortedWith(EVICT).asReversed()

    /** The marks placed together with [setId]. */
    fun set(setId: String): List<MyMark> = marks.values.filter { it.setId == setId }

    /**
     * The marks placed together with [uid] that are still on the map, oldest placed first: what the card sends as one,
     * and what its Undo and Edit list. [uid] alone when it was placed alone; none once it is removed or not mine.
     */
    fun together(uid: String): List<MyMark> {
        val mark = marks[uid] ?: return emptyList()
        return (mark.setId?.let(::set) ?: listOf(mark)).filter { it.state !is SendState.Removed }
    }

    /**
     * The marks Edit of [uid] sends again: those placed together with it that are in its feed, or may be, or held for it,
     * and [uid] itself while its own send is under way, for that one carried the version before. Never a local mark: Edit
     * does not first-send one, though a first send held for the feed goes with the rest. None when [uid] is in no feed.
     */
    fun updates(uid: String): List<MyMark> {
        val feed = marks[uid]?.feed ?: return emptyList()
        return together(uid).filter {
            it.feed == feed && (it.canUpdate || it.state is SendState.Queued || (it.uid == uid && it.state is SendState.Sending))
        }
    }

    /**
     * I placed [uid] at [at]. A new uid is only here. A uid placed again, an ORBAT unit moved, keeps where it went: in a
     * feed it is changed here only, held it stays held, and a first send on its way is not confirmed. [previous] is its
     * spot before, for Move back.
     */
    fun place(
        uid: String,
        setId: String?,
        kind: MarkKind,
        identity: Identity,
        at: Long,
        previous: Point? = null,
    ): MyMark {
        val old = marks[uid]
        val feed = old?.feed?.takeIf { old.state !is SendState.Removing }
        val state =
            when {
                feed == null -> SendState.Local

                // held: it goes as the map holds it
                old?.state is SendState.Queued -> old.state

                old?.feedHasIt == true -> SendState.Changed(feed)

                else -> SendState.NotConfirmed(feed) // a first send not confirmed: placed again, it may go again
            }
        val roles = old?.roles?.takeIf { feed == null && old.state !is SendState.Removed }
        val mark = MyMark(uid, setId, kind, identity, at, state, roles, previous)
        marks.remove(uid) // placed again: newest now
        put(mark)
        return mark
    }

    /**
     * Send to… or Edit sends [uid] to [feed] at [at], in one send of [together] marks: handed to Data Sync when [online],
     * else held here until a TAK server is connected. A mark held for [feed] may go again. So may a send under way to
     * [feed], when [edit] says this is Edit's own mark: the change saved after it went must reach the feed too. False
     * when it may not go. [elapsed] is when it was handed over, on the monotonic clock, for [tick].
     */
    fun sending(
        uid: String,
        feed: Feed,
        at: Long,
        together: Int = 1,
        online: Boolean = true,
        edit: Boolean = false,
        elapsed: Long? = null,
    ): Boolean =
        move(uid) {
            val again = it.feed == feed && (it.state is SendState.Queued || (edit && it.state is SendState.Sending))
            if (!it.canSendTo(feed) && !(it.canUpdate && it.feed == feed) && !again) {
                null
            } else if (online) {
                SendState.Sending(feed, at, together > PACKAGE_ITEMS, it.feedHasIt, elapsed)
            } else {
                val held =
                    when {
                        it.feedHasIt -> Held.UPDATE
                        it.handedBefore -> Held.AGAIN
                        else -> Held.FIRST
                    }
                SendState.Queued(feed, held)
            }
        }

    /**
     * The send of [uid] to [feed] went through the debug builds' test feed, whose change notice goes to the other phones
     * and never back to this one: a mark sending to [feed] is in it, unconfirmed. False, and nothing changed, for any
     * other mark.
     */
    fun sentWithoutNotice(
        uid: String,
        feed: Feed,
    ): Boolean = move(uid) { m -> (m.state as? SendState.Sending)?.takeIf { it.feed == feed }?.let { SendState.InFeed(feed, null) } }

    /**
     * [uid] went to the phones [uids] holding [roles], online at [at]; false when it may not, or when every phone it went
     * to would pass [Roles.MAX_RECIPIENTS], so a later Undo still reaches each.
     */
    fun sentToRoles(
        uid: String,
        roles: List<String>,
        uids: Collection<String>,
        at: Long,
    ): Boolean {
        val mark = marks[uid]?.takeIf { it.canSendToRoles } ?: return false
        val all = (mark.roles?.uids.orEmpty() + uids)
        val named = (mark.roles?.roles.orEmpty() + roles).distinct()
        if (roles.isEmpty() || uids.isEmpty() || all.size > Roles.MAX_RECIPIENTS || !all.all(::isUid) ||
            !named.all(Roles::isRole)
        ) {
            return false
        }
        put(mark.copy(roles = RoleSend(named, all, at)))
        return true
    }

    /**
     * The send [sentToRoles] recorded for [uid] never went out: its phones are [before] again, what they were. False for
     * a mark that is not mine, or has left for a feed.
     */
    fun unsentToRoles(
        uid: String,
        before: RoleSend?,
    ): Boolean {
        val mark = marks[uid]?.takeIf { it.canSendToRoles } ?: return false
        put(mark.copy(roles = before))
        return true
    }

    /**
     * The provider reported `sent` on [call], its key checked: a HAND TO call hands the mark on, and in a feed it stays
     * as it is. A Send to… row's call, e.g. To Element, shared it: a mark only here says so, one handed on or in a feed
     * stays as it is. False once it is removed.
     */
    fun handed(call: Call): Boolean {
        val mark = marks[call.uid]?.takeIf { it.canHandOff && Offer.isProvider(call.provider) } ?: return false
        val shared = mark.state == SendState.Local || mark.state is SendState.Shared
        when {
            call.send && shared -> put(mark.copy(state = SendState.Shared(call.provider)))
            !call.send && (shared || mark.state is SendState.Handed) -> put(mark.copy(state = SendState.Handed(call.provider)))
        }
        return true
    }

    /**
     * A live copy from another device replaced [uid] on this map while it never went to a feed, as when someone else
     * places the same ORBAT unit, whose uid is the same on every phone: what the map shows is no longer the mark I
     * placed, so it is no longer mine, and Undo and Edit no longer reach it. A feed never sends an item back to its
     * sender, so this is never my own send coming back. False for a mark in a feed, where it is the feed owner's
     * change (FOR YOU), and for one removed.
     */
    fun replaced(uid: String): Boolean {
        if (marks[uid]?.beforeFeed != true) return false
        marks.remove(uid)
        return true
    }

    /** The marks held until a TAK server is connected, by feed, each feed's oldest placed first. */
    fun queued(): Map<Feed, List<MyMark>> =
        marks.values
            .mapNotNull { m -> (m.state as? SendState.Queued)?.let { it.feed to m } }
            .groupBy({ it.first }, { it.second })

    /** The feed [uid] was held for no longer takes it: not confirmed, for Try again to say so. False unless it is held. */
    fun unheld(uid: String): Boolean = move(uid) { m -> (m.state as? SendState.Queued)?.let { SendState.NotConfirmed(it.feed, it.update) } }

    /**
     * The timeouts at [now], with the TAK server's [link] up, or null when it is not: a send with no notice in
     * [timeoutMs] is not confirmed, and one under way when the server went is held again. A clock set back times out at
     * once. The uids whose state changed. A send that waited its [timeoutMs] online tells [unconfirmed] its feed, and no
     * other: one handed over in this run ([sending]'s `elapsed`), while the [link] had been up since before it, by the
     * monotonic clock. So a send read back from the preference, one the link came up after, a disconnect that went unseen
     * between ticks and a jump of the wall clock say nothing of the feed.
     */
    fun tick(
        now: Long,
        link: Link?,
        unconfirmed: (Feed) -> Unit = {},
    ): List<String> {
        val changed = mutableListOf<String>()
        for (mark in marks.values.toList()) {
            val state =
                when (val s = mark.state) {
                    is SendState.Sending -> {
                        when {
                            link == null -> {
                                SendState.Queued(s.feed, if (s.update) Held.UPDATE else Held.AGAIN)
                            }

                            now - s.at !in 0 until timeoutMs(mark) -> {
                                if (waited(mark, link)) unconfirmed(s.feed)
                                SendState.NotConfirmed(s.feed, s.update)
                            }

                            else -> {
                                null
                            }
                        }
                    }

                    else -> {
                        null
                    }
                } ?: continue
            put(mark.copy(state = state))
            changed += mark.uid
        }
        return changed
    }

    // Whether the send of [mark] was handed over in this run, and waited its time with the [link] up since before it.
    private fun waited(
        mark: MyMark,
        link: Link,
    ): Boolean {
        val at = (mark.state as? SendState.Sending)?.elapsed ?: return false
        return link.since <= at && link.now - at >= timeoutMs(mark)
    }

    /**
     * How long a send of [mark] waits for its notice: longer for a set, or for a send of more than [PACKAGE_ITEMS]
     * marks, which Data Sync may send as a data package.
     */
    fun timeoutMs(mark: MyMark): Long {
        val batch = (mark.state as? SendState.Sending)?.batch == true
        return if (batch || (mark.setId != null && set(mark.setId).size > 1)) SET_TIMEOUT_MS else TIMEOUT_MS
    }

    /**
     * TAK's change notice says this device added [uid] to the feed [name] on the server [connect] at [at]: confirmed.
     * A mark sent with ATAK's own Send moves into [contact], the Data Sync contact for that feed, when known. A hint:
     * it only ever confirms, and never a mark held for a server, which goes at the flush whatever a notice says.
     */
    fun confirmAdded(
        uid: String,
        connect: String,
        name: String,
        at: Long,
        contact: Feed? = null,
    ): Boolean =
        move(uid) {
            // A mark not yet in a feed takes the contact; one in a feed only ever confirms that feed.
            val feed = it.feed ?: contact?.takeIf { _ -> it.canSendTo(contact) }
            if (it.state is SendState.Removing || it.state is SendState.Queued || feed == null || !feed.matches(connect, name)) {
                null
            } else {
                SendState.InFeed(feed, at)
            }
        }

    /** TAK's change notice says [uid] left the feed [name] on [connect]: a removal I asked for is done. */
    fun confirmRemoved(
        uid: String,
        connect: String,
        name: String,
    ): Boolean =
        move(uid) {
            val s = it.state
            if (s is SendState.Removing && s.feed.matches(connect, name)) SendState.Removed(RemovedBy.ME, s.feed) else null
        }

    /** Undo of [uid] in a feed, at [at]: removing until TAK's notice confirms it. */
    fun removing(
        uid: String,
        at: Long,
    ): Boolean =
        move(uid) {
            val feed = it.feed
            if (feed != null && it.state !is SendState.Removing) SendState.Removing(feed, at) else null
        }

    /**
     * [uid] left the map, removed [by] someone. A removal from a feed stays removing until TAK's notice: ODMain never
     * claims a mark left a feed.
     */
    fun removed(
        uid: String,
        by: RemovedBy,
    ): Boolean =
        move(uid) { if (it.state is SendState.Removing || it.state is SendState.Removed) null else SendState.Removed(by, it.sentFeed) }

    /**
     * I took [uid] off this map only, as when Data Sync is set never to remove from feeds: removed by me, and no feed
     * is said to have lost it.
     */
    fun removedHere(uid: String): Boolean =
        move(uid) { if (it.state is SendState.Removing || it.state is SendState.Removed) null else SendState.Removed(RemovedBy.ME) }

    /**
     * Put back after my Undo: a mark removed from here or from its feed comes back only here; one whose removal was not
     * confirmed comes back as still in its feed, unconfirmed. Either way its role phones were sent a delete, so it
     * comes back sent to no role.
     */
    fun putBack(uid: String): Boolean {
        val mark = marks[uid] ?: return false
        val state =
            when (val s = mark.state) {
                is SendState.Removed -> SendState.Local.takeIf { s.by == RemovedBy.ME }
                is SendState.Removing -> SendState.InFeed(s.feed, null)
                else -> null
            } ?: return false
        put(mark.copy(state = state, roles = null))
        return true
    }

    /**
     * Move back of [uid], an ORBAT unit placed again, to its spot before, which it no longer keeps. A move kept here
     * only leaves it in its feed again, unconfirmed; a held first send stays here only, as it was before Send; any other
     * state stays. False without a spot before.
     */
    fun movedBack(uid: String): Boolean {
        val mark = marks[uid]?.takeIf { it.previous != null } ?: return false
        val state =
            when {
                mark.state is SendState.Changed -> SendState.InFeed(mark.state.feed, null)
                mark.heldFirst -> SendState.Local
                else -> mark.state
            }
        put(mark.copy(state = state, previous = null))
        return true
    }

    /** Whether the removal of [mark] asked at its time is overdue at [now], online: then its feed may still have it. */
    fun removalOverdue(
        mark: MyMark,
        now: Long,
    ): Boolean {
        val s = mark.state as? SendState.Removing ?: return false
        return now - s.at !in 0 until timeoutMs(mark)
    }

    // Sets the state [next] gives, or changes nothing when it gives null.
    private inline fun move(
        uid: String,
        next: (MyMark) -> SendState?,
    ): Boolean {
        val mark = marks[uid] ?: return false
        val state = next(mark) ?: return false
        put(mark.copy(state = state))
        return true
    }

    private fun put(mark: MyMark) {
        marks[mark.uid] = mark
        while (marks.size > cap) {
            marks.remove(marks.values.minWith(EVICT).uid)
            evicted++
        }
    }

    companion object {
        const val MAX = 500
        const val TIMEOUT_MS = 30_000L
        const val SET_TIMEOUT_MS = 60_000L

        /** Data Sync sends more marks than this in one data package. */
        const val PACKAGE_ITEMS = 5

        private val EVICT = compareBy<MyMark>({ rank(it) }, { it.placedAt })

        // Removed first, then settled, then those still on their way or not sent.
        private fun rank(mark: MyMark): Int =
            when (mark.state) {
                is SendState.Removed -> 0
                is SendState.InFeed, is SendState.Handed, is SendState.Shared -> 1
                else -> 2
            }
    }
}
