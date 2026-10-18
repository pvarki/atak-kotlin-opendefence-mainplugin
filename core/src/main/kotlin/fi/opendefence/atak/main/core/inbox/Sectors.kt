package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.OrbatUnit
import fi.opendefence.atak.main.core.relevance.Freshness
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Status

/** One cell of the enemy picture: a sub-unit, or No sector when [unit] is null. */
data class Cell(
    val unit: OrbatUnit?,
    /** Its fresh reports of any distance, neither anticipated nor destroyed: marks, not soldiers. */
    val count: Int,
    /** One of them is unread: the cell's dot. */
    val unread: Boolean,
    /** The newest one's time, epoch milliseconds. */
    val newest: Long?,
)

/** The enemy picture by sub-unit, on top of a leader's Inbox. */
data class Picture(
    /** The sub-units' echelon, for the heading: reported per squad, per platoon, per company… */
    val echelon: Echelon,
    /** One cell per direct sub-unit in ORBAT order, then No sector. */
    val cells: List<Cell>,
    /** Each counted report's sub-unit id, null for No sector: the row caption's 'near 3J' and one cell's list. */
    val sectors: Map<String, String?>,
) {
    /** The cells the sheet shows: the first [MAX_CELLS] sub-units, then No sector, so a battalion stays readable. */
    val shown: List<Cell> get() = cells.dropLast(1).take(MAX_CELLS) + cells.last()

    companion object {
        const val MAX_CELLS = 11
    }
}

/**
 * Which sub-unit's sector each report lies in, decided per report (owner question 6): inside a Friendly area of
 * operations drawn for a sub-unit; else the sub-unit with a Friendly mark nearest to it within [MARK_REACH]; else the
 * sub-unit above the unit that reported it; else No sector. S3 puts Plan's boundaries in as the first rule.
 */
object Sectors {
    const val MARK_REACH = 3_000.0

    /**
     * The picture for my unit [myUnitId], from [reports] such as [Inbox.reports]: null unless my unit was set explicitly
     * (never the ORBAT root as a fallback, which would give an unassigned fighter the whole company) and has sub-units.
     * [areasByChild] and [marksByChild] hold, by sub-unit id, the Friendly areas and marks of that sub-unit and the units
     * under it; those of a unit gone from the ORBAT are passed over.
     */
    fun group(
        reports: List<Report>,
        orbat: Orbat,
        myUnitId: String?,
        areasByChild: Map<String, List<Shape>>,
        marksByChild: Map<String, List<Shape>>,
    ): Picture? {
        val mine = orbat.unit(myUnitId) ?: return null
        val children = orbat.children(mine.id).ifEmpty { return null }
        val counted =
            reports.filter {
                it.standing == Standing.LIVE &&
                    it.freshness != Freshness.STALE &&
                    it.sighting.status == Status.PRESENT &&
                    it.sighting.shape.valid
            }
        val sectors = counted.associate { it.key to sector(it, children, orbat, areasByChild, marksByChild) }
        val cells =
            (children + null).map { child ->
                val held = counted.filter { sectors[it.key] == child?.id }
                Cell(child, held.size, held.any { it.unread }, held.maxOfOrNull { it.time })
            }
        val echelon = children.groupBy { it.symbol.echelon }.maxBy { it.value.size }.key
        return Picture(echelon, cells, sectors)
    }

    private fun sector(
        report: Report,
        children: List<OrbatUnit>,
        orbat: Orbat,
        areasByChild: Map<String, List<Shape>>,
        marksByChild: Map<String, List<Shape>>,
    ): String? {
        val shape = report.sighting.shape
        children
            .firstOrNull { child -> areasByChild[child.id].orEmpty().any { it.valid && it.area && gap(shape, it) == 0.0 } }
            ?.let { return it.id }
        children
            .flatMap { child -> marksByChild[child.id].orEmpty().filter { it.valid }.map { child.id to gap(shape, it) } }
            .filter { it.second <= MARK_REACH }
            .minByOrNull { it.second }
            ?.let { return it.first }
        val reporter = orbat.unit(report.sighting.reporterUnit) ?: return null
        val chain = (orbat.ancestors(reporter) + reporter).map { it.id }
        return children.firstOrNull { it.id in chain }?.id
    }
}
