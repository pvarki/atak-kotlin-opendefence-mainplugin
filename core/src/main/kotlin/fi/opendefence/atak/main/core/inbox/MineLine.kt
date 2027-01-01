package fi.opendefence.atak.main.core.inbox

/**
 * The sentence FOR YOU says about my mark. Each has a form with the mark's name and one without: a name NetText refused
 * ([MineNotice.title] null) picks the sentence without, so no word stands in for it ('Your mark changed', never 'Your
 * your mark changed').
 */
enum class MineLine {
    /** It changed in a feed: 'Your T-72 changed in RECON'. */
    CHANGED_IN,

    /** It changed, the feed not shown. */
    CHANGED,

    /** Removed here only: the phones of the roles it was sent to keep it. */
    HERE_ONLY,

    /** The feed no longer has it: another device removed it. */
    REMOVED_BY_FEED,

    /** It left my map, and the feed may still have it. */
    LEFT_IN,

    /** It left my map. */
    LEFT,
    ;

    companion object {
        /** The sentence for [n], [feedShown] when its feed name passed NetText. */
        fun of(
            n: MineNotice,
            feedShown: Boolean,
        ): MineLine =
            when {
                n.kind == MineKind.CHANGED -> if (feedShown) CHANGED_IN else CHANGED

                n.kind == MineKind.REMOVED_HERE_ONLY -> HERE_ONLY

                // ATAK's own trash and anyone's delete look the same here: say what is known, never who.
                feedShown -> if (n.by != null) REMOVED_BY_FEED else LEFT_IN

                else -> LEFT
            }
    }
}
