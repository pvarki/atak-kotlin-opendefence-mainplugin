package fi.opendefence.atak.main.core.palette

import fi.opendefence.atak.main.core.config.ConfigText
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.LandUnit
import fi.opendefence.atak.main.core.symbol.LandUnitSymbol
import fi.opendefence.atak.main.core.symbol.parseLandUnitSidc

/** One quick-select marker: what it draws and what the button says. */
data class PaletteEntry(
    val symbol: LandUnitSymbol,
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
         * lines, codes outside the palette, other identities and lines beyond [MAX_ENTRIES] are skipped and counted.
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
                    val symbol = parseLandUnitSidc(code)?.takeIf { it.identity == identity } ?: return@mapNotNull null
                    PaletteEntry(symbol, label).takeIf { ConfigText.isLabel(label) }
                }
            val kept = entries.take(MAX_ENTRIES)
            return Palette(kept, skipped = lines.size - kept.size)
        }

        val DEFAULT_ENEMY: Palette =
            Palette(
                listOf(
                    hostile(LandUnit.INFANTRY, Echelon.SQUAD, "Inf squad"),
                    hostile(LandUnit.INFANTRY, Echelon.PLATOON, "Inf platoon"),
                    hostile(LandUnit.MECHANIZED_INFANTRY, Echelon.PLATOON, "IFV platoon"),
                    hostile(LandUnit.ARMOR, Echelon.PLATOON, "Tank platoon"),
                    hostile(LandUnit.ANTI_ARMOR, Echelon.TEAM, "Anti-tank"),
                    hostile(LandUnit.RECONNAISSANCE, Echelon.TEAM, "Recon team"),
                    hostile(LandUnit.MORTAR, Echelon.SECTION, "Mortars"),
                    hostile(LandUnit.UNMANNED_AERIAL, Echelon.NONE, "UAS"),
                ),
            )

        val DEFAULT_UNKNOWN: Palette =
            Palette(
                listOf(
                    unknown(LandUnit.UNSPECIFIED, Echelon.NONE, "Unknown"),
                    unknown(LandUnit.INFANTRY, Echelon.NONE, "Infantry"),
                    unknown(LandUnit.ARMOR, Echelon.NONE, "Vehicle"),
                    unknown(LandUnit.UNMANNED_AERIAL, Echelon.NONE, "UAS"),
                ),
            )

        val DEFAULT_FRIENDLY: Palette =
            Palette(
                listOf(
                    friend(LandUnit.INFANTRY, Echelon.SQUAD, "Squad"),
                    friend(LandUnit.INFANTRY, Echelon.PLATOON, "Platoon"),
                    friend(LandUnit.INFANTRY, Echelon.COMPANY, "Company"),
                    friend(LandUnit.RECONNAISSANCE, Echelon.TEAM, "Recon team"),
                ),
            )

        private fun hostile(
            unit: LandUnit,
            echelon: Echelon,
            label: String,
        ) = PaletteEntry(LandUnitSymbol(Identity.HOSTILE, unit, echelon), label)

        private fun unknown(
            unit: LandUnit,
            echelon: Echelon,
            label: String,
        ) = PaletteEntry(LandUnitSymbol(Identity.UNKNOWN, unit, echelon), label)

        private fun friend(
            unit: LandUnit,
            echelon: Echelon,
            label: String,
        ) = PaletteEntry(LandUnitSymbol(Identity.FRIEND, unit, echelon), label)
    }
}
