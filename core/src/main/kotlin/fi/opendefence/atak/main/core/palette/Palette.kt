package fi.opendefence.atak.main.core.palette

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SectorModifier
import fi.opendefence.atak.main.core.symbol.Sides
import fi.opendefence.atak.main.core.symbol.SymbolSet
import fi.opendefence.atak.main.core.symbol.parseSidc

/** One quick-select marker: what it draws and what the button says. */
data class PaletteEntry(
    val symbol: MilSymbol,
    val label: String,
)

/** A parsed palette, and how many config lines were skipped as malformed. */
data class Palette(
    val entries: List<PaletteEntry>,
    val skipped: Int = 0,
) {
    /**
     * The entries as types, each once under its first label: a size, indicator or state in admin config is not part of
     * a type, so "inf platoon" and "inf squad" are one favourite, and the user picks the size in the popup. Sector
     * modifiers stay, so "refugees" and "civilian group" are two.
     */
    fun types(): List<PaletteEntry> = entries.map { it.copy(symbol = it.symbol.type) }.distinctBy { it.symbol }

    /**
     * What the symbol picker offers from these, the admin's, for [identity], as types, in order: for a contact, then this
     * device's [recents] of it; for our own side, these alone, its units being picked from the ORBAT ([Sides.picksUnits]).
     */
    fun offered(
        identity: Identity,
        recents: List<PaletteEntry>,
    ): List<Favourite> {
        val listed = if (Sides.picksUnits(identity)) this else Palette(entries + recents)
        return listed.types().map { Favourite(it.symbol, it.label) }
    }

    /** As admin config text, which [parse] reads back to the same entries. */
    fun format(): String = entries.joinToString("\n") { "${it.symbol.sidc}|${it.label}" }

    companion object {
        const val MAX_ENTRIES = 12

        /**
         * Parses admin config, one `<APP-6D code>|<label>` per line, keeping only entries of [identity]. Malformed
         * lines, codes ODMain cannot draw, other identities and lines beyond [MAX_ENTRIES] are skipped and counted.
         * Blank or absent config gives [fallback].
         */
        fun parse(
            text: String?,
            identity: Identity,
            fallback: Palette,
        ): Palette {
            val lines = ConfigText.lines(text)
            if (lines.isEmpty()) return fallback
            val entries =
                lines.mapNotNull { line ->
                    val (code, label) = ConfigText.columns(line, 2) ?: return@mapNotNull null
                    val symbol = parseSidc(code)?.takeIf { it.identity == identity } ?: return@mapNotNull null
                    PaletteEntry(symbol, label).takeIf { ConfigText.isLabel(label) }
                }
            val kept = entries.take(MAX_ENTRIES)
            return Palette(kept, skipped = lines.size - kept.size)
        }

        /** The built-in favourites for [identity]. */
        fun builtIn(identity: Identity): Palette =
            when (identity) {
                Identity.HOSTILE -> DEFAULT_ENEMY
                Identity.UNKNOWN -> DEFAULT_UNKNOWN
                Identity.NEUTRAL -> DEFAULT_NEUTRAL
                Identity.FRIEND -> DEFAULT_FRIENDLY
            }

        /**
         * What a favourite is called on screen: in a Finnish UI, a built-in one's Finnish label, found by its set,
         * entity and English label in any identity, size or state, with any sector modifier the user set beyond the
         * built-in's own; else its own label. Data keeps the English one.
         */
        fun label(
            entry: PaletteEntry,
            finnish: Boolean,
        ): String {
            val builtIn = BUILT_INS[Named(entry)]?.takeIf { finnish && entry.symbol.sectors.containsAll(it.sectors) }
            return builtIn?.finnish ?: entry.label
        }

        val DEFAULT_ENEMY: Palette = palette(Identity.HOSTILE, INFANTRY, MECH_INFANTRY, ARMOUR, ANTI_ARMOUR, RECON, MORTAR, ARTILLERY, UAV)

        val DEFAULT_UNKNOWN: Palette = palette(Identity.UNKNOWN, UNKNOWN, INFANTRY, VEHICLE, UAV)

        // From civilians to other authorities and, in a crisis management mission, a local army.
        val DEFAULT_NEUTRAL: Palette =
            palette(
                Identity.NEUTRAL,
                CIVILIAN,
                CIVILIAN_GROUP,
                REFUGEES,
                CAR,
                POLICE,
                BORDER_GUARD,
                FIRE_RESCUE,
                EMERGENCY_MEDICAL,
                AID_ORGANISATION,
                AUTHORITY,
                INFANTRY,
                ARMOUR,
            )

        val DEFAULT_FRIENDLY: Palette = palette(Identity.FRIEND, INFANTRY, MECH_INFANTRY, RECON, MORTAR)

        private fun palette(
            identity: Identity,
            vararg favourites: BuiltIn,
        ) = Palette(favourites.map { it.entry(identity) })
    }
}

