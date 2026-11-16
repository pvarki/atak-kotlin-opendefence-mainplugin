package fi.opendefence.atak.main.core.symbol

/** How an item is drawn: a point with one tap, a line or an area with the pen. */
enum class Geometry { POINT, LINE, AREA }

/** A line without an APP-6D graphic is told apart by its stroke. */
enum class LineStyle { SOLID, DASHED, DOTTED }

/** Which of the popup's kinds offers a graphic: one catalogue each. */
enum class Catalogue { POSITION, ROUTE, AREA }

/** How a kind's picker groups its items: one sheet with a heading per group, so every item is one tap. */
enum class GraphicGroup(
    val catalogue: Catalogue,
) {
    POSITIONS(Catalogue.POSITION),
    POSTS(Catalogue.POSITION),
    FIRES(Catalogue.POSITION),
    GUARDING(Catalogue.POSITION),
    OBSTACLES(Catalogue.POSITION),
    SIGNALS(Catalogue.POSITION),
    MOVEMENT(Catalogue.ROUTE),
    MARCH(Catalogue.ROUTE),
    COMMAND(Catalogue.AREA),
    MANOEUVRE(Catalogue.AREA),
    LINES(Catalogue.AREA),
}

/**
 * What the Position, Route and Area kinds place. Positions: fighting positions, posts, fires, guarding, obstacles and
 * areas, and signals. Routes: an ATAK route and movement graphics, and the march: thresholds, and halt, rest and
 * assembly areas. Areas: command areas, manoeuvre graphics and control lines. Most draw as an APP-6D symbol from [set] and [entity], no two points or lines alike; areas may share
 * one when the name drawn inside tells them apart (`AA TAUKO 1J`). What APP-6D has no graphic for, or ATAK cannot
 * draw (a fighting position, a patrol, a cable), is a plain line in its [style]. [short] starts
 * the default name, e.g. `AS 1R/1J`; [type] goes in the mark's type text (field H on a land unit, V otherwise), drawn
 * beside the symbol, where the symbol alone does not say it, e.g. `5G`.
 */
