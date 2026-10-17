package fi.opendefence.atak.main.core.symbol

/** Standard identity: its APP-6D code digit and the CoT affiliation letter. */
enum class Identity(
    internal val sidc: Char,
    internal val cot: Char,
) {
    UNKNOWN('1', 'u'),
    FRIEND('3', 'f'),
    NEUTRAL('4', 'n'),
    HOSTILE('6', 'h'),
    ;

    companion object {
        /**
         * A mark's identity, from any TAK client: its CoT type's second atom (`h`, `s`, `j` and `k` hostile, `u` and
         * `p` unknown, `n` neutral, `f` and `a` friend), and the identity digit of its 20-digit APP-6D [sidc], if it
         * has one. Null when neither tells, or when the two disagree.
         */
        fun fromCotType(
            type: String,
            sidc: String? = null,
        ): Identity? {
            val atom = type.takeIf { it.length >= 3 && it.startsWith("a-") && (it.length == 3 || it[3] == '-') }?.get(2)
            val byType =
                when (atom) {
                    'h', 's', 'j', 'k' -> HOSTILE
                    'u', 'p' -> UNKNOWN
                    'n' -> NEUTRAL
                    'f', 'a' -> FRIEND
                    else -> null
                }
            val digit = sidc?.takeIf { it.length == 20 && it.all { c -> c in '0'..'9' } }?.get(3)
            val byCode =
                when (digit) {
                    '0', '1' -> UNKNOWN
                    '2', '3' -> FRIEND
                    '4' -> NEUTRAL
                    '5', '6' -> HOSTILE
                    else -> null
                }
            return if (byType == null || byCode == null || byType == byCode) byType ?: byCode else null
        }
    }
}

/**
 * Echelon amplifier, APP-6D code digits 9 and 10. Finnish units follow the SML: a ryhmä (squad) is [SECTION], two
 * dots, and a partio (patrol, about three) is [SQUAD], one dot.
 */
enum class Echelon(
    internal val sidc: String,
) {
    NONE("00"),
    TEAM("11"),
    SQUAD("12"),
    SECTION("13"),
    PLATOON("14"),
    COMPANY("15"),
    BATTALION("16"),
    REGIMENT("17"),
    BRIGADE("18"),
}

/** APP-6D symbol sets ODMain draws, with the CoT type for a set when [MilSymbol] knows nothing closer. */
enum class SymbolSet(
    internal val sidc: String,
    internal val cot: String,
) {
    AIR("01", "A"),
    LAND_UNIT("10", "G-U"),
    LAND_CIVILIAN("11", "G"),
    LAND_EQUIPMENT("15", "G-E"),

    /** Control measures: points, lines and areas such as an observation post. CoT has no atom type for them. */
    CONTROL("25", ""),
}

/** APP-6D status, code digit 7, in the order the picker shows it. Anticipated draws a dashed frame. */
enum class Status(
    internal val sidc: Char,
) {
    ANTICIPATED('1'),
    PRESENT('0'),
    DESTROYED('4'),
}

/** The headquarters, task force and feint/dummy indicators: code digit 8 is the sum of the bits. */
enum class HqTfDummy(
    internal val bit: Int,
) {
    HEADQUARTERS(2),
    TASK_FORCE(4),
    FEINT_DUMMY(1),
}

/**
 * One point symbol: what a favourite, an ORBAT unit or the picker produces, and what [parseSidc] reads back. Only land
 * units carry an echelon and the HQ, task force and dummy indicators.
 */
