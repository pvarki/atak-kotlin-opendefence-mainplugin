package fi.opendefence.atak.main.friendly

import android.content.Context
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.atakmap.android.maps.MapView
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.orbat.OrbatUnit
import fi.opendefence.atak.main.core.palette.PaletteEntry
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.MarkerTool
import gov.tak.api.ui.IHostUIService

/**
 * Friendly: own units from the ORBAT (today the admin's ORBAT-lite), with their callsigns. My unit first, with "here"
 * at my GPS position; each unit keeps one mark, so placing it again moves it. Without an ORBAT, the admin's friendly
 * favourites stand in.
 */
internal class FriendlyTool(
    context: Context,
    ui: IHostUIService?,
    engine: MarkerEngine,
    settings: Settings,
) : MarkerTool(context, ui, engine, settings, R.string.friendly, R.drawable.ic_friendly, "fi.opendefence.atak.main.friendly") {
    override fun render(into: LinearLayout) {
        val orbat = settings.orbat()
        val mine = orbat.unit(settings.myUnitId())
        if (orbat.units.isNotEmpty() && mine == null) {
            into.addView(TextView(context).apply { text = context.getString(R.string.choose_unit) })
            val tiles = grid(into, 4)
            orbat.units.forEach { unit -> tiles.cell(engine.tile(unit.symbol.sidc, unit.callsign, false) { settings.setMyUnit(unit.id) }) }
            return
        }
        if (mine != null) {
            val row = grid(into, 3)
            row.cell(TextView(context).apply { text = context.getString(R.string.my_unit, mine.callsign) })
            row.cell(engine.link(context.getString(R.string.here)) { hereNow(mine) })
            row.cell(engine.link(context.getString(R.string.change)) { settings.setMyUnit(null) })
        }
        statusAndForm(into, setOf(Field.ACTIVITY, Field.DIRECTION))
        val tiles = grid(into, 4)
        if (mine == null) {
            settings.favourites(Identity.FRIEND).entries.forEach { entry ->
                tiles.cell(engine.tile(entry.symbol.sidc, entry.label, draft?.label == entry.label && draft?.at == null) { pick(entry) })
            }
        } else {
            orbat.forPicker(mine.id).forEach { unit ->
                val selected = draft?.uid == unit.markUid && draft?.at == null
                tiles.cell(engine.tile(unit.symbol.sidc, unit.callsign, selected) { pick(entry(unit), unit.markUid, unit.callsign) })
            }
        }
    }

    private fun hereNow(unit: OrbatUnit) {
        val position = engine.myPosition()
        if (position == null) {
            Toast.makeText(MapView.getMapView().context, context.getString(R.string.no_gps), Toast.LENGTH_SHORT).show()
            return
        }
        placeNow(entry(unit), position, unit.markUid, unit.callsign)
    }

    private fun entry(unit: OrbatUnit) = PaletteEntry(unit.symbol, unit.callsign)
}
