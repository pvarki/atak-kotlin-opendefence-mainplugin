package fi.opendefence.atak.main.enemy

import android.content.Context
import android.widget.Button
import android.widget.LinearLayout
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.AdminConfig
import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.LandUnit
import fi.opendefence.atak.main.core.symbol.LandUnitSymbol
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.MarkerTool
import fi.opendefence.atak.main.marker.Placeable
import gov.tak.api.ui.IHostUIService

/** Enemy: the admin's quick-select first (two taps), then every land unit with an echelon (three taps). */
internal class EnemyTool(
    context: Context,
    ui: IHostUIService?,
    engine: MarkerEngine,
    private val config: AdminConfig,
) : MarkerTool(context, ui, engine, R.string.enemy, R.drawable.ic_plugin, "fi.opendefence.atak.main.enemy") {
    private var more = false
    private var echelon = Echelon.PLATOON

    override fun render(into: LinearLayout) {
        heading(into, context.getString(R.string.draw_this))
        val quick = grid(into, 3)
        config.enemyPalette().entries.forEach { entry ->
            val placeable = Placeable(entry.symbol, entry.label)
            quick.cell(engine.symbolButton(placeable) { place(placeable) })
        }
        into.addView(engine.button(context.getString(if (more) R.string.less else R.string.more)) { toggleMore() })
        if (!more) return
        val units = grid(into, 3)
        UNITS.forEach { (unit, label) ->
            val placeable = Placeable(LandUnitSymbol(Identity.HOSTILE, unit, echelon), context.getString(label))
            units.cell(engine.symbolButton(placeable) { place(placeable) })
        }
        val echelons = grid(into, 3)
        val buttons = mutableMapOf<Echelon, Button>()
        ECHELONS.forEach { (e, label) ->
            buttons[e] = engine.button(context.getString(label)) { selectEchelon(e) }.also { echelons.cell(it) }
        }
        engine.highlight(buttons, echelon)
    }

    private fun toggleMore() {
        more = !more
        refresh()
    }

    private fun selectEchelon(e: Echelon) {
        echelon = e
        refresh()
    }

    private companion object {
        val UNITS =
            listOf(
                LandUnit.INFANTRY to R.string.unit_infantry,
                LandUnit.MECHANIZED_INFANTRY to R.string.unit_mech_infantry,
                LandUnit.ARMOR to R.string.unit_armor,
                LandUnit.ANTI_ARMOR to R.string.unit_anti_armor,
                LandUnit.FIELD_ARTILLERY to R.string.unit_artillery,
                LandUnit.MORTAR to R.string.unit_mortar,
                LandUnit.RECONNAISSANCE to R.string.unit_recon,
                LandUnit.UNMANNED_AERIAL to R.string.unit_uas,
                LandUnit.UNSPECIFIED to R.string.unit_unknown,
            )

        val ECHELONS =
            listOf(
                Echelon.TEAM to R.string.echelon_team,
                Echelon.SQUAD to R.string.echelon_squad,
                Echelon.PLATOON to R.string.echelon_platoon,
                Echelon.COMPANY to R.string.echelon_company,
                Echelon.NONE to R.string.echelon_none,
            )
    }
}
