package fi.opendefence.atak.main.core.orbat

import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.UnitType

/**
 * A unit an admin adds with one tap, already filled: what the dashed “+ 5J like 4J” row and the add tiles show, made
 * by [Orbat.proposal] and added by [Orbat.addFilled], which checks it again against the ORBAT as it is then.
 */
class Proposal internal constructor(
    // The new unit first, then the units under it, parents first, with the ids of what they were copied from.
    internal val units: List<OrbatUnit>,
    /** The sibling it is filled like, for “like 4J”; null when it comes from a template or alone. */
    val like: String?,
    /** The template's name when a sibling has it, so the new unit is numbered instead: KRHJ for 2KRHJ. */
    val renamedFrom: String?,
    /** The sibling it goes after, where its row sits: the last numbered one with its letter; null for the end. */
    val after: String?,
) {
    /** The new unit's name, e.g. 5J. */
    val designation: String get() = units.first().designation

    /** The new unit's symbol. */
    val symbol: MilSymbol get() = units.first().symbol

    /** How many units it adds, itself included. */
    val size: Int get() = units.size
}

/**
 * A tile of the dashed row's ⋯ sheet, made by [Orbat.addOptions]: the unit it adds, named after its [template], else
 * after its [type]. [used] when a unit of that type is there already.
 */
class AddOption internal constructor(
    val proposal: Proposal,
    val template: Template?,
    val type: UnitType?,
    val used: Boolean,
)
