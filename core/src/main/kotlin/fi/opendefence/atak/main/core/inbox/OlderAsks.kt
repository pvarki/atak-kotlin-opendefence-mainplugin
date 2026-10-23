package fi.opendefence.atak.main.core.inbox

/**
 * Which of my feeds' lanes ask for older history while Timelines is open, each once an opening at most: one the user
 * unfolds, and one unfolded whose view reaches back past what its timeline holds as it scrolls or zooms. A folded lane
 * never asks, so its strip shows only what was read. [MyFeeds.askOlder] then says whether a read is due.
 * Times are epoch milliseconds. One per opening.
 */
class OlderAsks {
    private val asked = HashSet<String>()

    /**
     * Whether the lane [key], [folded] or not, asks now: not yet this opening, and unfolded by the user just now
     * ([unfold]), or with its view from [viewFrom] on, older than its timeline holds, [from].
     */
    fun wants(
        key: String,
        folded: Boolean,
        unfold: Boolean,
        viewFrom: Long,
        from: Long?,
    ): Boolean = !folded && key !in asked && (unfold || (from != null && viewFrom < from))

    /** The lane [key] asked: never again this opening. */
    fun asked(key: String) {
        asked.add(key)
    }
}
