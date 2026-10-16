package fi.opendefence.atak.main.enemy

import android.content.Context
import android.graphics.Color
import android.widget.LinearLayout
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.palette.PaletteEntry
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.LandUnit
import fi.opendefence.atak.main.core.symbol.LandUnitSymbol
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
            val selected = draft?.at == null && draft?.symbol?.unit == entry.symbol.unit && draft?.label == entry.label
            tiles.cell(engine.tile(entry.symbol.sidc, entry.label, selected) { pick(entry) })
        }
        tiles.cell(engine.chip(context.getString(if (showAll) R.string.back else R.string.all_types), false) { toggleAll() })
    }

    override fun placed(mark: Mark) {
        settings.recordUse(PaletteEntry(mark.symbol, mark.label))
        showAll = false
    }

    override fun resizedLabel(mark: Mark): String = context.getString(UNIT_LABELS.getValue(mark.symbol.unit))

    /** The admin's favourites, then this device's most used types that are not already there. */
    private fun favourites(identity: Identity): List<PaletteEntry> {
        val admin = settings.favourites(identity).entries
        val recent =
            settings.recents(identity).filter { r ->
                admin.none { it.symbol.unit == r.symbol.unit && it.symbol.echelon == r.symbol.echelon }
            }
        return admin + recent.map { it.copy(label = context.getString(UNIT_LABELS.getValue(it.symbol.unit))) }
    }

    private fun allTypes(identity: Identity) =
        UNIT_LABELS.map { (unit, label) -> PaletteEntry(LandUnitSymbol(identity, unit, Echelon.NONE), context.getString(label)) }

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
                LandUnit.UNSPECIFIED to R.string.unit_unknown,
                LandUnit.INFANTRY to R.string.unit_infantry,
                LandUnit.MECHANIZED_INFANTRY to R.string.unit_mech_infantry,
                LandUnit.ARMOR to R.string.unit_armor,
                LandUnit.ANTI_ARMOR to R.string.unit_anti_armor,
                LandUnit.FIELD_ARTILLERY to R.string.unit_artillery,
                LandUnit.MORTAR to R.string.unit_mortar,
                LandUnit.RECONNAISSANCE to R.string.unit_recon,
                LandUnit.UNMANNED_AERIAL to R.string.unit_uas,
            )
    }
}
