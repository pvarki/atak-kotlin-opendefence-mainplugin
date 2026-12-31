package fi.opendefence.atak.main.core.inbox

/** The picture ATAK draws in the bottom-right corner of the Inbox's toolbar button, in its own colours. */
enum class BadgeImage {
    NONE,

    /** A red ◆: an unread enemy is close. */
    CLOSE,

    /** A white crossed bell: No buzz is on. */
    QUIET,

    /** A red crossed bell: both, so the No buzz cue never hides. */
    QUIET_CLOSE,
}

/**
 * The Inbox's toolbar badge: ATAK's red count and its picture. The count is the uids unread across the
 * Inbox, each once whichever lists hold it, plus 1 while the catch-up fold holds items not seen yet, at most [MAX]:
 *
 * - the reports in a band and every post that needs me ([Inbox.badged]);
 * - Received's rows ([Received.rows]) that no other row of the Inbox lists, Older's included: directly, through a
 *   feed or from my feeds' history;
 * - FOR YOU's notices about my marks.
 *
 * Not sent never counts: none of these holds it. Alert settings never change the count.
 */
object BadgeCount {
    const val MAX = 99

    /**
     * The count, with [received] Received's rows: each counts as its row says, so what the badge counts, a row shows,
     * and reading the row takes it off. A uid a band lists counts as its band row says. The NEW strip opens on the same
     * items ([UnreadOrder.badged]), so its number is this one as the Inbox opens; reading never lowers it.
     */
    fun count(
        inbox: Inbox,
        feeds: FeedInbox,
        received: List<ReceivedRow>,
    ): Int = count(UnreadOrder.badged(inbox, feeds, received), feeds.foldUnseen)

    /** The count of [badged], [UnreadOrder.badged]'s items, and 1 more while the catch-up [fold] holds unseen ones. */
    fun count(
        badged: List<Unread>,
        fold: Boolean,
    ): Int = minOf(MAX, badged.size + if (fold) 1 else 0)

    /** The picture: a crossed bell while No buzz is on ([quiet]), red while [inbox] holds an unread close enemy. */
    fun image(
        inbox: Inbox,
        quiet: Boolean,
    ): BadgeImage {
        val close = inbox.unreadClose() > 0
        return when {
            quiet && close -> BadgeImage.QUIET_CLOSE
            quiet -> BadgeImage.QUIET
            close -> BadgeImage.CLOSE
            else -> BadgeImage.NONE
        }
    }
}
