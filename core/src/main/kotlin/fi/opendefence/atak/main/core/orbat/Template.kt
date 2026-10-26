package fi.opendefence.atak.main.core.orbat

import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.UnitType

/**
 * The Finnish units an admin starts over with or adds whole, and that fill a new unit when no sibling shows how: the
 * built-in rifle company (jääkärikomppania) and each kind of its platoons, every unit under them included.
 */
enum class Template(
    rootId: String,
) {
    RIFLE_COMPANY("k"),
    RIFLE_PLATOON("k-j1"),
    MORTAR_PLATOON("k-krh"),
    COMMAND_PLATOON("k-knto"),
    SUPPORT_PLATOON("k-huol"),
    ;

    /** The unit, at the top, and the units under it, parents first. */
    val orbat: Orbat = Orbat.FINNISH_RIFLE_COMPANY.subtree(rootId)

    // The unit at the top's symbol.
    internal val symbol = orbat.units.first().symbol

    companion object {
        /** The first template for a unit of [entity] at [echelon]: a rifle platoon for an infantry one. */
        internal fun of(
            entity: String,
            echelon: Echelon,
        ): Template? = entries.firstOrNull { it.symbol.entity == entity && it.symbol.echelon == echelon }

        /** A unit of [type] at [echelon], to start over with: its template when there is one, else the unit alone, 1K. */
        fun start(
            type: UnitType,
            echelon: Echelon,
        ): Orbat = of(type.entity, echelon)?.orbat ?: Orbat.lone("1${Orbat.letter(echelon)}", type.symbol(echelon))

        /** What Start over offers ready-made: the rifle company, on its large first tile, and a rifle platoon. */
        val PRESETS: List<Template> = listOf(RIFLE_COMPANY, RIFLE_PLATOON)

        /** A start from More…, as text for this device to remember: `<type>|<size>`, which [lastStart] reads back. */
        fun startText(
            type: UnitType,
            echelon: Echelon,
        ): String = "${type.name}|${echelon.name}"

        /**
         * The type and size [startText] wrote, for Start over's first small tile; null when a [PRESETS] tile gives that
         * unit already, or for any other text, as ATAK's preferences, where it is kept, take any value.
         */
        fun lastStart(text: String?): Pair<UnitType, Echelon>? {
            val parts = text?.split('|')?.takeIf { it.size == 2 } ?: return null
            val type = UnitType.entries.firstOrNull { it.name == parts[0] } ?: return null
            val echelon = Echelon.entries.firstOrNull { it.name == parts[1] && it != Echelon.NONE } ?: return null
            return (type to echelon).takeIf { of(type.entity, echelon) !in PRESETS }
        }
    }
}
