package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.inbox.MineKind
import fi.opendefence.atak.main.core.inbox.MineNotice
import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.item.splitStamp

/** How a mark of mine left the map: who MyMarks says removed it, and FOR YOU's row about it, if any. */
data class Removal(
    val by: RemovedBy,
    val notice: MineNotice?,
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
     * My [mark] left the map at [now], [byOdmain] when ODMain's Undo removed it. A fresh [tag] saying another device
     * removed it from a feed means the feed's owner did; a mark sent only to roles was removed here only, by ATAK's own
     * tools, and its phones keep it; anything else left the map other than by ODMain's Undo: ATAK's own trash, or a
     * delete from anyone, perhaps forged. A mark that never left this phone was removed here: no row (one another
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
    ): Removal? {
        if (mark == null || byOdmain || mark.state is SendState.Removed || mark.state is SendState.Removing) return null
        val shown = title(title)
        val feedBy = tag?.takeIf { it.removed && fresh(it, now) && it.creator != me }
        val roles = mark.roles
        return when {
            feedBy != null -> {
                Removal(RemovedBy.FEED, MineNotice(MineKind.REMOVED, mark.uid, shown, feedBy.feed, feedBy.creator, at = now))
            }

            roles != null && mark.feed == null -> {
                Removal(RemovedBy.OTHER, MineNotice(MineKind.REMOVED_HERE_ONLY, mark.uid, shown, null, null, roles.roles, at = now))
            }

            mark.feed == null -> {
                Removal(RemovedBy.OTHER, null)
            }

            else -> {
                Removal(RemovedBy.OTHER, MineNotice(MineKind.REMOVED, mark.uid, shown, mark.feed?.name, null, at = now))
            }
        }
    }

    private fun fresh(
        tag: FeedTag,
        now: Long,
    ) = now - tag.at in 0..FRESH_MS

    // The mark's name after its placing stamp, as FOR YOU shows it, or none when NetText refuses it.
    private fun title(text: String?) = text?.let { NetText.shown(splitStamp(it).second, MAX_TITLE) }

    private const val MAX_TITLE = 64
}
