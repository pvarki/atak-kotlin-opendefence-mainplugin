package fi.opendefence.atak.main.core

/**
 * Moves a toolbar that ran the one-marker-tool build (2026-10-21) back to two tools (owner, 2026-10-21): Enemy takes the
 * marker button's slot and Friendly the first free one, never over another button. The marker button is gone, so this
 * happens once; a toolbar without it stays as it is.
 */
object TwoTools {
    /** The one marker tool's toolbar reference, which ATAK keeps as an empty stand-in. */
    const val MARKER = "fi.opendefence.atak.main.marker"

    /**
     * The toolbar after the move, from [slots], each slot's reference left to right, null for an empty one; null when
     * there is no marker button. A tool already on the toolbar stays where it is.
     */
    fun back(
        slots: List<String?>,
        enemy: String,
        friendly: String,
    ): List<String?>? {
        val marker = slots.indexOf(MARKER)
        if (marker < 0) return null
        val after = slots.map { it.takeUnless { reference -> reference == MARKER } }.toMutableList()
        if (enemy !in after) after[marker] = enemy
        if (friendly !in after) after.indexOf(null).takeIf { it >= 0 }?.let { after[it] = friendly }
        return after
    }
}
