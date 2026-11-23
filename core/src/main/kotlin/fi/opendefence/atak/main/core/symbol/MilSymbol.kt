package fi.opendefence.atak.main.core.symbol

/** Standard identity: its APP-6D code digit and the CoT (Cursor on Target) affiliation letter. */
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
 * Echelon amplifier, APP-6D code digits 9 and 10. Finnish units follow *Sotilasmerkistö ja -lyhenteet* (SML), the
 * Finnish Defence Forces' military symbols and abbreviations: a ryhmä (squad) is [SECTION], two dots, and a partio
 * (patrol, about three) is [SQUAD], one dot.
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

/** How a symbol set's marks give their size, as ATAK draws it. */
enum class Sizing {
    NONE,

    /** An [Echelon] above the frame. */
    ECHELON,

    /** How many, 1 to 999: APP-6D field C on land equipment, drawn where an echelon sits; air has no C. */
    COUNT,
}

/**
 * APP-6D symbol sets ODMain draws, with the CoT type for a set when [MilSymbol] knows nothing closer, its [sizing], and
 * the HQ, task force and dummy [indicators] ODMain sets on it.
 */
enum class SymbolSet(
    internal val sidc: String,
    internal val cot: String,
    val sizing: Sizing = Sizing.NONE,
    val indicators: Set<HqTfDummy> = emptySet(),
) {
    AIR("01", "A", Sizing.COUNT, setOf(HqTfDummy.FEINT_DUMMY)),
    LAND_UNIT("10", "G-U", Sizing.ECHELON, HqTfDummy.entries.toSet()),
    LAND_CIVILIAN("11", "G", Sizing.ECHELON),
    LAND_EQUIPMENT("15", "G-E", Sizing.COUNT, setOf(HqTfDummy.FEINT_DUMMY)),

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
) : Modifier {
    HEADQUARTERS(2),
    TASK_FORCE(4),
    FEINT_DUMMY(1),
}

/**
 * One point symbol: what a favourite, an ORBAT unit or the picker produces, and what [parseSidc] reads back. What it
 * carries follows its set: a size by the set's [Sizing], the set's [SymbolSet.indicators], and at most one allow-listed
 * [SectorModifier] of the set in each [Sector].
 */
