package fi.opendefence.atak.main.core.symbol

/** How an item is drawn: a point with one tap, a line or an area with the pen. */
enum class Geometry { POINT, LINE, AREA }

/** A line without an APP-6D graphic is told apart by its stroke. */
enum class LineStyle { SOLID, DASHED, DOTTED }

/** How the position picker groups its items: one sheet with a heading per group, so every item is one tap. */
enum class PositionGroup { POSITIONS, POSTS, FIRES, GUARDING, OBSTACLES, SIGNALS }

/**
 * What the Position kind places: fighting positions, posts, fires, guarding, obstacles and areas, and signals.
 * Most draw as an APP-6D symbol from [set] and [entity], no two alike; a line APP-6D has no graphic for (a fighting
 * position, a patrol, a cable) is a plain line in its [style]. [short] starts the default name, e.g. `AS 1R/1J`; [type]
 * goes in the APP-6D type field where the symbol alone does not say it, e.g. `5G`.
 */
enum class Position(
    val group: PositionGroup,
    val geometry: Geometry,
    internal val set: SymbolSet?,
    internal val entity: String?,
    val short: String,
    val type: String? = null,
    val style: LineStyle? = null,
) {
    FIGHTING_POSITION(PositionGroup.POSITIONS, Geometry.LINE, null, null, "AS", style = LineStyle.SOLID),
    ALTERNATE_POSITION(PositionGroup.POSITIONS, Geometry.LINE, null, null, "VAIHTO-AS", style = LineStyle.DASHED),
    SUPPLEMENTARY_POSITION(PositionGroup.POSITIONS, Geometry.LINE, null, null, "VARA-AS", style = LineStyle.DOTTED),
    GATHERING_POINT(PositionGroup.POSITIONS, Geometry.POINT, SymbolSet.CONTROL, "131400", "Y"),
    OBSERVATION_POST(PositionGroup.POSTS, Geometry.POINT, SymbolSet.CONTROL, "160100", "OP"),
    LISTENING_POST(PositionGroup.POSTS, Geometry.POINT, SymbolSet.CONTROL, "160204", "LP"),
    FORWARD_OBSERVER(PositionGroup.POSTS, Geometry.POINT, SymbolSet.CONTROL, "160202", "FO"),
    FIRING_POSITION(PositionGroup.FIRES, Geometry.POINT, SymbolSet.CONTROL, "250100", "TA"),
    ANTI_TANK_POSITION(PositionGroup.FIRES, Geometry.POINT, SymbolSet.LAND_EQUIPMENT, "111700", "PST-TA"), // its weapon
    COVER_POINT(PositionGroup.FIRES, Geometry.POINT, SymbolSet.CONTROL, "160300", "PP"), // peitepiste: see [internal]
    CHECKPOINT(PositionGroup.GUARDING, Geometry.POINT, SymbolSet.CONTROL, "130300", "CKP"),
    MEETING_POINT(PositionGroup.GUARDING, Geometry.POINT, SymbolSet.CONTROL, "131100", "RVP"),
    GUARD_POST(PositionGroup.GUARDING, Geometry.POINT, SymbolSet.CONTROL, "160205", "VP"),
    PATROL_LINE(PositionGroup.GUARDING, Geometry.LINE, null, null, "PARTIO", style = LineStyle.SOLID),
    RESERVE_MINEFIELD(PositionGroup.OBSTACLES, Geometry.AREA, SymbolSet.CONTROL, "270707", "VARAMIIN"),
    BASE(PositionGroup.OBSTACLES, Geometry.AREA, SymbolSet.CONTROL, "120500", "TUKIKOHTA"),
    SATCOM(PositionGroup.SIGNALS, Geometry.POINT, SymbolSet.LAND_UNIT, "111004", "SATCOM"),
    CELLULAR(PositionGroup.SIGNALS, Geometry.POINT, SymbolSet.LAND_UNIT, "111001", "5G", type = "5G"),
    COPPER_LINE(PositionGroup.SIGNALS, Geometry.LINE, null, null, "KUPARI", style = LineStyle.SOLID),
    FIBRE_LINE(PositionGroup.SIGNALS, Geometry.LINE, null, null, "KUITU", style = LineStyle.DASHED),
    ;

    /** Whether a post's view all round matters, shown with ATAK's viewshed. */
    val sees: Boolean get() = group == PositionGroup.POSTS || this == GUARD_POST

    /** Whether it gets a firing area: a fighting position, and a firing or anti-tank position. */
    val firingArea: Boolean get() = this == FIRING_POSITION || this == ANTI_TANK_POSITION || hasGatheringPoint

    /** Whether it is drawn in a colour the user picks, e.g. one patrol's route apart from another's. */
    val coloured: Boolean get() = this == PATROL_LINE

    /** Whether it is for the unit's own use, such as a peitepiste: a purple point, not an APP-6D symbol. */
    val internal: Boolean get() = this == COVER_POINT

    /** A fighting position gets a gathering point, its Y-piste, where the unit assembles before moving in. */
    val hasGatheringPoint: Boolean get() = group == PositionGroup.POSITIONS && geometry == Geometry.LINE

    /** The APP-6D symbol, or null for a plain line. */
    fun symbol(identity: Identity): MilSymbol? = if (set == null || entity == null) null else MilSymbol(identity, set, entity)

    companion object {
        /** Whether ODMain draws [entity] of the control measures as a point: a position point, not a line or area. */
        internal fun isPoint(entity: String): Boolean =
            entries.any {
                it.set == SymbolSet.CONTROL && it.geometry == Geometry.POINT &&
                    it.entity == entity
            }
    }
}
