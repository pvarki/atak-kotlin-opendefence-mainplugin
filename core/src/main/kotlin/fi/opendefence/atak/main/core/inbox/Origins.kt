package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.orbat.OrbatUnit
import fi.opendefence.atak.main.core.relevance.Freshness
import fi.opendefence.atak.main.core.symbol.Status

/** One cell of the enemy picture: a sub-unit of mine, my unit itself (its HQ), or Others when [unit] is null. */
data class Cell(
    val unit: OrbatUnit?,
    /** Its fresh reports of any distance, neither anticipated nor destroyed: marks, not soldiers. */
    val count: Int,
    /** One of them is unread: the cell's dot. */
    val unread: Boolean,
    /** The newest one's time, epoch milliseconds. */
    val newest: Long?,
)

/** The enemy picture by who first reported it, on top of a leader's Inbox. */
data class Picture(
    /** My unit: its own cell holds what it reported itself, through none of its sub-units. */
    val mine: OrbatUnit,
    /**
     * One cell per direct sub-unit in ORBAT order, the first [MAX_SUB_UNITS] only, so a battalion stays readable; then
     * my unit's, then Others.
     */
    val cells: List<Cell>,
    /** Each counted report's cell, by key: a sub-unit's id, my unit's, or null for Others. */
    val origins: Map<String, String?>,
) {
    /** The grid's columns for [cells]: four, or three where that leaves fewer empty places in its last row. */
    val columns: Int get() = if (gaps(cells.size, 3) < gaps(cells.size, 4)) 3 else 4

    /** The grid's rows of [columns]. */
    val rows: Int get() = (cells.size + columns - 1) / columns

    /**
     * Whether each cell puts its count beside its name, on one line: on a phone [turned] on its side, where more than
     * [MAX_ROWS_TURNED] rows of cells, each a name over a count, would not fit under the heading.
     */
    fun oneLine(turned: Boolean): Boolean = turned && rows > MAX_ROWS_TURNED

    /** A cell's name: a sub-unit's designation; my unit's own as its headquarters, e.g. `1K HQ`; null for Others. */
    fun name(cell: Cell): String? = cell.unit?.let { if (it.id == mine.id) "${it.designation} HQ" else it.designation }

    /**
     * The name over a cell's list: a sub-unit's with the units above it, as [Orbat.label] gives them, e.g. `1R/1J`; my
     * unit's own just as its [name], `1R HQ`, since `1R/1J HQ` would read as 1R of the 1J HQ.
     */
    fun title(
        cell: Cell,
        orbat: Orbat,
    ): String? = if (cell.unit?.id == mine.id) name(cell) else cell.unit?.let(orbat::label)

    private fun gaps(
        cells: Int,
        columns: Int,
    ) = (columns - cells % columns) % columns

    companion object {
        const val MAX_SUB_UNITS = 10
        const val MAX_ROWS_TURNED = 2
    }
}

/**
 * The enemy picture by who first reported each report: the ORBAT unit its `__odmain` `u` names, set by the device that
 * placed it to its own unit and kept through edits and every copy, rolled up to my direct sub-units. A report counts
 * for the sub-unit it was made in or under, however it reached this device; one made in my unit but in none of its
 * sub-units, for my unit itself; one from outside my unit, from a unit my ORBAT does not know, with no unit, or from my
 * eleventh or a later sub-unit, which has no cell, under Others. The unit is the sender's word, as the owner is: it
 * steers counts, never trust.
 */
object Origins {
    /**
     * The picture for my unit [myUnitId], from [reports] such as [Inbox.pictured], this phone's own included: null unless
     * my unit was set explicitly (never the ORBAT root as a fallback, which would give an unassigned fighter the whole
     * company) and has sub-units.
     */
    fun group(
        reports: List<Report>,
        orbat: Orbat,
        myUnitId: String?,
    ): Picture? {
        val mine = orbat.unit(myUnitId) ?: return null
        val children = orbat.children(mine.id).ifEmpty { return null }
        val counted = reports.filter(::counts)
        val listed = children.take(Picture.MAX_SUB_UNITS)
        val cellIds = listed.mapTo(HashSet()) { it.id } + mine.id
        val origins =
            counted.associate {
                it.key to
                    origin(it.sighting.reporterUnit, mine, children, orbat)?.takeIf { id ->
                        id in cellIds
                    }
            }
        val cells =
            (listed + mine + null).map { unit ->
                val held = counted.filter { origins[it.key] == unit?.id }
                Cell(unit, held.size, held.any { it.unread }, held.maxOfOrNull { it.time })
            }
        return Picture(mine, cells, origins)
    }

    /**
     * Who reported a report, as its row in a cell's list names them: "you" for one of this phone's [own] reports; else
     * [received], Received's author of it, which knows who first added a feed item, when it names someone; else what its
     * map item's [facts] tell ([Author.of]); else no one. A name is the sender's word, as the unit is.
     */
    fun author(
        own: Boolean,
        received: Author?,
        facts: AuthorFacts?,
    ): Author =
        when {
            own -> Author(Author.How.YOU)
            received != null && received.by?.name != null -> received
            else -> facts?.let(Author::of) ?: Author(Author.How.NONE)
        }

    /** Whether the picture counts [report], at any distance: on the map as an enemy, fresh or ageing, present, valid. */
    fun counts(report: Report): Boolean =
        report.standing == Standing.LIVE &&
            report.freshness != Freshness.STALE &&
            report.sighting.status == Status.PRESENT &&
            report.sighting.shape.valid

    // The cell of a report made in the unit [id]: the sub-unit of mine that is it or is above it; my unit, when it is
    // mine; else null, Others.
    private fun origin(
        id: String?,
        mine: OrbatUnit,
        children: List<OrbatUnit>,
        orbat: Orbat,
    ): String? {
        val reporter = orbat.unit(id) ?: return null
        val chain = (orbat.ancestors(reporter) + reporter).map { it.id }
        return children.firstOrNull { it.id in chain }?.id ?: mine.id.takeIf { it == reporter.id }
    }
}
