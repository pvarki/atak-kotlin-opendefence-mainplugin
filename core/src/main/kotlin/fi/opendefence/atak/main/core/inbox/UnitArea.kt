package fi.opendefence.atak.main.core.inbox

/**
 * My unit's area until ODMain has unit boundaries: the Friendly areas of operations drawn for my unit, and [MARK_REACH]
 * around the marks of my unit and the units under it. A drawn area adds to the marks' reach and never takes it away:
 * any enrolled user can draw one for my unit, so one from the network cannot move the area off my unit's marks. Unit
 * boundaries will replace this class behind the same call. Invalid shapes are left out.
 */
class UnitArea(
    areas: List<Shape>,
    marks: List<Shape>,
) {
    private val drawn = areas.filter { it.valid && it.area }
    private val reached = marks.filter { it.valid }

    /** Metres the valid [shape] lies outside the area, 0 inside it; null when no area is drawn and my unit has no marks. */
    fun outside(shape: Shape): Double? =
        (drawn.map { gap(shape, it) } + reached.map { (gap(shape, it) - MARK_REACH).coerceAtLeast(0.0) }).minOrNull()

    companion object {
        /** How far around my unit's marks its area reaches. */
        const val MARK_REACH = 1_000.0
    }
}
