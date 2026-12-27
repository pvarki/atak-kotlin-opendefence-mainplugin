package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.inbox.MineKind
import fi.opendefence.atak.main.core.inbox.MineNotice
import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.item.isThisDevice
import fi.opendefence.atak.main.core.item.isUid
import fi.opendefence.atak.main.core.item.splitStamp

/** How a mark of mine left the map: who MyMarks says removed it, and FOR YOU's row about it, if any. */
data class Removal(
    val by: RemovedBy,
    val notice: MineNotice?,
    /** A removal from a feed that waits for a history read of its feed to say it left ([Leaving]). */
    val waits: Boolean = false,
    /** Whether it offers a banner: another device removed it from a feed. */
    val alert: Boolean = false,
)

/**
 * FOR YOU's rules for my marks. A change notice's feed and device uid are hints: they name a row and never raise one
 * by themselves. A row comes only from what happened on the map, an import or a removal, with a fresh notice to say who.
 */
object ForYou {
    /** A notice this much older than what happened on the map no longer says who did it. */
    const val FRESH_MS = 60_000L

    /**
     * My [mark], changed on the map at [now] by an import from the network, [imported], not in a catch-up: a row when a
     * fresh [tag] says another device, not [me], changed it in a feed. Null for anything else, my own echo included.
     */
    fun changed(
        mark: MyMark?,
        imported: Boolean,
        catchUp: Boolean,
        tag: FeedTag?,
        me: String,
        title: String?,
        now: Long,
    ): MineNotice? {
        if (mark == null || !imported || catchUp || tag == null || tag.removed || !fresh(tag, now)) return null
        val by = tag.creator?.takeIf { it != me } ?: return null
        return MineNotice(MineKind.CHANGED, mark.uid, title(title), tag.feed, by, at = now)
    }

    /**
     * My [mark] left the map at [now], [byOdmain] when ODMain's Undo removed it. What says who removed it:
     * - a fresh [tag] saying it was removed from a feed, or my feed's [history] read since: the feed no longer has it,
     *   a row naming who, none when this device removed it through Data Sync;
     * - a mark sent only to roles: removed here only, by ATAK's own tools, and its phones keep it;
     * - anything else: ATAK's own trash, or a delete from anyone, perhaps forged. With [wait], a removal from a feed that
     *   no notice or history says left it waits for a read of its feed's history ([Removal.waits]).
     *
     * A mark that never left this phone, or held here before its first send, was removed here: no row (one another
     * device's copy replaced is no longer mine, see [MyMarks.replaced]). Null for a mark not mine, one ODMain removed,
     * or one already removed or being removed.
     */
    fun removed(
        mark: MyMark?,
        byOdmain: Boolean,
        tag: FeedTag?,
        me: String,
        title: String?,
        now: Long,
        history: FeedTag? = null,
        wait: Boolean = false,
    ): Removal? {
        if (mark == null || byOdmain || mark.state is SendState.Removed || mark.state is SendState.Removing) return null
        val shown = title(title)
        // no feed ever had a first send held here
        val feed = mark.feed?.takeUnless { mark.heldFirst }
        val feedBy = tag?.takeIf { it.removed && fresh(it, now) }
        // My feed's history, read since it was confirmed there, says it was removed.
        val listedBy =
            history?.takeIf {
                it.removed && it.feed == feed?.name && it.creator != null && isUid(it.creator) &&
                    ((mark.state as? SendState.InFeed)?.confirmedAt?.let { at -> it.at >= at } ?: true)
            }
        val roles = mark.roles
        val by = feedBy ?: listedBy
        return when {
            // This device removed it through Data Sync: the feed no longer has it, and FOR YOU says nothing.
            by != null && isThisDevice(by.creator, me) -> {
                Removal(RemovedBy.FEED, null)
            }

            by != null -> {
                val notice = MineNotice(MineKind.REMOVED, mark.uid, shown, by.feed, by.creator, at = now)
                Removal(RemovedBy.FEED, notice, alert = true)
            }

            roles != null && feed == null -> {
                Removal(RemovedBy.OTHER, MineNotice(MineKind.REMOVED_HERE_ONLY, mark.uid, shown, null, null, roles.roles, at = now))
            }

            feed == null -> {
                Removal(RemovedBy.OTHER, null)
            }

            wait -> {
                Removal(RemovedBy.OTHER, null, waits = true)
            }

            else -> {
                Removal(RemovedBy.OTHER, MineNotice(MineKind.REMOVED, mark.uid, shown, feed.name, null, at = now))
            }
        }
    }

    /**
     * [count] of my marks left the map with their [feed], which TAK no longer has, at [now]: FOR YOU's one row for the
     * feed, keyed by [key].
     */
    fun feedGone(
        key: String,
        count: Int,
        feed: String,
        now: Long,
    ): MineNotice = MineNotice(MineKind.FEED_GONE, key, null, feed, null, at = now, count = count)

    private fun fresh(
        tag: FeedTag,
        now: Long,
    ) = now - tag.at in 0..FRESH_MS

    // The mark's name after its placing stamp, as FOR YOU shows it, or none when NetText refuses it.
    private fun title(text: String?) = text?.let { NetText.shown(splitStamp(it).second, MAX_TITLE) }

    private const val MAX_TITLE = 64
}
