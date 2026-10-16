package fi.opendefence.atak.main.core.symbol

/** How the position picker groups its types: one sheet with a heading per group, so every type is one tap. */
enum class PositionGroup { OBSERVATION, CONTROL, FIRES }

/**
 * A friendly position: an APP-6D point control measure. [short] is its abbreviation, which a position's default
 * name starts with, e.g. `OP 1R/1J`.
 */
enum class Position(
    val group: PositionGroup,
    internal val entity: String,
    val short: String,
) {
    OBSERVATION_POST(PositionGroup.OBSERVATION, "160100", "OP"),
    COMBAT_OUTPOST(PositionGroup.OBSERVATION, "160205", "COP"),
    LISTENING_POST(PositionGroup.OBSERVATION, "160204", "LP"),
    FORWARD_OBSERVER(PositionGroup.OBSERVATION, "160202", "FO"),
    CHECKPOINT(PositionGroup.CONTROL, "130300", "CKP"),
    CONTACT_POINT(PositionGroup.CONTROL, "130500", "CP"),
    RALLY_POINT(PositionGroup.CONTROL, "131400", "RLY"),
    FIRING_POINT(PositionGroup.FIRES, "250100", "FP"),
    ;

    fun symbol(identity: Identity): MilSymbol = MilSymbol(identity, SymbolSet.CONTROL, entity)

    companion object {
        /** The position [symbol] draws, if it is one. */
        fun of(symbol: MilSymbol): Position? = entries.firstOrNull { symbol.isControl && it.entity == symbol.entity }
    }
}
