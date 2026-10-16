package fi.opendefence.atak.main.enemy

import android.content.Context
import android.graphics.Color
import android.widget.LinearLayout
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.palette.PaletteEntry
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.SymbolSet
import fi.opendefence.atak.main.marker.Mark
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.MarkerTool
import gov.tak.api.ui.IHostUIService

/**
 * Enemy and unknown contacts. A slider picks the affiliation; each has its own favourites (admin-set, then this
 * device's most used). Tile, map: placed. Size, count, activity, suspected and direction are optional refinements.
 */
internal class EnemyTool(
    context: Context,
    ui: IHostUIService?,
    engine: MarkerEngine,
    settings: Settings,
) : MarkerTool(context, ui, engine, settings, R.string.enemy, R.drawable.ic_plugin, "fi.opendefence.atak.main.enemy") {
    private var showAll = false

    override fun render(into: LinearLayout) {
        val identity = settings.lastAffiliation()
        into.addView(
            engine.slider(
                context.getString(R.string.affiliation_unknown) to UNKNOWN_YELLOW,
                context.getString(R.string.affiliation_enemy) to HOSTILE_RED,
                rightOn = identity == Identity.HOSTILE,
            ) { hostile -> switchTo(if (hostile) Identity.HOSTILE else Identity.UNKNOWN) },
        )
        statusAndForm(into, FIELDS)
        val tiles = grid(into, 4)
        val entries = if (showAll) allTypes(identity) else favourites(identity)
        entries.forEach { entry ->
            val selected = draft?.at == null && draft?.symbol?.entity == entry.symbol.entity && draft?.label == entry.label
            tiles.cell(engine.tile(entry.symbol.sidc, entry.label, selected) { pick(entry) })
        }
        tiles.cell(engine.chip(context.getString(if (showAll) R.string.back else R.string.all_types), false) { toggleAll() })
    }

    override fun placed(mark: Mark) {
        settings.recordUse(PaletteEntry(mark.symbol, mark.label))
        showAll = false
    }

    override fun resizedLabel(mark: Mark): String = UNIT_LABELS[mark.symbol.entity]?.let(context::getString) ?: mark.label

    /** The admin's favourites, then this device's most used types that are not already there. */
    private fun favourites(identity: Identity): List<PaletteEntry> {
        val admin = settings.favourites(identity).entries
        val recent =
            settings.recents(identity).filter { r ->
                admin.none { it.symbol.sidc == r.symbol.sidc }
            }
        return admin + recent
    }

    private fun allTypes(identity: Identity) =
        UNIT_LABELS.map { (entity, label) -> PaletteEntry(MilSymbol(identity, SymbolSet.LAND_UNIT, entity), context.getString(label)) }

    /** Flipping the slider also reclassifies a mark just placed, e.g. "unknown" turns out to be enemy. */
    private fun switchTo(identity: Identity) {
        settings.setLastAffiliation(identity)
        if (draft != null) update { it.copy(symbol = it.symbol.copy(identity = identity)) } else refresh()
    }

    private fun toggleAll() {
        showAll = !showAll
        refresh()
    }

    private companion object {
        val FIELDS = setOf(Field.SIZE, Field.QUANTITY, Field.STATUS, Field.ACTIVITY, Field.DIRECTION)

        // APP-6 frame fill colours: hostile red, unknown yellow.
        val HOSTILE_RED = Color.rgb(0xFF, 0x80, 0x80)
        val UNKNOWN_YELLOW = Color.rgb(0xFF, 0xFF, 0x80)

        val UNIT_LABELS =
            linkedMapOf(
                "000000" to R.string.unit_unknown,
                "121100" to R.string.unit_infantry,
                "121102" to R.string.unit_mech_infantry,
                "120500" to R.string.unit_armor,
                "120400" to R.string.unit_anti_armor,
                "130300" to R.string.unit_artillery,
                "130800" to R.string.unit_mortar,
                "121300" to R.string.unit_recon,
                "121900" to R.string.unit_uas,
            )
    }
}
