package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.OrbatUnit

/**
 * Which of my sub-units each report lies near, by place only, for its row's 'near 3J' in my unit's area: inside a
 * Friendly area of operations drawn for a sub-unit; else the sub-unit with a Friendly mark nearest to it within
 * [MARK_REACH]; else none, whoever reported it. Unit boundaries, once ODMain has them, will come first. The picture on
 * top counts by who reported, not by place: [Origins].
 */
object Sectors {
    const val MARK_REACH = 3_000.0

    /**
     * The sub-unit id of each of [reports] that the picture counts ([Origins.counts]), by key; one near none is left
     * out. Empty unless my unit [myUnitId] was set explicitly and has sub-units. [areasByChild] and [marksByChild] hold,
     * by sub-unit id, the Friendly areas and marks of that sub-unit and the units under it; those of a unit gone from
     * the ORBAT are passed over.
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
        return reports
            .filter(Origins::counts)
            .mapNotNull { report -> sector(report, children, areasByChild, marksByChild)?.let { report.key to it } }
            .toMap()
    }

    private fun sector(
        report: Report,
        children: List<OrbatUnit>,
        areasByChild: Map<String, List<Shape>>,
        marksByChild: Map<String, List<Shape>>,
    ): String? {
        val shape = report.sighting.shape
        children
            .firstOrNull { child -> areasByChild[child.id].orEmpty().any { it.valid && it.area && gap(shape, it) == 0.0 } }
            ?.let { return it.id }
        return children
            .flatMap { child -> marksByChild[child.id].orEmpty().filter { it.valid }.map { child.id to gap(shape, it) } }
            .filter { it.second <= MARK_REACH }
            .minByOrNull { it.second }
            ?.first
    }
}
