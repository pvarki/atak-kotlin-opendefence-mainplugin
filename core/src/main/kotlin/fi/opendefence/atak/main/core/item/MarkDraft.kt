package fi.opendefence.atak.main.core.item

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Favourite
import fi.opendefence.atak.main.core.palette.Recent
import fi.opendefence.atak.main.core.symbol.Equipment
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.Modifier
import fi.opendefence.atak.main.core.symbol.SectorModifier
import fi.opendefence.atak.main.core.symbol.SymbolSet

/**
 * What the marker popup says a unit mark is: its [symbol], the [favourite] type picked for it, and its [equipment]
 * from the list, else the [ownType] written in. Each change the popup makes is a step to a new draft.
 */
data class MarkDraft(
    val symbol: MilSymbol,
    val favourite: Favourite? = null,
    val equipment: Equipment? = null,
    val ownType: String? = null,
) {
    /** Whether the mark is our own side's: only then does it carry its unit's name, colours and follow-ups. */
    val own: Boolean get() = symbol.identity == Identity.FRIEND

    /** The type text the mark carries: the listed equipment's, else the one written in. */
    val equipmentType: String? get() = equipment?.type ?: ownType

    /** The sector modifiers the picked type brought, which are part of what it is, e.g. refugees. */
    val given: Set<SectorModifier> get() = favourite?.symbol?.sectors.orEmpty()

    /** The symbol picked, or the plain one. */
    val base: MilSymbol get() = favourite?.symbol ?: plainSymbol(symbol.identity)

    /** Whether the equipment changed the symbol from the type picked, e.g. an unknown contact turned out an SUV. */
    val changed: Boolean get() = symbol.set != base.set || symbol.entity != base.entity

    /** What this device's recents keep of the symbol: its type and size, none of what was set for this sighting. */
    val remembered: MilSymbol get() = symbol.remembered(given)

    /**
     * What the mark is called without a typed name, in the words [kit], [type] and [side] give: the equipment when it
     * changed the symbol, else the type picked, else the side.
     */
    fun label(
        kit: (Equipment) -> String,
        type: (Favourite) -> String,
        side: (Identity) -> String,
    ): String = equipment?.takeIf { changed }?.let(kit) ?: favourite?.let(type) ?: side(symbol.identity)

    /**
     * As [identity]. Equipment the new identity's list lacks stays as a type written in; one that made the symbol what
     * it is stays as it is.
     */
    fun reidentified(identity: Identity): MarkDraft {
        val next = copy(symbol = symbol.reidentified(identity, given))
        val kit = equipment
        if (kit == null || kit in Equipment.forSymbol(next.symbol) || next.changed) return next
        return next.copy(equipment = null, ownType = kit.type)
    }

    /**
     * As [picked], a favourite or an ORBAT unit: the symbol retyped, keeping what was set here where the new type takes
     * it, and no equipment.
     */
    fun took(picked: Favourite): MarkDraft = MarkDraft(symbol.retyped(picked.symbol, given), picked)

    /** With [option] from the list; none takes back what an earlier option did to the symbol. */
    fun equipped(option: Equipment?): MarkDraft =
        copy(
            symbol = option?.applyTo(symbol) ?: if (changed) base.copy(identity = symbol.identity, status = symbol.status) else symbol,
            equipment = option,
            ownType = null,
        )

    /** With [text] written in as its type, in place of any listed equipment; empty clears it. Null when it is no name. */
    fun typed(text: String): MarkDraft? =
        when {
            text.isEmpty() -> copy(ownType = null)
            isMarkName(text) -> copy(ownType = text, equipment = null)
            else -> null
        }

    /**
     * With [modifier] toggled. Where, while [placing], that drops a sector modifier the picked type brought, the type no
     * longer names the mark: the [offered] favourite that does takes its place, the one that brings the most, e.g. Aid
     * organisation for refugees turned aid organisation, or else the type itself, as [name] calls it. An ORBAT unit
     * stays itself, and Edit keeps the mark's own type.
     */
    fun toggled(
        modifier: Modifier,
        placing: Boolean,
        offered: () -> List<Favourite>,
        name: (MilSymbol) -> String,
    ): MarkDraft {
        val next = copy(symbol = symbol.toggled(modifier))
        val picked = favourite ?: return next
        // Equipment that changes the symbol, a drone's airframe, keeps the picked type: it still names the mark.
        val kept = equipment?.applyTo(picked.symbol) ?: picked.symbol
        if (!placing || picked.unit != null || next.symbol.isOf(kept)) return next
        val now = next.symbol
        val type = now.type.copy(sectors = now.sectors intersect picked.symbol.sectors)
        val named = offered().filter { now.isOf(it.symbol) }.maxByOrNull { it.symbol.sectors.size } ?: Favourite(type, name(type))
        return next.copy(favourite = named)
    }

    /** As a new mark, a copy: of the picked type, not an ORBAT unit's own mark. */
    fun asCopy(): MarkDraft = copy(favourite = favourite?.copy(uid = null, unit = null))

    companion object {
        /** A plain land unit of [identity]: the popup before anything is picked. */
        fun plain(identity: Identity): MarkDraft = MarkDraft(plainSymbol(identity))

        /** A mark Edit opens: its [symbol], as [favourite], and its [equipmentType] as the listed equipment that fits. */
        fun of(
            symbol: MilSymbol,
            favourite: Favourite,
            equipmentType: String?,
        ): MarkDraft {
            val listed = Equipment.entries.firstOrNull { it.type == equipmentType && it in Equipment.forSymbol(symbol) }
            return MarkDraft(symbol, favourite, listed, equipmentType.takeIf { listed == null })
        }

        /**
         * The unit mark placed last, from this device's [recents] of an identity, newest first; null before the first.
         * Positions keep their own list. An ORBAT unit, for our own side ([picksUnits]), comes back as itself, found in
         * [orbat] by its id, so placing it again moves its one mark: in its type now, at the size the ORBAT gives it.
         * Another type comes back as the [offered] favourite of its label and type, else as itself; a plain mark comes
         * back with no type, so another side never reads as this one. The last [equipment] where it fits, and the last
         * [ownType].
         */
        fun last(
            recents: List<Recent>,
            orbat: Orbat,
            picksUnits: Boolean,
            offered: () -> List<Favourite>,
            equipment: Equipment?,
            ownType: String?,
        ): MarkDraft? {
            val recent = recents.firstOrNull { !it.entry.symbol.isControl } ?: return null
            val last = recent.entry
            val unit = orbat.unit(recent.unit)?.takeIf { picksUnits }
            val favourite =
                when {
                    unit != null -> {
                        Favourite(unit.symbol, orbat.label(unit), unit.markUid, unit.id)
                    }

                    last.symbol.type == plainSymbol(last.symbol.identity) -> {
                        null
                    }

                    else -> {
                        offered().firstOrNull { it.label == last.label && it.symbol.type == last.symbol.type }
                            ?: Favourite(last.symbol.type, last.label)
                    }
                }
            val symbol =
                when {
                    unit == null -> last.symbol
                    unit.symbol.type != last.symbol.type -> unit.symbol
                    else -> last.symbol.copy(echelon = unit.symbol.echelon)
                }
            return MarkDraft(symbol, favourite, equipment?.takeIf { it in Equipment.forSymbol(symbol) }, ownType)
        }

        private fun plainSymbol(identity: Identity) = MilSymbol(identity, SymbolSet.LAND_UNIT, PLAIN)

        private const val PLAIN = "000000"
    }
}
