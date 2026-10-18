package fi.opendefence.atak.main.core.relevance

import fi.opendefence.atak.main.core.symbol.Identity

/** Where a mark on the map stands, as its second label line tells it after its age. */
sealed interface LabelStatus {
    /** Mine, only here, or not yet confirmed in a feed. */
    data object NotSent : LabelStatus

    /** Mine, sent to these ATAK [roles] before any feed, with no receipt. */
    data class Roles(
        val roles: List<String>,
    ) : LabelStatus

    /** In [feed], mine or someone's; null when Data Sync's catch-up fetched it from a feed it did not name. */
    data class InFeed(
        val feed: String?,
    ) : LabelStatus

    /** Mine, handed to the provider plugin [provider]: the mark itself never left this phone. */
    data class Handed(
        val provider: String,
    ) : LabelStatus

    /** Someone else's, not known to be in a feed: it came straight to this phone, to be checked and shared on. */
    data object Local : LabelStatus
}

/** The colour of the whole label, title and line: ATAK draws one colour per label. */
enum class Tone {
    WHITE,

    /** Mine, NOT SENT. */
    AMBER,

    /** Someone's, LOCAL. */
    PURPLE,

    /** Stale. */
    GREY,
}

/** How a label holds out on a crowded map, as ATAK's label priorities. */
enum class Priority {
    LOW,
    STANDARD,
    HIGH,
}

/** A mark's second label line on this phone: what it says after the age, the label's colour and its priority. */
data class SummaryLine(
    val status: LabelStatus,
    val tone: Tone,
    val priority: Priority,
)

/**
 * The one composer of a mark's second label line, `<age> ago · <status>`, on this phone only and never sent (owner,
 * 2026-10-18). One colour per label: amber at high priority while a mark of mine is NOT SENT, which wins, because a mark
 * only here is the bigger risk; grey at low priority once an observation is stale; purple at high priority for someone
 * else's not known to be in a feed (LOCAL), until someone shares it on; else white, at high priority when hostile.
 */
object Summary {
    /** Feed names in a label are cut to this many characters, then …. */
    const val FEED_CHARS = 16

    /** The line for a mark of [status] and [cotType], whose age is [freshness] when it ages. */
    fun of(
        status: LabelStatus,
        freshness: Freshness?,
        cotType: String,
    ): SummaryLine =
        when {
            status == LabelStatus.NotSent -> SummaryLine(status, Tone.AMBER, Priority.HIGH)
            freshness == Freshness.STALE -> SummaryLine(status, Tone.GREY, Priority.LOW)
            status == LabelStatus.Local -> SummaryLine(status, Tone.PURPLE, Priority.HIGH)
            Identity.fromCotType(cotType) == Identity.HOSTILE -> SummaryLine(status, Tone.WHITE, Priority.HIGH)
            else -> SummaryLine(status, Tone.WHITE, Priority.STANDARD)
        }

    /**
     * When a mark was seen, for its age: the earlier of when its sender says it was [seen] and when ATAK [received] it,
     * so a sender's clock running ahead cannot pin it at now.
     */
    fun since(
        seen: Long?,
        received: Long?,
    ): Long? = if (seen != null && received != null) minOf(seen, received) else seen ?: received

    /** [name] as a label shows a feed: at most [FEED_CHARS] characters, else cut with …. */
    fun feed(name: String): String = if (name.length <= FEED_CHARS) name else name.take(FEED_CHARS) + "…"

    /** The [roles] a mark went to, as a label shows them: `HQ`, `HQ, Medic`, or the first and how many more, `HQ +2`. */
    fun roles(roles: List<String>): String =
        when {
            roles.size <= 2 -> roles.joinToString(", ")
            else -> "${roles.first()} +${roles.size - 1}"
        }
}
