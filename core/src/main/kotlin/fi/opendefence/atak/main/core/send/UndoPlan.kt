package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.inbox.Point

/** ATAK's forced delete of the mark [uid] to the [phones] a role send reached: only those recorded, never any other. */
data class ForceDelete(
    val uid: String,
    val phones: List<String>,
)

/**
 * What the card's Undo does with some marks of mine, decided from where they stand, never from what the screen shows. `:app`
 * draws the sheet the answer names and does the map work; nothing here sends or removes. Undo always means 'remove this
 * mark', with two exceptions that [MoveBack] and [MoveBackInFeed] name.
 */
sealed interface UndoPlan {
    /** An ORBAT unit placed again that no feed has the move of: back to its spot [to] here, and nobody hears of it. */
    data class MoveBack(
        val to: Point,
    ) : UndoPlan

    /**
     * An ORBAT unit placed again whose move went to its [feed]: after one confirmation, back to [to] here, and the feed
     * gets the old spot too.
     */
    data class MoveBackInFeed(
        val to: Point,
        val feed: Feed,
    ) : UndoPlan

    /** Never left this phone: it goes at once. */
    data object TakeOff : UndoPlan

    /** In [feed], which Data Sync no longer lists as writable: its owner keeps it, and nothing is removed. */
    data class Locked(
        val feed: Feed,
    ) : UndoPlan

    /** Data Sync is set never to remove from [feeds] (names, once each): they keep the marks, and only this map can lose them. */
    data class NeverRemoves(
        val feeds: List<String>,
    ) : UndoPlan

    /**
     * One confirmation first: the [feeds] (names, once each) that lose the marks and ask once more, the [roles] and the
     * count of [phones] that get a delete, and whether a send Data Sync still holds is [queued] and may reach its feed anyway.
     */
    data class Confirm(
        val feeds: List<String>,
        val roles: List<String>,
        val phones: Int,
        val queued: Boolean,
    ) : UndoPlan

    companion object {
        /**
         * What Undo does with [marks], with Data Sync's [writable] feeds read now, never cached, and whether Data Sync
         * [dataSyncAsks] before it removes. One mark alone may move back instead of going; a set never does.
         */
        fun of(
            marks: List<MyMark>,
            writable: Set<Feed>,
            dataSyncAsks: Boolean,
        ): UndoPlan = marks.singleOrNull()?.let { moveBack(it, writable) } ?: removal(marks, writable, dataSyncAsks)

        /**
         * The feed to send the old spot to once the user confirmed a [MoveBackInFeed] on [mark], as it stands now: its feed,
         * while Data Sync still lets this user write it; null when the mark is in no feed any more, or removed, or locked.
         */
        fun moveBackFeed(
            mark: MyMark,
            writable: Set<Feed>,
        ): Feed? = mark.takeIf { it.access(writable) == Access.OPEN }?.feed

        /** The forced deletes that go with removing [marks]: each to the phones its role send reached, none for the rest. */
        fun deletes(marks: List<MyMark>): List<ForceDelete> =
            marks.mapNotNull { mark -> mark.roles?.let { ForceDelete(mark.uid, it.uids.toList()) } }

        // A unit placed again goes back to its spot before: here when no feed has the move, else in its feed too.
        private fun moveBack(
            mark: MyMark,
            writable: Set<Feed>,
        ): UndoPlan? {
            val to = mark.previous ?: return null
            if (mark.state == SendState.Local || mark.state is SendState.Changed) return MoveBack(to)
            val feed = mark.feed ?: return null
            if (!mark.canUpdate) return null
            return if (mark.access(writable) == Access.LOCKED) Locked(feed) else MoveBackInFeed(to, feed)
        }

        private fun removal(
            marks: List<MyMark>,
            writable: Set<Feed>,
            dataSyncAsks: Boolean,
        ): UndoPlan {
            val sent = marks.filter { it.feed != null }
            val phones = marks.flatMap { it.roles?.uids.orEmpty() }.distinct()
            if (sent.isEmpty() && phones.isEmpty()) return TakeOff
            sent.firstOrNull { it.access(writable) == Access.LOCKED }?.feed?.let { return Locked(it) }
            val feeds = sent.mapNotNull { it.feed?.name }.distinct()
            if (feeds.isNotEmpty() && !dataSyncAsks) return NeverRemoves(feeds)
            val roles = marks.flatMap { it.roles?.roles.orEmpty() }.distinct()
            return Confirm(feeds, roles, phones.size, sent.any { it.state is SendState.Queued })
        }
    }
}
