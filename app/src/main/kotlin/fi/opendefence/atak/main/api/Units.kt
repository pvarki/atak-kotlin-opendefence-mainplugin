package fi.opendefence.atak.main.api

import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.handoff.PickState
import fi.opendefence.atak.main.core.handoff.UnitApi
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.OrbatUnit

/**
 * ODMain's answers about its ORBAT to the family plugins (`contract/IN-ATAK.md`, Units), from the setup in use and My
 * unit as they are at that moment. It keeps nothing of a provider's, and sends no ORBAT, mark or position.
 */
internal class Units(
    private val settings: Settings,
    /** Whether draw mode, the pen, the firing-area editor or an ODMain sheet has the screen. */
    private val busy: () -> Boolean,
    /** Says on screen that no units are published for this server yet: a pick then opens no picker. */
    private val noUnits: () -> Unit,
    /** Opens the unit picker on an ORBAT, at a unit, under a title; tells the unit picked, or null when it closed without one. */
    private val picker: (Orbat, String?, String, (OrbatUnit?) -> Unit) -> Unit,
) {
    private var open = false

    /** The reply to [ask]: the unit when it is in the ORBAT in use, and the setup in use. */
    fun answer(ask: UnitApi.Ask): Map<String, String> {
        val id = if (ask.unit == UnitApi.MINE) settings.myUnitId() else ask.unit
        return UnitApi.unitResult(ask.id, ask.unit, setup(), UnitApi.answer(settings.orbat(), id))
    }

    /**
     * Opens the unit picker for [pick] and tells the outcome: BUSY at once, opening nothing, while ODMain has no screen
     * or another pick is open; CANCEL when the picker closes without a unit, or when `under` names none, and at once,
     * opening nothing, while no units are published ([noUnits] says so): the built-in ORBAT is an example. A pick with
     * `mine` sets My unit as ODMain's own Unit setting does.
     */
    fun pick(pick: UnitApi.Pick) {
        if (busy() || open) return reply(pick, PickState.BUSY)
        if (!settings.inUse().unitsPublished) {
            noUnits()
            return reply(pick, PickState.CANCEL)
        }
        val orbat = settings.orbat()
        val under = pick.under
        val shown = if (under == null) orbat else UnitApi.under(orbat, under) ?: return reply(pick, PickState.CANCEL)
        open = true
        picker(shown, pick.at, pick.title) { unit ->
            open = false
            // The setup may have changed while the picker was open: the unit is answered for as it is now, or not picked.
            val answer = unit?.let { UnitApi.answer(settings.orbat(), it.id) }
            if (answer == null) {
                reply(pick, PickState.CANCEL)
            } else {
                if (pick.mine) settings.setMyUnitId(answer.unit)
                reply(pick, PickState.PICKED, answer)
            }
        }
    }

    /** Tells every plugin that the setup in use or My unit changed. */
    fun changed() = broadcast(UnitApi.CHANGED, UnitApi.changed(setup()))

    private fun reply(
        pick: UnitApi.Pick,
        state: PickState,
        answer: UnitApi.Answer? = null,
    ) = broadcast(UnitApi.PICK_RESULT, UnitApi.pickResult(pick.id, state, setup(), answer))

    // The setup in use: its id and version, or `builtin` before an admin's is taken into use.
    private fun setup(): String {
        val meta = settings.inUse().meta
        return UnitApi.setupLabel(meta?.setupId, meta?.version)
    }
}
