package fi.opendefence.atak.main.friendly

import android.content.Context
import android.widget.LinearLayout
import android.widget.Toast
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.AdminConfig
import fi.opendefence.atak.main.core.orbat.OrbatUnit
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.MarkerTool
import fi.opendefence.atak.main.marker.Placeable
import gov.tak.api.ui.IHostUIService

/**
 * Friendly: own units from the ORBAT (today the admin's ORBAT-lite), with their callsigns. My unit first, with "here"
 * at my GPS position; then the units under mine, then the rest. Each unit keeps one mark, so placing it again moves
 * it. Without an ORBAT, the admin's friendly quick-select stands in.
 */
internal class FriendlyTool(
    context: Context,
    ui: IHostUIService?,
    engine: MarkerEngine,
    private val config: AdminConfig,
) : MarkerTool(context, ui, engine, R.string.friendly, R.drawable.ic_friendly, "fi.opendefence.atak.main.friendly") {
    override fun render(into: LinearLayout) {
        val orbat = config.orbat()
        if (orbat.units.isEmpty()) {
            heading(into, context.getString(R.string.draw_this))
            val quick = grid(into, 3)
            config.friendlyPalette().entries.forEach { entry ->
                val placeable = Placeable(entry.symbol, entry.label)
                quick.cell(engine.symbolButton(placeable) { place(placeable) })
            }
            return
        }
        val mine = orbat.unit(config.myUnitId())
        if (mine == null) {
            heading(into, context.getString(R.string.choose_unit))
            val units = grid(into, 2)
            orbat.units.forEach { unit -> units.cell(engine.symbolButton(placeable(unit)) { choose(unit) }) }
            return
        }
        heading(into, context.getString(R.string.my_unit, mine.callsign))
        val row = grid(into, 3)
        row.cell(engine.button(context.getString(R.string.here)) { hereNow(mine) })
        row.cell(engine.button(context.getString(R.string.on_map)) { place(placeable(mine)) })
        row.cell(engine.button(context.getString(R.string.change)) { choose(null) })
        heading(into, context.getString(R.string.other_units))
        val others = grid(into, 2)
        orbat.forPicker(mine.id).filter { it != mine }.forEach { unit ->
            val placeable = placeable(unit)
            others.cell(engine.symbolButton(placeable) { place(placeable) })
        }
    }

    private fun choose(unit: OrbatUnit?) {
        config.setMyUnit(unit?.id) // the config listener refreshes the pane
    }

    private fun hereNow(unit: OrbatUnit) {
        val position = engine.myPosition()
        if (position == null) {
            Toast.makeText(MapView.getMapView().context, context.getString(R.string.no_gps), Toast.LENGTH_SHORT).show()
            return
        }
        sendNow(placeable(unit), position)
    }

    private fun placeable(unit: OrbatUnit) = Placeable(unit.symbol, unit.callsign, uid = unit.markUid, designation = unit.callsign)
}
