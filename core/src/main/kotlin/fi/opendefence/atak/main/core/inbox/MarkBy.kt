package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.item.NetText

/**
 * Who a Timelines mark's second line says added its item, "By ALFA-2" or "By you": the item's author as the Inbox gives
 * it. `:app` adds the words.
 */
sealed interface MarkBy {
    /** One of my own marks. */
    data object You : MarkBy

    /** Someone else, by [name], which NetText lets show, cut to [MAX_NAME] characters. */
    data class Named(
        val name: String,
    ) : MarkBy

    companion object {
        /** The longest name a mark's line keeps before an ellipsis; the pill cuts it further to its room. */
        const val MAX_NAME = Display.MAX_TITLE

        /**
         * Who added an item by its [author] ([Author.of]): you for one of mine; the name of a plain "by"; else who first
         * added it to its feed, as TAK Server's history says and the card's "added by" names ([Author.addedBy]), as for a
         * line, an area or a route known only from that history; never a last publisher; none where no name is known.
         */
        fun of(author: Author): MarkBy? =
            when (author.how) {
                Author.How.YOU -> You
                Author.How.BY -> named(author.by?.name)
                Author.How.PUBLISHED_BY, Author.How.NONE -> named(author.addedBy?.name)
            }

        /** Who added an item by its [author] where that names someone, else by the callsign the seen log keeps, [sender]. */
        fun of(
            author: Author?,
            sender: String?,
        ): MarkBy? = author?.let { of(it) } ?: named(sender)

        /** Who sent what came directly, by the callsign the seen log keeps for it; none when it keeps none. */
        fun named(name: String?): MarkBy? = NetText.shown(name, Author.MAX_NAME)?.let { Named(Display.ellipsised(it, MAX_NAME)) }
    }
}
