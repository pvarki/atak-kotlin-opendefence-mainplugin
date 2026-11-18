package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.handoff.Offer
import fi.opendefence.atak.main.core.inbox.Point
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.relevance.LabelStatus
import fi.opendefence.atak.main.core.symbol.Identity

/** What a mark of mine is on the map. */
enum class MarkKind(
    internal val wire: String,
) {
    POINT("p"),
    SHAPE("s"),
    ROUTE("r"),
}

/** Who removed a mark of mine: ODMain's Undo, the feed's owner, or else ATAK's own trash or anyone's delete. */
enum class RemovedBy(
    internal val wire: String,
) {
    ME("m"),
    FEED("f"),
    OTHER("o"),
}

/** Where one of my marks stands. Times are epoch milliseconds. */
sealed interface SendState {
    /** Only on this phone. */
    data object Local : SendState

    /**
     * Handed to Data Sync for [feed] at [at], waiting for TAK's change notice; [batch] when more than
     * [MyMarks.PACKAGE_ITEMS] went in the same send, which Data Sync may send as a data package.
     */
    data class Sending(
        val feed: Feed,
        val at: Long,
        val batch: Boolean = false,
    ) : SendState

    /** Queued by Data Sync while no TAK server is connected; connected again since [connectedAt]. */
    data class Queued(
        val feed: Feed,
        val connectedAt: Long? = null,
    ) : SendState

    /** In [feed], as TAK's change notice confirmed at [confirmedAt]; null when no notice confirmed it. */
    data class InFeed(
        val feed: Feed,
        val confirmedAt: Long?,
    ) : SendState

    /** No change notice came in time: TAK may have refused it without a word. */
    data class NotConfirmed(
        val feed: Feed,
    ) : SendState

    /** In [feed], but changed here only, as when an ORBAT unit is placed again: the feed has the old one. */
    data class Changed(
        val feed: Feed,
    ) : SendState

    /** Removal from [feed] asked at [at]: Data Sync's prompt is up, or its delete on the way. */
    data class Removing(
        val feed: Feed,
        val at: Long,
    ) : SendState

    /** Removed [by] someone, from [feed] if it was in one. */
    data class Removed(
        val by: RemovedBy,
        val feed: Feed? = null,
    ) : SendState

    /** Handed to the provider plugin [provider]; the mark itself never left this phone. */
    data class Handed(
        val provider: String,
    ) : SendState

    /** Shared by the provider plugin [provider] from a Send to… row, as in a chat; in no feed yet. */
    data class Shared(
        val provider: String,
    ) : SendState
}

/** The phones a mark went to through ATAK [roles], online at [at]: the only ones a forced delete goes to. */
data class RoleSend(
    val roles: List<String>,
    val uids: Set<String>,
    val at: Long,
) {
    init {
        require(roles.isNotEmpty() && roles.all(Roles::isRole) && roles.distinct() == roles) { "known roles, once each" }
        require(uids.size in 1..Roles.MAX_RECIPIENTS && uids.all(::isUid)) { "1 to 64 uids" }
        require(at >= 0) { "a time" }
    }
}

/** What Edit and Undo may do on a mark of mine: everything, nothing, or only 'Edit a copy'. */
enum class Access {
    OPEN,

    /** In a feed Data Sync no longer lists as writable: its owner keeps it now. */
    LOCKED,

    /** Removed, or being removed. */
    NONE,
}

/**
 * A mark this phone placed, and where it went: its [uid], the [setId] of the placement it was part of, if any, what it
 * is, when it was placed (epoch milliseconds), its [state], the phones it went to through roles, and the spot it had
 * before it was placed again, for Move back.
 */
data class MyMark(
    val uid: String,
    val setId: String?,
    val kind: MarkKind,
    val identity: Identity,
    val placedAt: Long,
    val state: SendState = SendState.Local,
    val roles: RoleSend? = null,
    val previous: Point? = null,
) {
    init {
        require(isUid(uid) && (setId == null || isUid(setId))) { "uids" }
        require(placedAt >= 0) { "a time" }
        require(previous == null || previous.valid) { "a valid spot" }
        require(state !is SendState.Handed || Offer.isProvider(state.provider)) { "a provider id" }
        require(state !is SendState.Shared || Offer.isProvider(state.provider)) { "a provider id" }
    }

    /** The feed it went to or is going to, while it is or may be there. */
    val feed: Feed?
        get() =
            when (val s = state) {
                is SendState.Sending -> s.feed
                is SendState.Queued -> s.feed
                is SendState.InFeed -> s.feed
                is SendState.NotConfirmed -> s.feed
                is SendState.Changed -> s.feed
                is SendState.Removing -> s.feed
                else -> null
            }

    /** Never tried in a feed, and still on the map. */
    internal val beforeFeed: Boolean
        get() = state == SendState.Local || state is SendState.Handed || state is SendState.Shared

    /**
     * Whether Send to… may send it to [target]: any feed before it went to one, only that feed again while it is not
     * confirmed there or was changed here, never a second feed (TAK's strict UID mode), and no repeat while it is sending.
     */
    fun canSendTo(target: Feed): Boolean = beforeFeed || ((state is SendState.NotConfirmed || state is SendState.Changed) && feed == target)

    /** Whether Send to… may send it to a role: only before it went to a feed. */
    val canSendToRoles: Boolean get() = beforeFeed

    /** Whether HAND TO may hand it on: a hand-off sends nothing under its uid, so whenever it is still on the map. */
    val canHandOff: Boolean get() = state !is SendState.Removed && state !is SendState.Removing

    /** Whether Edit may re-publish it to its feed: while it is there or may be. */
    val canUpdate: Boolean
        get() = state is SendState.InFeed || state is SendState.NotConfirmed || state is SendState.Changed

    /** What Edit and Undo may do, with Data Sync's [writable] feeds read at the tap, never cached. */
    fun access(writable: Set<Feed>): Access {
        if (state is SendState.Removed || state is SendState.Removing) return Access.NONE
        val feed = feed ?: return Access.OPEN
        return if (feed in writable) Access.OPEN else Access.LOCKED
    }

    /**
     * Not yet confirmed anywhere, not merely not yet sent: the card's NOT SENT and Edit's not-sent note. A role send
     * counts, for it has no receipt; the map label is [labelStatus].
     */
    val labelled: Boolean
        get() =
            when (state) {
                SendState.Local, is SendState.Sending, is SendState.Queued, is SendState.NotConfirmed, is SendState.Changed -> true
                is SendState.Handed, is SendState.Shared -> roles != null
                else -> false
            }

    /**
     * What its second label line says after the age, as the card tells it: a role send before a
     * feed names the roles; NOT SENT until TAK confirms it in a feed; then its feed, or the provider it was handed to or
     * shared by.
     * A mark removed is off the map, and only here if it comes back.
     */
    val labelStatus: LabelStatus
        get() {
            val s = state
            return when {
                roles != null && beforeFeed -> LabelStatus.Roles(roles.roles)
                labelled -> LabelStatus.NotSent
                s is SendState.InFeed -> LabelStatus.InFeed(s.feed.name)
                s is SendState.Removing -> LabelStatus.InFeed(s.feed.name)
                s is SendState.Handed -> LabelStatus.Handed(s.provider)
                s is SendState.Shared -> LabelStatus.Shared(s.provider)
                else -> LabelStatus.NotSent
            }
        }

    companion object {
        /** Connected this long without a notice, a queued send is not confirmed. */
        const val QUEUED_MS = 10 * 60_000L
    }
}
