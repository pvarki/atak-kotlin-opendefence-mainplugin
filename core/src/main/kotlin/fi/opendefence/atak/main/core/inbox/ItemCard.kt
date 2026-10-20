package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.NetText
import fi.opendefence.atak.main.core.item.Remarks
import fi.opendefence.atak.main.core.item.splitStamp

/**
 * An item's description as its Inbox card shows it: the placing [dtg], muted, then its [text], plain, the lines with
 * text of at most [Remarks.MAX] characters; [refused] when it has text NetText refuses, which the card says it does not
 * show. Never logged: [toString] holds no text.
 */
data class CardDescription(
    val dtg: String?,
    val text: String?,
    val refused: Boolean = false,
) {
    override fun toString(): String = "CardDescription(dtg=${dtg != null}, text=${text != null}, refused=$refused)"
}

/** What the Inbox card (FEEDS-SEND-TO screen 14) shows beside its row's words: the description and the feed history. */
object ItemCard {
    /** The lines of a description the card shows before a tap shows all of it. */
    const val LINES = 6

    /** The fewest changes of an item a feed's timeline holds for the card to offer that history. */
    const val MIN_CHANGES = 2

    /**
     * The description of an item from its [remarks] and [title], both the network's: the DTG its remarks start with,
     * else the stamp an older mark's title starts with; then the rest of its remarks, cleaned ([Remarks.split]), the
     * lines with text only. NetText refuses the text whole when it refuses any of its lines, never changing one: then it
     * is [CardDescription.refused]. Null when there is nothing.
     */
    fun description(
        remarks: String?,
        title: String?,
    ): CardDescription? {
        val (dtg, rest) = Remarks.split(remarks)
        val lines =
            rest
                ?.lineSequence()
                ?.filter { it.isNotBlank() }
                ?.toList()
                .orEmpty()
        val refused = lines.any { !NetText.isText(it, Remarks.MAX) }
        val text = lines.takeIf { it.isNotEmpty() && !refused }?.joinToString("\n")
        val stamp = dtg ?: title?.let { splitStamp(it).first }
        return if (stamp == null && text == null && !refused) null else CardDescription(stamp, text, refused)
    }

    /**
     * The feed whose timeline the card's history row opens for [uid], with how many of its changes that timeline holds:
     * of my [feeds] whose timelines hold [MIN_CHANGES] or more, the one [named], else the one that changed it last.
     * Null when none does.
     */
    fun history(
        uid: String,
        feeds: List<FeedState>,
        named: String?,
    ): Pair<FeedState, Int>? {
        val held =
            feeds.mapNotNull { state ->
                state.timeline
                    ?.rows
                    ?.filter { it.change.uid == uid }
                    ?.takeIf { it.size >= MIN_CHANGES }
                    ?.let { state to it }
            }
        val (state, rows) =
            held.firstOrNull { it.first.feed.name == named }
                ?: held.maxByOrNull { (_, rows) -> rows.maxOf { it.serverTime } }
                ?: return null
        return state to rows.size
    }
}
