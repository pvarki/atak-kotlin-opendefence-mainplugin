package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.ListedFeed

/**
 * Which Timelines lanes this phone keeps unfolded, by key: a feed's guid, or [DIRECT]. Every lane starts folded and
 * stays as the user last left it. Kept in a local preference as [format] writes it, which a preference import can set,
 * so [parse] reads it as untrusted text. Never sent anywhere.
 */
class LaneFolds private constructor(
    private val open: List<String>, // the newest unfolded first
) {
    /** Whether the lane [key] is folded. */
    fun folded(key: String): Boolean = key !in open

    /** The lane [key] folded if it was unfolded, else unfolded: the newest [MAX] unfolded are kept. */
    fun toggled(key: String): LaneFolds {
        if (!isKey(key)) return this
        return LaneFolds(if (key in open) open - key else (listOf(key) + open).take(MAX))
    }

    /** As a preference keeps it: the unfolded keys, the newest first. */
    fun format(): String = open.joinToString(SEPARATOR)

    override fun toString(): String = "LaneFolds(${open.size} unfolded)"

    companion object {
        /** Direct's lane, never a feed's guid. */
        const val DIRECT = "direct"

        /** The most unfolded lanes kept: past it, the one unfolded longest ago folds. */
        const val MAX = 64
        private const val SEPARATOR = ","

        /** Every lane folded. */
        val ALL_FOLDED = LaneFolds(emptyList())

        /** What [text] keeps: each key a canonical guid or [DIRECT], once, the first [MAX]; anything else is left out. */
        fun parse(text: String?): LaneFolds {
            if (text == null || text.length > MAX * (ListedFeed.GUID_LENGTH + 1)) return ALL_FOLDED
            return LaneFolds(
                text
                    .split(SEPARATOR)
                    .filter(::isKey)
                    .distinct()
                    .take(MAX),
            )
        }

        private fun isKey(key: String): Boolean = key == DIRECT || ListedFeed.isGuid(key)
    }
}
