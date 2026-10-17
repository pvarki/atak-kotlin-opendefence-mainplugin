package fi.opendefence.atak.main.core.config

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.OrbatUnit

/** The map card for a list just accepted. */
sealed interface Card {
    /** The list changed. [label] is My unit's in it, or null when none is set. */
    data class Updated(
        val label: String?,
    ) : Card

    /** As [Updated], from another publisher than the list before, which [was] published. */
    data class NewPublisher(
        val label: String?,
        val was: String,
    ) : Card

    /** My unit, [oldLabel], is gone, by id and by designation path: the user picks again. Nothing guesses. */
    data class UnitGone(
        val oldLabel: String,
    ) : Card
}

/** What a newly accepted list means for this phone's user. */
object Arrival {
    /**
     * My unit's id in [current]: the same id while it is there, renamed or moved; else the one unit with the same
     * designation path, the top unit's included; else null.
     */
    fun myUnit(
        previous: Setup,
        current: Setup,
        myUnitId: String?,
    ): String? {
        current.orbat.unit(myUnitId)?.let { return it.id }
        val old = previous.orbat.unit(myUnitId) ?: return null
        val path = path(previous.orbat, old)
        return current.orbat.units
            .filter { path(current.orbat, it) == path }
            .singleOrNull()
            ?.id
    }

    /**
     * The card after [current] replaced [previous] (the accepted list, or [Setup.BUILT_IN]), or null on the phone that
     * published it.
     */
    fun card(
        previous: Setup,
        current: Setup,
        myUnitId: String?,
        ownPublish: Boolean,
    ): Card? {
        if (ownPublish) return null
        val old = previous.orbat.unit(myUnitId)
        val mine = current.orbat.unit(myUnit(previous, current, myUnitId))
        if (old != null && mine == null) return Card.UnitGone(previous.orbat.label(old))
        val label = mine?.let { current.orbat.label(it) }
        val was = previous.meta?.publisher
        val now = current.meta?.publisher
        return if (was != null && now != null && now != was) Card.NewPublisher(label, was) else Card.Updated(label)
    }

    // Each designation from the top down: a list, so a '/' inside one cannot make two paths alike.
    private fun path(
        orbat: Orbat,
        unit: OrbatUnit,
    ): List<String> = (orbat.ancestors(unit) + unit).map { it.designation }
}
