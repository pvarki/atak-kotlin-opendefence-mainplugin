package fi.opendefence.atak.main.core.inbox

/** The [anchor] of an area nearest to something, and [metres] to it: 0 inside a drawn area. */
data class Reach(
    val anchor: Shape,
    val metres: Double,
)

/**
 * My unit's area until Plan's boundaries exist (S3, owner question 6): the Friendly areas of operations drawn for my
 * unit; when none is drawn, [MARK_REACH] around the marks of my unit and the units under it. S3 swaps this class for
 * Plan's boundaries behind the same calls. Invalid shapes are left out.
 */
class UnitArea(
    areas: List<Shape>,
    marks: List<Shape>,
) {
    private val drawn = areas.filter { it.valid && it.area }
    private val anchors = drawn.ifEmpty { marks.filter { it.valid } }

    /** Nothing to measure from: no area is drawn and my unit has no marks. */
    val isEmpty: Boolean get() = anchors.isEmpty()

    /** The anchor nearest to the valid [shape], or null when the area [isEmpty]. */
    fun nearest(shape: Shape): Reach? = anchors.map { Reach(it, gap(shape, it)) }.minByOrNull { it.metres }

    /** Metres the valid [shape] lies outside the area, 0 inside it; null when the area [isEmpty]. */
    fun outside(shape: Shape): Double? {
        val reach = nearest(shape) ?: return null
        return if (drawn.isEmpty()) (reach.metres - MARK_REACH).coerceAtLeast(0.0) else reach.metres
    }

    fun contains(shape: Shape): Boolean = outside(shape) == 0.0

    companion object {
        /** How far around my unit's marks its area reaches when none is drawn. */
        const val MARK_REACH = 1_000.0
    }
}