/**
 * A built-in favourite in any identity: its type, its label, which stays English in data, and the Finnish label a
 * Finnish UI shows for it.
 */
private class BuiltIn(
    val set: SymbolSet,
    val entity: String,
    val label: String,
    val finnish: String,
    val sectors: Set<SectorModifier> = emptySet(),
) {
    fun entry(identity: Identity) = PaletteEntry(MilSymbol(identity, set, entity, sectors = sectors), label)
}

// A favourite's set, entity and label, whatever its identity, size, indicators, sector modifiers or state: the label
// tells built-ins of one entity apart, e.g. a civilian group, refugees and an aid organisation.
private data class Named(
    val set: SymbolSet,
    val entity: String,
    val label: String,
) {
    constructor(entry: PaletteEntry) : this(entry.symbol.set, entry.symbol.entity, entry.label)
}

private val INFANTRY = BuiltIn(SymbolSet.LAND_UNIT, "121100", "Infantry", "Jalkaväki")
private val MECH_INFANTRY = BuiltIn(SymbolSet.LAND_UNIT, "121102", "Mech. infantry", "Mek. jalkaväki")
private val ARMOUR = BuiltIn(SymbolSet.LAND_UNIT, "120500", "Armour", "Panssari")
private val ANTI_ARMOUR = BuiltIn(SymbolSet.LAND_UNIT, "120400", "Anti-armour", "Panssarintorjunta")
private val RECON = BuiltIn(SymbolSet.LAND_UNIT, "121300", "Recon", "Tiedustelu")
private val MORTAR = BuiltIn(SymbolSet.LAND_UNIT, "130800", "Mortar", "Kranaatinheitin")
private val ARTILLERY = BuiltIn(SymbolSet.LAND_UNIT, "130300", "Artillery", "Tykistö")
private val UAV = BuiltIn(SymbolSet.AIR, "110300", "UAV", "Lennokki")
private val UNKNOWN = BuiltIn(SymbolSet.LAND_UNIT, "000000", "Unknown", "Tuntematon")
private val VEHICLE = BuiltIn(SymbolSet.LAND_EQUIPMENT, "140100", "Vehicle", "Ajoneuvo")
private val CIVILIAN = BuiltIn(SymbolSet.LAND_CIVILIAN, "110300", "Civilian", "Siviili")
private val CIVILIAN_GROUP = BuiltIn(SymbolSet.LAND_CIVILIAN, "110400", "Civilian group", "Siviiliryhmä")
private val REFUGEES = BuiltIn(SymbolSet.LAND_CIVILIAN, "110400", "Refugees", "Pakolaiset", setOf(SectorModifier.REFUGEES))
private val CAR = BuiltIn(SymbolSet.LAND_EQUIPMENT, "160100", "Car", "Siviiliauto")
private val POLICE = BuiltIn(SymbolSet.LAND_UNIT, "200700", "Police", "Poliisi")
private val BORDER_GUARD = BuiltIn(SymbolSet.LAND_UNIT, "200200", "Border guard", "Rajavartija")
private val FIRE_RESCUE = BuiltIn(SymbolSet.LAND_UNIT, "141000", "Fire & rescue", "Pelastus")
private val EMERGENCY_MEDICAL = BuiltIn(SymbolSet.LAND_CIVILIAN, "111000", "Emergency medical", "Ensihoito")
private val AID_ORGANISATION =
    BuiltIn(SymbolSet.LAND_CIVILIAN, "110400", "Aid organisation", "Avustusjärjestö", setOf(SectorModifier.AID_ORGANISATION))
private val AUTHORITY = BuiltIn(SymbolSet.LAND_CIVILIAN, "110200", "Authority", "Viranomainen")

private val BUILT_INS: Map<Named, BuiltIn> =
    listOf(
        INFANTRY,
        MECH_INFANTRY,
        ARMOUR,
        ANTI_ARMOUR,
        RECON,
        MORTAR,
        ARTILLERY,
        UAV,
        UNKNOWN,
        VEHICLE,
        CIVILIAN,
        CIVILIAN_GROUP,
        REFUGEES,
        CAR,
        POLICE,
        BORDER_GUARD,
        FIRE_RESCUE,
        EMERGENCY_MEDICAL,
        AID_ORGANISATION,
        AUTHORITY,
    ).associateBy { Named(it.entry(Identity.UNKNOWN)) }
