package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.OrbatUnit

/**
 * Which of my sub-units each report lies near, by place only, for its row's 'near 3J' in my unit's area: inside a
 * Friendly area of operations drawn for a sub-unit; else the sub-unit with a Friendly mark nearest to it within
 * [MARK_REACH]; else none, whoever reported it. The picture on top counts by who reported, not by place: [Origins].
 */
object Sectors {
    const val MARK_REACH = 3_000.0

    /**
     * The sub-unit id of each of [reports] that the picture counts ([Origins.counts]), by key; one near none is left
     * out. Empty unless my unit [myUnitId] was set explicitly and has sub-units. [areasByChild] and [marksByChild] hold,
     * by sub-unit id, the Friendly areas and marks of that sub-unit and the units under it; those of a unit gone from
     * the ORBAT (order of battle) are passed over.
     */
    fun near(
        reports: List<Report>,
        orbat: Orbat,
        myUnitId: String?,
        areasByChild: Map<String, List<Shape>>,
        marksByChild: Map<String, List<Shape>>,
    ): Map<String, String> {
        val mine = orbat.unit(myUnitId) ?: return emptyMap()
        val children = orbat.children(mine.id)
        // Each shape with its box, once for all the reports: a report skips the shapes it cannot be near.
        val areas = children.associate { it.id to boxed(areasByChild[it.id]) { shape -> shape.area } }
        val marks = children.associate { it.id to boxed(marksByChild[it.id]) { true } }
        return reports
            .filter(Origins::counts)
            .mapNotNull { report -> sector(report, children, areas, marks)?.let { report.key to it } }
            .toMap()
    }

    // The valid shapes of [shapes] that [keep] takes, each with its box.
    private fun boxed(
        shapes: List<Shape>?,
        keep: (Shape) -> Boolean,
    ): List<Boxed> = shapes.orEmpty().filter { it.valid && keep(it) }.map { Boxed(it) }

    private fun sector(
        report: Report,
        children: List<OrbatUnit>,
        areas: Map<String, List<Boxed>>,
        marks: Map<String, List<Boxed>>,
    ): String? {
        val shape = report.sighting.shape
        val me = Boxed(shape)
        children
            .firstOrNull { child -> areas.getValue(child.id).any { me.mayReach(it, 0.0) && gap(shape, it.shape) == 0.0 } }
            ?.let { return it.id }
        // The sub-unit with the nearest mark within reach, the first of equals; a mark the report is on ends the walk.
        var nearest: String? = null
        var least = Double.POSITIVE_INFINITY
        for (child in children) {
            for (mark in marks.getValue(child.id)) {
                if (!me.mayReach(mark, MARK_REACH)) continue
                val d = gap(shape, mark.shape)
                if (d > MARK_REACH || d >= least) continue
                if (d == 0.0) return child.id
                nearest = child.id
                least = d
            }
        }
        return nearest
    }
}
