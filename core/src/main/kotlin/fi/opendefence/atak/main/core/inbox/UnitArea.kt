package fi.opendefence.atak.main.core.inbox

/**
 * My unit's area, taken from the map, since ODMain keeps no unit boundaries: the Friendly areas of operations drawn for
 * my unit, and [MARK_REACH] around the marks of my unit and the units under it. A drawn area adds to the marks' reach
 * and never takes it away: any enrolled user can draw one for my unit, so one from the network cannot move the area off
 * my unit's marks. Invalid shapes are left out.
 */
class UnitArea internal constructor(
    areas: List<Shape>,
    marks: List<Shape>,
    // How far apart two shapes are: [gap], but for a test that counts the shapes measured.
    private val gaps: Gaps,
) {
    constructor(areas: List<Shape>, marks: List<Shape>) : this(areas, marks, ExactGaps)

    // Each shape with its box, kept once: the segments of a shape the report cannot be near are not walked.
    private val drawn = areas.filter { it.valid && it.area }.map { Boxed(it) }
    private val reached = marks.filter { it.valid }.map { Boxed(it) }

    /**
     * Metres the valid [shape] lies outside the area, 0 inside it; null with no area drawn and no mark of my unit. Exact
     * up to [Band.AREA_OUT], the farthest the bands compare: beyond that, only some larger figure, [Double.POSITIVE_INFINITY]
     * when every shape is far off. Ends at the first shape the report is inside.
     */
    fun outside(shape: Shape): Double? {
        if (drawn.isEmpty() && reached.isEmpty()) return null
        val me = Boxed(shape)
        var least = Double.POSITIVE_INFINITY
        for (area in drawn) {
            if (!me.mayReach(area, Band.AREA_OUT)) continue
            least = minOf(least, gaps.between(shape, area.shape))
            if (least == 0.0) return 0.0
        }
        for (mark in reached) {
            if (!me.mayReach(mark, Band.AREA_OUT + MARK_REACH)) continue
            least = minOf(least, (gaps.between(shape, mark.shape) - MARK_REACH).coerceAtLeast(0.0))
            if (least == 0.0) return 0.0
        }
        return least
    }

    companion object {
        /** How far around my unit's marks its area reaches. */
        const val MARK_REACH = 1_000.0
    }
}
