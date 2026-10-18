package fi.opendefence.atak.main.core.relevance

/** What a mark's second label line says. */
enum class LineKind {
    /** A mark of mine not yet in a feed, or not confirmed there. */
    NOT_SENT,

    /** How long ago someone's observation was seen. */
    AGE,

    /** The same, past its lifetime. */
    STALE,
}

/** The colour of the second line: white, amber or grey. */
enum class Tone {
    WHITE,
    AMBER,
    GREY,
}

/** A mark's second label line on this phone, its colour, and whether it holds out on a crowded map. */
data class SummaryLine(
    val kind: LineKind,
    val tone: Tone,
    val high: Boolean,
)

/**
 * The one composer of a mark's second label line, on this phone only and never sent: NOT SENT, in amber at high
 * priority, while a mark of mine is not sent or not confirmed; otherwise an observation's age by its freshness; else
 * nothing. NOT SENT wins, because a mark only here is the bigger risk.
 */
object Summary {
    /** The line for a mark [notSent] or not, whose age is [freshness] when it ages; null for no line. */
    fun of(
        notSent: Boolean,
        freshness: Freshness?,
    ): SummaryLine? =
        when {
            notSent -> SummaryLine(LineKind.NOT_SENT, Tone.AMBER, high = true)
            freshness == Freshness.FRESH -> SummaryLine(LineKind.AGE, Tone.WHITE, high = true)
            freshness == Freshness.AGING -> SummaryLine(LineKind.AGE, Tone.AMBER, high = true)
            freshness == Freshness.STALE -> SummaryLine(LineKind.STALE, Tone.GREY, high = false)
            else -> null
        }
}
