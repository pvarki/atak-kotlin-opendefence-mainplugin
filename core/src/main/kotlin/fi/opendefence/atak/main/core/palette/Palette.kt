package fi.opendefence.atak.main.core.palette

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.symbol.Echelon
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

        val DEFAULT_ENEMY: Palette =
            Palette(
                listOf(
                    unit(Identity.HOSTILE, "121100", Echelon.SQUAD, "Inf squad"),
                    unit(Identity.HOSTILE, "121100", Echelon.PLATOON, "Inf platoon"),
                    unit(Identity.HOSTILE, "121102", Echelon.PLATOON, "IFV platoon"),
                    unit(Identity.HOSTILE, "120500", Echelon.PLATOON, "Tank platoon"),
                    unit(Identity.HOSTILE, "120400", Echelon.TEAM, "Anti-tank"),
                    unit(Identity.HOSTILE, "121300", Echelon.TEAM, "Recon team"),
                    unit(Identity.HOSTILE, "130800", Echelon.SECTION, "Mortars"),
                    PaletteEntry(MilSymbol(Identity.HOSTILE, SymbolSet.AIR, "110300"), "UAV"),
                ),
            )

        val DEFAULT_UNKNOWN: Palette =
            Palette(
                listOf(
                    unit(Identity.UNKNOWN, "000000", Echelon.NONE, "Unknown"),
                    unit(Identity.UNKNOWN, "121100", Echelon.NONE, "Infantry"),
                    PaletteEntry(MilSymbol(Identity.UNKNOWN, SymbolSet.LAND_EQUIPMENT, "140100"), "Vehicle"),
                    PaletteEntry(MilSymbol(Identity.UNKNOWN, SymbolSet.AIR, "110300"), "UAV"),
                ),
            )

        val DEFAULT_FRIENDLY: Palette =
            Palette(
                listOf(
                    unit(Identity.FRIEND, "121100", Echelon.SQUAD, "Squad"),
                    unit(Identity.FRIEND, "121100", Echelon.PLATOON, "Platoon"),
                    unit(Identity.FRIEND, "121100", Echelon.COMPANY, "Company"),
                    unit(Identity.FRIEND, "121300", Echelon.TEAM, "Recon team"),
                ),
            )

        private fun unit(
            identity: Identity,
            entity: String,
            echelon: Echelon,
            label: String,
        ) = PaletteEntry(MilSymbol(identity, SymbolSet.LAND_UNIT, entity, echelon), label)
    }
}
