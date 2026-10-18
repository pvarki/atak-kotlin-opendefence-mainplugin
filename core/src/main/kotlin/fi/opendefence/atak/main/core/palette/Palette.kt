package fi.opendefence.atak.main.core.palette

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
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

        val DEFAULT_ENEMY: Palette =
            Palette(
                listOf(
                    unit(Identity.HOSTILE, "121100", "Infantry"),
                    unit(Identity.HOSTILE, "121102", "Mech. infantry"),
                    unit(Identity.HOSTILE, "120500", "Armour"),
                    unit(Identity.HOSTILE, "120400", "Anti-armour"),
                    unit(Identity.HOSTILE, "121300", "Recon"),
                    unit(Identity.HOSTILE, "130800", "Mortar"),
                    unit(Identity.HOSTILE, "130300", "Artillery"),
                    PaletteEntry(MilSymbol(Identity.HOSTILE, SymbolSet.AIR, "110300"), "UAV"),
                ),
            )

        val DEFAULT_UNKNOWN: Palette =
            Palette(
                listOf(
                    unit(Identity.UNKNOWN, "000000", "Unknown"),
                    unit(Identity.UNKNOWN, "121100", "Infantry"),
                    PaletteEntry(MilSymbol(Identity.UNKNOWN, SymbolSet.LAND_EQUIPMENT, "140100"), "Vehicle"),
                    PaletteEntry(MilSymbol(Identity.UNKNOWN, SymbolSet.AIR, "110300"), "UAV"),
                ),
            )

        val DEFAULT_NEUTRAL: Palette =
            Palette(
                listOf(
                    PaletteEntry(MilSymbol(Identity.NEUTRAL, SymbolSet.LAND_CIVILIAN, "110300"), "Person"),
                    PaletteEntry(MilSymbol(Identity.NEUTRAL, SymbolSet.LAND_EQUIPMENT, "160100"), "Car"),
                    PaletteEntry(MilSymbol(Identity.NEUTRAL, SymbolSet.AIR, "110300"), "UAV"),
                    unit(Identity.NEUTRAL, "121100", "Infantry"),
                ),
            )

        val DEFAULT_FRIENDLY: Palette =
            Palette(
                listOf(
                    unit(Identity.FRIEND, "121100", "Infantry"),
                    unit(Identity.FRIEND, "121102", "Mech. infantry"),
                    unit(Identity.FRIEND, "121300", "Recon"),
                    unit(Identity.FRIEND, "130800", "Mortar"),
                ),
            )

        private fun unit(
            identity: Identity,
            entity: String,
            label: String,
        ) = PaletteEntry(MilSymbol(identity, SymbolSet.LAND_UNIT, entity), label)
    }
}
