package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.symbol.COUNTS
import fi.opendefence.atak.main.core.symbol.CotTypes
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.Sizing
import fi.opendefence.atak.main.core.symbol.Status
import fi.opendefence.atak.main.core.symbol.parseSidc
import fi.opendefence.atak.main.core.symbol.symbolOfType

/**
 * What `:app` reads off a map item for Edit, as plain text: its [title], its [remarks], the metadata [metas] under
 * the keys [MarkReader.KEYS] and its CoT [type]. The item may have been changed by a feed's owner since, so all of it is
 * untrusted.
 */
data class ItemFacts(
    val title: String?,
    val remarks: String?,
    val metas: Map<String, String>,
    /** Its CoT type, for a code that does not parse. */
    val type: String? = null,
)

/**
 * The marker popup's state for a mark, read from its item; null where it could not be read, and the popup then keeps
 * its own value.
 */
data class MarkFill(
    /** A point's symbol, as ODMain draws it, with its count. */
    val symbol: MilSymbol?,
    /** Its state, from its APP-6D code: a line's or an area's too, whose code [symbol] does not read. */
    val status: Status?,
    /**
     * The placing DTG, kept on Save: the remarks' first line, else the stamp an older mark's title starts with; null
     * when neither has one.
     */
    val dtg: String?,
    /** The name after an older mark's stamp, without the count an air symbol's title starts with. */
    val name: String?,
    /** The user's description: the remarks after the DTG. */
    val remarks: String?,
    /** The equipment type: APP-6D field V, or H on a land unit, where ATAK draws no V. */
    val equipmentType: String?,
    /** Degrees true. */
    val heading: Int?,
    /** What `__odmain` carried: count, activity, heading, owner and unit. */
    val observation: Observation?,
    /** A plain coloured point's colour, as ODMain draws a unit's own point. */
    val colour: Int?,
)

/**
 * Reads an item's metadata into the popup's state (Edit fills the same popup from the mark). It takes the symbol from
 * the item's code, or else from its CoT type through the mapping table. It never throws.
 */
object MarkReader {
    private const val MODIFIER = "milsym.modifier."
    private const val COUNT = MODIFIER + UnitModifiers.COUNT
    private const val INFO = MODIFIER + UnitModifiers.INFO
    private const val TYPE = MODIFIER + UnitModifiers.TYPE
    private const val DIRECTION = "milsym.modifier.Q"
    private const val ICON = "iconsetpath"
    private val SPOT = Regex("COT_MAPPING_SPOTMAP/b-m-p-s-m/(-?[0-9]{1,10})")
    private val DEGREES = Regex("[0-9]{1,3}")
    private val CODE = Regex("[0-9]{20}")
    private const val STATUS = 6 // the code's status digit

    /** The metadata keys [read] uses: `:app` copies only these. */
    val KEYS: List<String> = listOf(MetaKeys.MILSYM, COUNT, INFO, TYPE, DIRECTION, ICON) + MetaKeys.OBSERVATION

    fun read(
        facts: ItemFacts,
        table: CotTypes = CotTypes.NONE_KNOWN,
    ): MarkFill {
        val metas = facts.metas
        val (stamp, rest) = facts.title?.let(::splitStamp) ?: (null to null)
        val (dtg, text) = Remarks.split(facts.remarks)
        val observation = MetaKeys.observation { metas[it] }.takeIf { it.isNotEmpty() }?.let(OdmainDetail::decodeObservation)
        val direction = metas[DIRECTION]?.takeIf(DEGREES::matches)?.toInt()?.takeIf { it in 0..MAX_DEGREES }
        // A count drawn as field C, else the one `__odmain` carries: air has no C.
        val count = metas[COUNT]?.let { OdmainDetail.number(it, COUNTS) } ?: observation?.count
        val read = metas[MetaKeys.MILSYM]?.let(::parseSidc) ?: facts.type?.let { symbolOfType(it, table) }
        val symbol = read?.let { if (it.set.sizing == Sizing.COUNT) it.copy(count = count) else it }
        return MarkFill(
            symbol = symbol,
            status =
                metas[MetaKeys.MILSYM]?.takeIf(CODE::matches)?.let { code -> Status.entries.firstOrNull { it.sidc == code[STATUS] } }
                    ?: symbol?.status,
            dtg = dtg ?: stamp,
            name = rest?.let { symbol?.untitled(it) ?: it }?.takeIf(::isMarkName),
            remarks = text,
            equipmentType = metas[TYPE]?.takeIf(::isMarkName) ?: metas[INFO]?.takeIf(::isMarkName),
            heading = observation?.heading ?: direction,
            observation = observation,
            colour =
                metas[ICON]
                    ?.let { SPOT.matchEntire(it) }
                    ?.groupValues
                    ?.get(1)
                    ?.toIntOrNull(),
        )
    }

    /** The APP-6D code [sidc], a line's or an area's too, in [status]; null when it is not a 20-digit code. */
    fun withStatus(
        sidc: String,
        status: Status,
    ): String? = sidc.takeIf(CODE::matches)?.replaceRange(STATUS, STATUS + 1, status.sidc.toString())

    private const val MAX_DEGREES = 359
}