data class MilSymbol(
    val identity: Identity,
    val set: SymbolSet,
    /** The six-digit APP-6D entity, e.g. `121100` infantry. */
    val entity: String,
    val echelon: Echelon = Echelon.NONE,
    val status: Status = Status.PRESENT,
    val indicators: Set<HqTfDummy> = emptySet(),
    /** Sector modifiers, code digits 17 to 20, e.g. tracked or refugees. */
    val sectors: Set<SectorModifier> = emptySet(),
    /** How many, 1 to 999, for a set sized by [Sizing.COUNT]. Not in the code: it travels in the mark's fields. */
    val count: Int? = null,
) {
    init {
        require(entity.length == 6 && entity.all { it in '0'..'9' }) { "entity is six digits" }
        require(carries(set, echelon, indicators, sectors)) { "the set does not carry this size, indicator or sector modifier" }
        require(count == null || (set.sizing == Sizing.COUNT && count in COUNTS)) { "only equipment and air have a count, 1 to 999" }
    }

    val isUnit: Boolean get() = set == SymbolSet.LAND_UNIT

    val isAirborne: Boolean get() = set == SymbolSet.AIR

    /**
     * Just what it is, as a favourite offers it: its sector modifiers, so refugees and a civilian group are two, but no
     * size, indicators or state, which the user sets apart.
     */
    val type: MilSymbol get() = MilSymbol(identity, set, entity, sectors = sectors)

    /** The 20-digit APP-6D code: version 10, reality, and the sector modifiers last. */
    val sidc: String
        get() =
            "100${identity.sidc}${set.sidc}${status.sidc}${indicators.sumOf { it.bit }}${echelon.sidc}$entity" +
                Sector.entries.joinToString("") { sector -> sectors.firstOrNull { it.sector == sector }?.code ?: NO_SECTOR }

    /** The CoT type every TAK client draws for the same thing, e.g. `a-h-G-U-C-I`, from ATAK's own 2525C mapping. */
    val cotType: String get() = if (set == SymbolSet.CONTROL) CONTROL_POINT else "a-${identity.cot}-" + (COT[set.sidc + entity] ?: set.cot)

    /** A control measure, which no CoT atom type describes: drawn from its code, not its type. */
    val isControl: Boolean get() = set == SymbolSet.CONTROL

    /** The same symbol as another set and entity, dropping what the new set cannot carry. */
    fun withEntity(
        set: SymbolSet,
        entity: String,
    ): MilSymbol =
        copy(
            set = set,
            entity = entity,
            echelon = if (set.sizing == Sizing.ECHELON) echelon else Echelon.NONE,
            indicators = indicators.filter { it in set.indicators }.toSet(),
            sectors = sectors.filter { it.set == set }.toSet(),
            count = count.takeIf { set.sizing == Sizing.COUNT },
        )

    /** The modifiers the Modifiers sheet offers for this identity and symbol, in its order; empty for none. */
    val offered: List<Modifier> get() = offers(identity, set, entity)

    /** The modifiers set: the indicators, then sector 1's and sector 2's. */
    val modifiers: List<Modifier>
        get() = HqTfDummy.entries.filter { it in indicators } + Sector.entries.mapNotNull { s -> sectors.firstOrNull { it.sector == s } }

    /** This symbol with only the modifiers [offered] for it, after its identity or its type changed. */
    fun offeredOnly(): MilSymbol {
        val offers = offered
        return copy(indicators = indicators.filter { it in offers }.toSet(), sectors = sectors.filter { it in offers }.toSet())
    }

    /**
     * This symbol as [identity]. The sector modifiers its type brought, [given], are part of what it is and stay, so
     * refugees slid to unknown and back are still refugees; of the rest, only what is [offered] for the new identity,
     * so no enemy's HQ is left hidden on an unknown.
     */
    fun reidentified(
        identity: Identity,
        given: Set<SectorModifier> = emptySet(),
    ): MilSymbol {
        val offeredOnly = copy(identity = identity).offeredOnly()
        return offeredOnly.copy(sectors = offeredOnly.sectors + (sectors intersect given))
    }

    /**
     * What this device's recents keep of this symbol, placed as a type that brought [given]: its size and indicators,
     * and of its sector modifiers only the type's own. The ones set here describe one sighting, as the count does, and
     * would make the same favourite a second tile.
     */
    fun remembered(given: Set<SectorModifier>): MilSymbol = copy(sectors = sectors intersect given, count = null)

    /** Whether a favourite of [type] still names this symbol: the same set and entity, with every sector modifier it brings. */
    fun isOf(type: MilSymbol): Boolean = set == type.set && entity == type.entity && sectors.containsAll(type.sectors)

    /**
     * [picked] from the favourites or the ORBAT, in this symbol's identity and state. An ORBAT unit, which has its own
     * size, comes as it is. A type keeps what was set here where it takes it: the size, the indicators, and the sector
     * modifiers beyond [given], the ones the type picked before brought, in a sector the new type leaves free; of
     * those, only what is [offered] for it.
     */
    fun retyped(
        picked: MilSymbol,
        given: Set<SectorModifier> = emptySet(),
    ): MilSymbol {
        val chosen = picked.copy(identity = identity, status = status)
        if (chosen.echelon != Echelon.NONE) return chosen
        val offers = chosen.offered
        val taken = chosen.sectors.map { it.sector }
        return chosen.copy(
            echelon = if (chosen.set.sizing == Sizing.ECHELON) echelon else Echelon.NONE,
            count = count.takeIf { chosen.set.sizing == Sizing.COUNT },
            indicators = chosen.indicators.ifEmpty { indicators.filter { it in offers }.toSet() },
            sectors = chosen.sectors + (sectors - given).filter { it in offers && it.sector !in taken },
        )
    }

    /**
     * [modifier] toggled: an indicator on or off beside the others, since digit 8 carries any of HQ, task force and
     * dummy together; a sector modifier off, or on in place of its sector's other one. A modifier the set cannot carry
     * changes nothing.
     */
    fun toggled(modifier: Modifier): MilSymbol =
        when (modifier) {
            is HqTfDummy -> {
                when {
                    modifier !in set.indicators -> this
                    modifier in indicators -> copy(indicators = indicators - modifier)
                    else -> copy(indicators = indicators + modifier)
                }
            }

            is SectorModifier -> {
                val others = sectors.filter { it.sector != modifier.sector }.toSet()
                when {
                    modifier.set != set -> this
                    modifier in sectors -> copy(sectors = others)
                    else -> copy(sectors = others + modifier)
                }
            }
        }

    /** A mark's [name] as its title shows it: an air symbol's count before it, `3× FPV`, as 2525D air has no field C. */
    fun titled(name: String): String = count?.takeIf { isAirborne }?.let { withCount(name, it) } ?: name

    /** The name in a title [titled] made, whatever count it showed then, and any other title as it is. */
    fun untitled(title: String): String = if (isAirborne && count != null) withoutCount(title) else title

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
                "01110400" to "A-M-H-Q",
                "15160100" to "G-E-V-C-A",
                "15160101" to "G-E-V-C-A-L",
                "15160103" to "G-E-V-C-A-H",
                "15160401" to "G-E-V-C-U-L",
                "15140100" to "G-E-V-U",
                "15140800" to "G-E-V-U-X",
            )
    }
}

