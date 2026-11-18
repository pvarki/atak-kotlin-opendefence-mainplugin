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

    /** Mine, shared by the provider plugin [provider] from a Send to… row, as in a chat: in no feed yet. */
    data class Shared(
        val provider: String,
    ) : LabelStatus

    /** Someone else's, not known to be in a feed: it came straight to this phone, to be checked and shared on. */
    data object Local : LabelStatus
}

/** The colour of the whole label, title and line: ATAK draws one colour per label. */
enum class Tone {
    WHITE,

    /** Mine NOT SENT, or someone's Local: one colour, as neither is known to be in a feed. */
    AMBER,

    /** Stale. */
    GREY,
}

/** How a label holds out on a crowded map, as ATAK's label priorities. */
enum class Priority {
    LOW,
    STANDARD,
    HIGH,
}

/**
 * A mark's second label line on this phone, `<age> ago[, Stale], <status>[, <origin>]`: whether it says Stale, its
 * status, and someone else's origin, `sent to HQ by KILO-4` with [sentTo], else `by ALFA-2`, and in a feed `by ALFA-2,
 * added by CP-1` with [addedBy]; with the label's colour and its priority.
 */
data class SummaryLine(
    val status: LabelStatus,
    val tone: Tone,
    val priority: Priority,
    val stale: Boolean = false,
    /** Who someone else's mark is by, or with [sentTo] who sent this copy: a name, never a uid; null says no origin. */
    val by: String? = null,
    /** The roles someone's Local copy was sent to, when its sender is known. */
    val sentTo: List<String> = emptyList(),
    /** Who first added someone else's feed mark to its feed, when known and not who it is [by]: a name, never a uid. */
    val addedBy: String? = null,
)

/**
 * The one composer of a mark's second label line, on this phone only and never sent: only the
 * parts that apply. One colour per label: amber at high priority while a mark of mine is NOT SENT, which wins, because a
 * mark only here is the bigger risk; grey at low priority once an observation is stale; amber at high priority for
 * someone else's not known to be in a feed (Local), until someone shares it on; else white, at high priority when
 * hostile. Someone else's Local copy names the roles it says it was sent to and who sent it, else, as a feed mark
 * does, who it is by; a feed mark also who first added it there, unless that is who it is by.
 */
object Summary {
    /** Feed and people's names in a label are cut to this many characters, then …. */
    const val NAME_CHARS = 16

    /**
     * The line for a mark of [status] and [cotType], whose age is [freshness] when it ages; someone else's is [by] the
     * author the Inbox resolves, its copy came from [sender] and says it was sent to [roles], and in a feed it was first
     * added by [addedBy]. Names are compared whole, before they are cut.
     */
    fun of(
        status: LabelStatus,
        freshness: Freshness?,
        cotType: String,
        by: String? = null,
        sender: String? = null,
        roles: List<String> = emptyList(),
        addedBy: String? = null,
    ): SummaryLine {
        val stale = freshness == Freshness.STALE
        val (tone, priority) =
            when {
                status == LabelStatus.NotSent -> Tone.AMBER to Priority.HIGH
                stale -> Tone.GREY to Priority.LOW
                status == LabelStatus.Local -> Tone.AMBER to Priority.HIGH
                Identity.fromCotType(cotType) == Identity.HOSTILE -> Tone.WHITE to Priority.HIGH
                else -> Tone.WHITE to Priority.STANDARD
            }
        val sent = sender?.takeIf { status == LabelStatus.Local && roles.isNotEmpty() }
        val origin = sent ?: by?.takeIf { status == LabelStatus.Local || status is LabelStatus.InFeed }
        val added = addedBy?.takeIf { status is LabelStatus.InFeed && it != by }
        return SummaryLine(status, tone, priority, stale, origin?.let(::name), if (sent != null) roles else emptyList(), added?.let(::name))
    }

    /**
     * When a mark was seen, for its age: the earlier of when its sender says it was [seen] and when ATAK [received] it,
     * so a sender's clock running ahead cannot pin it at now.
     */
    fun since(
        seen: Long?,
        received: Long?,
    ): Long? = if (seen != null && received != null) minOf(seen, received) else seen ?: received

    /** A feed's or a person's [name] as a label shows it: at most [NAME_CHARS] characters, else cut with …. */
    fun name(name: String): String = if (name.length <= NAME_CHARS) name else name.take(NAME_CHARS) + "…"

    /** The [roles] a mark went to, as a label shows them, every one: `HQ`, `HQ, Medic`. */
    fun roles(roles: List<String>): String = roles.joinToString(", ")
}
