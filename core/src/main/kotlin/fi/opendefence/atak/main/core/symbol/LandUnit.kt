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
}

/** Echelon amplifier, APP-6D code digits 9 and 10. */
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

/**
 * The land units on the Enemy palette: the APP-6D entity (symbol set 10), and the CoT type suffix that ATAK's own
 * 2525C mapping (`assets/ms2525cd-mapping.csv` in atak.apk) gives the same unit, for clients without milsym support.
 */
enum class LandUnit(
    internal val entity: String,
    internal val cot: String,
) {
    UNSPECIFIED("000000", ""),
    INFANTRY("121100", "U-C-I"),
    MECHANIZED_INFANTRY("121102", "U-C-I-Z"),
    ARMOR("120500", "U-C-A-T"),
    ANTI_ARMOR("120400", "U-C-A-A"),
    FIELD_ARTILLERY("130300", "U-C-F"),
    MORTAR("130800", "U-C-F-M"),
    RECONNAISSANCE("121300", "U-C-R"),
    UNMANNED_AERIAL("121900", "U-C-V-U"),
}

/** A land unit as one symbol: what the palette produces and what [parseLandUnitSidc] reads back. */
data class LandUnitSymbol(
    val identity: Identity,
    val unit: LandUnit,
    val echelon: Echelon,
    /** APP-6D status 1, "planned, anticipated or suspected": drawn with a dashed frame. */
    val suspected: Boolean = false,
) {
    /** The 20-digit APP-6D code: version 10, reality, present or suspected, no HQ, task force or dummy, no modifiers. */
    val sidc: String get() = "100${identity.sidc}10${if (suspected) '1' else '0'}0${echelon.sidc}${unit.entity}0000"

    /** The CoT type every TAK client draws for the same unit, e.g. `a-h-G-U-C-I`. */
    val cotType: String get() = "a-${identity.cot}-G" + if (unit.cot.isEmpty()) "" else "-${unit.cot}"
}

/** Reads a code this palette can produce; anything else, including other APP-6D codes, is null. */
fun parseLandUnitSidc(sidc: String): LandUnitSymbol? {
    if (sidc.length != 20 || !sidc.startsWith("100") || sidc.substring(4, 6) != "10" || sidc[7] != '0' || !sidc.endsWith("0000")) {
        return null
    }
    val suspected =
        when (sidc[6]) {
            '0' -> false
            '1' -> true
            else -> return null
        }
    val identity = Identity.entries.firstOrNull { it.sidc == sidc[3] } ?: return null
    val echelon = Echelon.entries.firstOrNull { it.sidc == sidc.substring(8, 10) } ?: return null
    val unit = LandUnit.entries.firstOrNull { it.entity == sidc.substring(10, 16) } ?: return null
    return LandUnitSymbol(identity, unit, echelon, suspected)
}
