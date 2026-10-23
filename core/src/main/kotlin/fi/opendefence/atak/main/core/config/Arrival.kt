package fi.opendefence.atak.main.core.config

/** The map card for a list just accepted. */
sealed interface Card {
    /** The list changed. [label] is My unit's in it, or null when none is set. */
    data class Updated(
        val label: String?,
    ) : Card

    /** The list changed, published by [now], another publisher than the list before, which [was] published. */
    data class NewPublisher(
        val now: String,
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
     * My unit's id in [current]: the same id while it is there, renamed or moved; else the one unit with its
     * designation path, the top unit's included, in any case, as Start over keeps ids: its path in [draft], the admin's
     * draft that this phone published [current] from before its units took ids of their own ([Draft.ownIds]), else in
     * [previous]; else null. [draft] counts only while this phone holds it in memory: after a restart before this phone
     * takes its own publish, as it may after a read-back that showed another setup, only [previous] counts, and [card]
     * asks the user to pick again when that finds none, as on every other phone.
     */
    fun myUnit(
        previous: Setup,
        current: Setup,
        myUnitId: String?,
        draft: Setup? = null,
    ): String? {
        val mine = myUnitId ?: return null
        current.orbat.unit(mine)?.let { return mine }
        return listOfNotNull(draft, previous).firstNotNullOfOrNull { current.orbat.idsByPath(it.orbat)[mine] }
    }

    /**
     * The card after [current] replaced [previous] (the accepted list, or [Setup.BUILT_IN]), with My unit found as
     * [myUnit] finds it. On the phone that published [current] from [draft] only [Card.UnitGone], else null: its toast
     * told the rest.
     */
    fun card(
        previous: Setup,
        current: Setup,
        myUnitId: String?,
        draft: Setup? = null,
    ): Card? {
        val old = previous.orbat.unit(myUnitId)
        val mine = current.orbat.unit(myUnit(previous, current, myUnitId, draft))
        if (old != null && mine == null) return Card.UnitGone(previous.orbat.label(old))
        if (draft != null) return null
        val was = previous.meta?.publisher
        val now = current.meta?.publisher
        if (was != null && now != null && now != was) return Card.NewPublisher(now, was)
        return Card.Updated(mine?.let { current.orbat.label(it) })
    }
}