data class MilSymbol(
    val identity: Identity,
    val set: SymbolSet,
    /** The six-digit APP-6D entity, e.g. `121100` infantry. */
    val entity: String,
    val echelon: Echelon = Echelon.NONE,
    val status: Status = Status.PRESENT,
    val indicators: Set<HqTfDummy> = emptySet(),
) {
    init {
        require(entity.length == 6 && entity.all { it in '0'..'9' }) { "entity is six digits" }
        require(isUnit || (echelon == Echelon.NONE && indicators.isEmpty())) { "only land units have an echelon or indicators" }
    }

    val isUnit: Boolean get() = set == SymbolSet.LAND_UNIT

    val isAirborne: Boolean get() = set == SymbolSet.AIR

    /** Just what it is, as a favourite offers it: no size, indicators or state, which the user sets apart. */
    val type: MilSymbol get() = MilSymbol(identity, set, entity)

    /** The 20-digit APP-6D code: version 10, reality, no sector modifiers. */
    val sidc: String
        get() = "100${identity.sidc}${set.sidc}${status.sidc}${indicators.sumOf { it.bit }}${echelon.sidc}${entity}0000"

    /** The CoT type every TAK client draws for the same thing, e.g. `a-h-G-U-C-I`, from ATAK's own 2525C mapping. */
    val cotType: String get() = if (set == SymbolSet.CONTROL) CONTROL_POINT else "a-${identity.cot}-" + (COT[set.sidc + entity] ?: set.cot)

    /** A control measure, which no CoT atom type describes: drawn from its code, not its type. */
    val isControl: Boolean get() = set == SymbolSet.CONTROL

    /** The same symbol as another set and entity, dropping what only a land unit has. */
    fun withEntity(
        set: SymbolSet,
        entity: String,
    ): MilSymbol =
        if (set == SymbolSet.LAND_UNIT) {
            copy(set = set, entity = entity)
        } else {
            copy(set = set, entity = entity, echelon = Echelon.NONE, indicators = emptySet())
        }

    private companion object {
        // A plain map point; ATAK draws the control measure from `__milicon`, and other clients show a point.
        const val CONTROL_POINT = "b-m-p-s-m"

        // ATAK's ms2525cd-mapping.csv, read for these codes only.
        val COT =
            mapOf(
                "10000000" to "G",
                "10121100" to "G-U-C-I",
                "10121102" to "G-U-C-I-Z",
                "10120500" to "G-U-C-A-T",
                "10120400" to "G-U-C-A-A",
                "10130300" to "G-U-C-F",
                "10130800" to "G-U-C-F-M",
                "10121300" to "G-U-C-R",
                "10121900" to "G-U-C-V-U",
                "01110300" to "A-M-F-Q",
                "15160100" to "G-E-V-C-A",
                "15160101" to "G-E-V-C-A-L",
                "15160103" to "G-E-V-C-A-H",
                "15160401" to "G-E-V-C-U-L",
                "15140100" to "G-E-V-U",
                "15140800" to "G-E-V-U-X",
            )
    }
}

/**
 * Reads a code ODMain can draw: one of [SymbolSet], [Identity], [Status] and [Echelon], no sector modifiers.
 * Anything else, including admin config that is not a code at all, is null. It never throws.
 */
fun parseSidc(sidc: String): MilSymbol? {
    if (sidc.length != 20 || !sidc.all { it in '0'..'9' } || !sidc.startsWith("100") || !sidc.endsWith("0000")) return null
    val identity = Identity.entries.firstOrNull { it.sidc == sidc[3] } ?: return null
    val set = SymbolSet.entries.firstOrNull { it.sidc == sidc.substring(4, 6) } ?: return null
    val status = Status.entries.firstOrNull { it.sidc == sidc[6] } ?: return null
    val bits = sidc[7] - '0'
    if (bits > HqTfDummy.entries.sumOf { it.bit }) return null
    val indicators = HqTfDummy.entries.filter { bits and it.bit != 0 }.toSet()
    val echelon = Echelon.entries.firstOrNull { it.sidc == sidc.substring(8, 10) } ?: return null
    if (set != SymbolSet.LAND_UNIT && (echelon != Echelon.NONE || indicators.isNotEmpty())) return null
    // Of the control measures, only the points ODMain places: a line or an area is not a point.
    if (set == SymbolSet.CONTROL && !Graphic.isPoint(sidc.substring(10, 16))) return null
    return MilSymbol(identity, set, sidc.substring(10, 16), echelon, status, indicators)
}

/**
 * An entry of ATAK's symbol table as [identity], present, with nothing else set: what the picker's search offers. Null
 * for anything ODMain cannot draw.
 */
fun fromSymbolTable(
    code: String,
    identity: Identity,
): MilSymbol? {
    if (code.length != 20) return null
    return parseSidc("100${identity.sidc}${code.substring(4, 6)}0000${code.substring(10, 16)}0000")
}