enum class Graphic(
    val group: GraphicGroup,
    val geometry: Geometry,
    internal val set: SymbolSet?,
    internal val entity: String?,
    val short: String,
    val type: String? = null,
    val style: LineStyle? = null,
) {
    FIGHTING_POSITION(GraphicGroup.POSITIONS, Geometry.LINE, null, null, "AS", style = LineStyle.SOLID),
    ALTERNATE_POSITION(GraphicGroup.POSITIONS, Geometry.LINE, null, null, "VAIHTO-AS", style = LineStyle.DASHED),
    SUPPLEMENTARY_POSITION(GraphicGroup.POSITIONS, Geometry.LINE, null, null, "VARA-AS", style = LineStyle.DOTTED),
    GATHERING_POINT(GraphicGroup.POSITIONS, Geometry.POINT, SymbolSet.CONTROL, "131400", "Y"),
    OBSERVATION_POST(GraphicGroup.POSTS, Geometry.POINT, SymbolSet.CONTROL, "160100", "OP"),
    LISTENING_POST(GraphicGroup.POSTS, Geometry.POINT, SymbolSet.CONTROL, "160204", "LP"),
    FORWARD_OBSERVER(GraphicGroup.POSTS, Geometry.POINT, SymbolSet.CONTROL, "160202", "FO"),
    FIRING_POSITION(GraphicGroup.FIRES, Geometry.POINT, SymbolSet.CONTROL, "250100", "TA"),
    ANTI_TANK_POSITION(GraphicGroup.FIRES, Geometry.POINT, SymbolSet.LAND_EQUIPMENT, "111700", "PST-TA"), // its weapon
    COVER_POINT(GraphicGroup.FIRES, Geometry.POINT, SymbolSet.CONTROL, "160300", "PP"), // peitepiste: see [internal]
    CHECKPOINT(GraphicGroup.GUARDING, Geometry.POINT, SymbolSet.CONTROL, "130300", "CKP"),
    MEETING_POINT(GraphicGroup.GUARDING, Geometry.POINT, SymbolSet.CONTROL, "131100", "RVP"),
    GUARD_POST(GraphicGroup.GUARDING, Geometry.POINT, SymbolSet.CONTROL, "160205", "VP"),
    PATROL_LINE(GraphicGroup.GUARDING, Geometry.LINE, null, null, "PARTIO", style = LineStyle.SOLID),
    RESERVE_MINEFIELD(GraphicGroup.OBSTACLES, Geometry.AREA, SymbolSet.CONTROL, "270707", "VARAMIIN"),
    BASE(GraphicGroup.OBSTACLES, Geometry.AREA, SymbolSet.CONTROL, "120500", "TUKIKOHTA"),
    SATCOM(GraphicGroup.SIGNALS, Geometry.POINT, SymbolSet.LAND_UNIT, "111004", "SATCOM"),
    CELLULAR(GraphicGroup.SIGNALS, Geometry.POINT, SymbolSet.LAND_UNIT, "111001", "5G", type = "5G"),
    COPPER_LINE(GraphicGroup.SIGNALS, Geometry.LINE, null, null, "KUPARI", style = LineStyle.SOLID),
    FIBRE_LINE(GraphicGroup.SIGNALS, Geometry.LINE, null, null, "KUITU", style = LineStyle.DASHED),
    ROUTE(GraphicGroup.MOVEMENT, Geometry.LINE, null, null, "REITTI", style = LineStyle.SOLID), // see [navigable]
    AXIS_OF_ADVANCE(GraphicGroup.MOVEMENT, Geometry.LINE, SymbolSet.CONTROL, "151403", "AKSELI"),
    DIRECTION_OF_ATTACK(GraphicGroup.MOVEMENT, Geometry.LINE, SymbolSet.CONTROL, "140603", "HS"),
    SUPPLY_ROUTE(GraphicGroup.MOVEMENT, Geometry.LINE, SymbolSet.CONTROL, "330300", "MSR"),
    START_THRESHOLD(GraphicGroup.MARCH, Geometry.POINT, SymbolSet.CONTROL, "131600", "LK"),
    ARRIVAL_THRESHOLD(GraphicGroup.MARCH, Geometry.POINT, SymbolSet.CONTROL, "131500", "TK"),
    HALT_AREA(GraphicGroup.MARCH, Geometry.AREA, SymbolSet.CONTROL, "150200", "TAUKO"),
    REST_AREA(GraphicGroup.MARCH, Geometry.AREA, SymbolSet.CONTROL, "150200", "LEPO"),
    ASSEMBLY_AREA(GraphicGroup.MARCH, Geometry.AREA, SymbolSet.CONTROL, "150200", "KOK"),
    AREA_OF_OPERATIONS(GraphicGroup.COMMAND, Geometry.AREA, SymbolSet.CONTROL, "120100", "AO"),
    NAMED_AREA(GraphicGroup.COMMAND, Geometry.AREA, SymbolSet.CONTROL, "120200", "NAI"),
    OBJECTIVE(GraphicGroup.COMMAND, Geometry.AREA, SymbolSet.CONTROL, "151700", "OBJ"),
    BATTLE_POSITION(GraphicGroup.MANOEUVRE, Geometry.AREA, SymbolSet.CONTROL, "151200", "BP"),
    STRONG_POINT(GraphicGroup.MANOEUVRE, Geometry.AREA, SymbolSet.CONTROL, "151203", "SPT"),
    ENGAGEMENT_AREA(GraphicGroup.MANOEUVRE, Geometry.AREA, SymbolSet.CONTROL, "151300", "EA"),
    SUPPORT_BY_FIRE(GraphicGroup.MANOEUVRE, Geometry.LINE, SymbolSet.CONTROL, "152100", "SBF"), // see [supportByFire]
    BOUNDARY(GraphicGroup.LINES, Geometry.LINE, SymbolSet.CONTROL, "110100", "RAJA"),
    PHASE_LINE(GraphicGroup.LINES, Geometry.LINE, SymbolSet.CONTROL, "140300", "PL"),
    LINE_OF_DEPARTURE(GraphicGroup.LINES, Geometry.LINE, SymbolSet.CONTROL, "141000", "LD"),
    LIMIT_OF_ADVANCE(GraphicGroup.LINES, Geometry.LINE, SymbolSet.CONTROL, "140900", "LOA"),
    ;

    /** Whether a post's view all round matters, shown with ATAK's viewshed. */
    val sees: Boolean get() = group == GraphicGroup.POSTS || this == GUARD_POST

    /** Whether it gets a firing area: a fighting position, and a firing or anti-tank position. */
    val firingArea: Boolean get() = this == FIRING_POSITION || this == ANTI_TANK_POSITION || hasGatheringPoint

    /** Whether it is drawn in a colour the user picks, e.g. one patrol's route apart from another's. */
    val coloured: Boolean get() = this == PATROL_LINE

    /** Whether it is for the unit's own use, such as a cover point (peitepiste): a purple point, not APP-6D. */
    val internal: Boolean get() = this == COVER_POINT

    /** Which kind offers it. */
    val catalogue: Catalogue get() = group.catalogue

    /**
     * Whether only our own side places it: a gathering point (Y-piste), a cover point (peitepiste) and a route to
     * navigate are ours by nature. The rest also marks what the enemy, an unknown or a neutral side has: their
     * positions, obstacles and movement.
     */
    val ownOnly: Boolean get() = this == GATHERING_POINT || this == COVER_POINT || this == ROUTE

    /** Whether [identity] can place it. */
    fun placeableBy(identity: Identity): Boolean = identity == Identity.FRIEND || !ownOnly

    /** Whether it is a real ATAK route, which ATAK can navigate along. */
    val navigable: Boolean get() = this == ROUTE

    /** Whether ATAK draws its arrowhead at the first point, so the line drawn goes in reversed: a direction of attack. */
    val tipFirst: Boolean get() = this == DIRECTION_OF_ATTACK

    /** Whether ATAK draws it from an axis's points: tip first, the tail last, and the back of the arrowhead apart. */
    val axis: Boolean get() = this == AXIS_OF_ADVANCE

    /** Whether ATAK draws a support by fire from it: the drawn line is the position, its arrows point ahead. */
    val supportByFire: Boolean get() = this == SUPPORT_BY_FIRE

    /**
     * Whether ATAK writes its abbreviation on the map itself (`AO`, `OBJ`, `PL`…), so its name there leaves the
     * abbreviation out, or it would read `AO AO 1K`.
     */
    val prefixed: Boolean
        get() =
            this in
                setOf(
                    AREA_OF_OPERATIONS,
                    NAMED_AREA,
                    OBJECTIVE,
                    ENGAGEMENT_AREA,
                    PHASE_LINE,
                    LINE_OF_DEPARTURE,
                    LIMIT_OF_ADVANCE,
                    SUPPLY_ROUTE,
                )

    /** Whether, once it is drawn, its unit's units each get a fighting position in it: a halt or a rest. */
    val stationsUnits: Boolean get() = this == HALT_AREA || this == REST_AREA

    /** A fighting position gets a gathering point, its Y-piste, where the unit assembles before moving in. */
    val hasGatheringPoint: Boolean get() = group == GraphicGroup.POSITIONS && geometry == Geometry.LINE

    /** The APP-6D symbol, or null for a plain line. */
    fun symbol(identity: Identity): MilSymbol? = if (set == null || entity == null) null else MilSymbol(identity, set, entity)

    /**
     * What it is called without a typed name: [short] and, on our [own] side, its [unit]'s label, e.g. `OP 1R/1J`, so
     * the map shows whose it is. The enemy's position is not my unit's.
     */
    fun name(
        unit: String?,
        own: Boolean,
    ): String = if (own) listOfNotNull(short, unit).joinToString(" ") else short

    /**
     * What ATAK writes after a [prefixed] graphic's abbreviation: the typed [name], else, on our [own] side, its [unit]'s
     * label, else nothing; null for the rest, which carry their whole name.
     */
    fun designation(
        name: String?,
        unit: String?,
        own: Boolean,
    ): String? = if (prefixed) (name ?: unit?.takeIf { own }).orEmpty() else null

    companion object {
        /** The positions placed most recently, newest first, as [formatRecent] writes them; unknown names left out. */
        fun parseRecent(text: String?): List<Graphic> =
            text.orEmpty().split(',').mapNotNull { name -> entries.firstOrNull { it.name == name } }

        /** As text, which [parseRecent] reads back. */
        fun formatRecent(recent: List<Graphic>): String = recent.joinToString(",") { it.name }

        /** [recent] once [graphic] is placed: it first, then the others, newest first; at most [max]. */
        fun withUse(
            recent: List<Graphic>,
            graphic: Graphic,
            max: Int,
        ): List<Graphic> = (listOf(graphic) + recent.filter { it != graphic }).take(max)

        /** A firing area's name: its position's after `TULIALUE`, as on a Finnish map. */
        fun firingAreaName(position: String): String = "$FIRING_AREA $position"

        private const val FIRING_AREA = "TULIALUE"

        /** Whether ODMain draws [entity] of the control measures as a point: a position point, not a line or area. */
        internal fun isPoint(entity: String): Boolean =
            entries.any {
                it.set == SymbolSet.CONTROL && it.geometry == Geometry.POINT &&
                    it.entity == entity
            }
    }
}