/** The counts a mark may give: 1 to 999. */
val COUNTS: IntRange = 1..999

/** A count as typed, digits only, in [COUNTS]; anything else is null. */
fun countOf(text: String): Int? = text.takeIf { it.length in 1..3 && it.all { c -> c in '0'..'9' } }?.toInt()?.takeIf { it in COUNTS }

private const val TIMES = "× "

/** [name] with [count] before it, `3× FPV`, as an air mark's title shows its count. */
fun withCount(
    name: String,
    count: Int,
): String = "$count$TIMES$name"

/** The count [title] starts with as [withCount] writes it, or null. */
fun titleCount(title: String): Int? {
    val end = title.indexOf(TIMES)
    val digits = if (end in 1..3) title.substring(0, end) else return null
    return digits.toIntOrNull()?.takeIf { it in COUNTS && "$it" == digits }
}

/** [title] without the count [withCount] put before it, and any other title as it is. */
fun withoutCount(title: String): String = titleCount(title)?.let { title.substring("$it$TIMES".length) } ?: title

private const val NO_SECTOR = "00"

// Whether a symbol set carries this size, these indicators and these sector modifiers, one in each sector at most.
private fun carries(
    set: SymbolSet,
    echelon: Echelon,
    indicators: Set<HqTfDummy>,
    sectors: Set<SectorModifier>,
): Boolean =
    (echelon == Echelon.NONE || set.sizing == Sizing.ECHELON) &&
        set.indicators.containsAll(indicators) &&
        sectors.all { it.set == set } &&
        sectors.map { it.sector }.distinct().size == sectors.size

/**
 * Reads a code ODMain can draw: one of [SymbolSet], [Identity], [Status] and [Echelon], with the indicators and sector
 * modifiers its set carries, all as [MilSymbol] allows them. Version 10 and 11 read alike, as ODMain keeps `10` and ATAK
 * 5.6 and 5.7 keep `11`. Anything else, including admin config that is not a code at all, is null. It never throws.
 */
fun parseSidc(code: String): MilSymbol? {
    val sidc = toCanonical(code)
    if (sidc.length != 20 || !sidc.all { it in '0'..'9' } || !sidc.startsWith("100")) return null
    val identity = Identity.entries.firstOrNull { it.sidc == sidc[3] } ?: return null
    val set = SymbolSet.entries.firstOrNull { it.sidc == sidc.substring(4, 6) } ?: return null
    val status = Status.entries.firstOrNull { it.sidc == sidc[6] } ?: return null
    val bits = sidc[7] - '0'
    if (bits > HqTfDummy.entries.sumOf { it.bit }) return null
    val indicators = HqTfDummy.entries.filter { bits and it.bit != 0 }.toSet()
    val echelon = Echelon.entries.firstOrNull { it.sidc == sidc.substring(8, 10) } ?: return null
    val sectors =
        Sector.entries
            .mapNotNull { sector ->
                val code = sidc.substring(sector.start, sector.start + 2)
                if (code == NO_SECTOR) return@mapNotNull null
                SectorModifier.entries.firstOrNull { it.set == set && it.sector == sector && it.code == code } ?: return null
            }.toSet()
    if (!carries(set, echelon, indicators, sectors)) return null
    // Of the control measures, only the points ODMain places: a line or an area is not a point.
    if (set == SymbolSet.CONTROL && !Graphic.isPoint(sidc.substring(10, 16))) return null
    return MilSymbol(identity, set, sidc.substring(10, 16), echelon, status, indicators, sectors)
}

/**
 * An entry of ATAK's symbol table as [identity], present, with nothing else set: what the picker's search offers. Null
 * for anything ODMain cannot draw. The code's version digits are the table's own, whichever, and the result is
 * canonical. ATAK 5.8 gives the table's codes in 2525E's 30 digits, whose first 20 are laid out as APP-6D's.
 */
fun fromSymbolTable(
    code: String,
    identity: Identity,
): MilSymbol? {
    if (code.length != 20 && code.length != 30) return null
    return parseSidc("100${identity.sidc}${code.substring(4, 6)}0000${code.substring(10, 16)}0000")
}
