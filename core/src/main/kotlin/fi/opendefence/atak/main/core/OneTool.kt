package fi.opendefence.atak.main.core

/**
 * Replaces, on a toolbar, the user's or an admin's loadout, the [RETIRED] references of the Enemy and Friendly tools
 * that pre-release ODMain builds had with the one Markers tool: it takes Enemy's slot, else Friendly's, and the two
 * come off, never over another button. A toolbar without them stays as it is.
 */
object OneTool {
    /** The Enemy and Friendly tools' toolbar references, which ATAK keeps as empty stand-ins; Enemy's first. */
    val RETIRED = listOf("fi.opendefence.atak.main.enemy", "fi.opendefence.atak.main.friendly")

    /**
     * The toolbar after the move, from [slots], each slot's reference left to right, null for an empty one; null when
     * neither retired button is on it. A [marker] already on the toolbar stays where it is.
     */
    fun merged(
        slots: List<String?>,
        marker: String,
    ): List<String?>? {
        val slot = RETIRED.map(slots::indexOf).firstOrNull { it >= 0 } ?: return null
        val after = slots.map { it.takeUnless { reference -> reference in RETIRED } }.toMutableList()
        if (marker !in after) after[slot] = marker
        return after
    }
}
