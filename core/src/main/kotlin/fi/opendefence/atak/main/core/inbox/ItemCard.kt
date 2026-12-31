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

/** What the Inbox card shows beside its row's words: the description and the feed history. */
object ItemCard {
    /** The lines of a description the card shows before a tap shows all of it. */
    const val LINES = 6

    /** The fewest changes of an item a feed's timeline holds for the card to offer that history. */
    const val MIN_CHANGES = 2

    /**
     * The item's whole [name] as the card's title shows it in two lines: a line may break just after the date-time
     * group it starts with ([splitStamp]), never inside it, and a short last word, as 1K, stays with the word before,
     * so "162308COCT2026-" sits over "TUKIKOHTA 1K".
     */
    fun title(name: String): String {
        val head = splitStamp(name, loose = true).first?.let { name.substring(0, it.length + 1) }.orEmpty()
        val rest = name.substring(head.length)
        val last = rest.lastIndexOf(' ')
        val glued = if (last > 0 && rest.length - last - 1 in 1..SHORT) rest.substring(0, last) + GLUE + rest.substring(last + 1) else rest
        return if (head.isEmpty()) glued else head + BREAK + glued
    }

    private const val BREAK = '\u200B' // a zero-width space, where a line may break
    private const val GLUE = '\u00A0' // a no-break space
    private const val SHORT = 3 // a last word this short, as 1K or 2, stays with the word before

    /**
     * How many of its [lines] the card's caption keeps where the map leaves the card's row [over] px too short: whole
     * lines given up, each [line] px, so none is cut through, the last too where the row needs it, so its whole name
     * and who wrote it show. All of them where nothing is over.
     */
    fun captionLines(
        lines: Int,
        over: Int,
        line: Int,
    ): Int {
        if (over <= 0 || line <= 0) return lines
        return maxOf(0, lines - (over + line - 1) / line)
    }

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
