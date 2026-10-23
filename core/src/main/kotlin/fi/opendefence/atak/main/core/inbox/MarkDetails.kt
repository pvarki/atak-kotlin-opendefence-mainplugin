package fi.opendefence.atak.main.core.inbox

import kotlin.math.abs

/**
 * What a Timelines mark's details sheet says of its item, besides its symbol, name, change and status words, which
 * `:app` words as the mark and the card do: when it was [observed], where that says more than the change's time; who
 * added it, [by]; where it is, [place]; and whether it offers Close and go to, [goes]. Memory only.
 */
data class MarkDetails(
    val observed: Long?,
    val by: MarkBy?,
    val place: Whereabouts?,
    val goes: Boolean,
) {
    companion object {
        /** An observation within this long of the change is the change's own time, said once. */
        const val SAME_MS = 60_000L

        /**
         * The details of a mark's item, its change at [at] epoch milliseconds, [removed] or not: [observed] when given
         * and over [SAME_MS] apart from the change; who added it, by its [author] as the Inbox gives it ([MarkBy.of]),
         * else the callsign the seen log keeps, [sender]; its place, of the first valid of [shapes], the map's, its
         * copy's, the place its history last gave, measured from [me]. Close and go to only for an item not removed
         * with a place, whose card [opens].
         */
        fun of(
            at: Long,
            removed: Boolean,
            observed: Long?,
            author: Author?,
            sender: String?,
            shapes: List<Shape?>,
            me: Point?,
            opens: Boolean,
        ): MarkDetails {
            val place = shapes.firstNotNullOfOrNull { it?.let { s -> Whereabouts.of(s, me) } }
            return MarkDetails(
                observed?.takeIf { abs(at - it) > SAME_MS },
                MarkBy.of(author, sender),
                place,
                !removed && opens && place != null,
            )
        }
    }
}
