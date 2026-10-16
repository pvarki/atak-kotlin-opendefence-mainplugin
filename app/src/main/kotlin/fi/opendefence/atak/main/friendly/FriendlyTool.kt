package fi.opendefence.atak.main.friendly

import android.content.Context
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.marker.DrawMode
import fi.opendefence.atak.main.marker.Favourite
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.MarkerTool

/**
 * Friendly: own units from the ORBAT (today the admin's ORBAT-lite), named by their callsigns, my unit first. Each unit
 * keeps one mark, so placing it again moves it. Without an ORBAT, the admin's friendly favourites stand in.
 */
internal class FriendlyTool(
    context: Context,
    engine: MarkerEngine,
    drawMode: DrawMode,
    settings: Settings,
) : MarkerTool(context, engine, drawMode, settings, R.string.friendly, R.drawable.ic_friendly, "fi.opendefence.atak.main.friendly") {
    override val identities = listOf(Identity.FRIEND)

    override fun favourites(identity: Identity): List<Favourite> {
        val orbat = settings.orbat()
        if (orbat.units.isEmpty()) return settings.favourites(identity).entries.map { Favourite(it.symbol, it.label) }
        return orbat.forPicker(settings.myUnitId()).map { Favourite(it.symbol, it.callsign, it.markUid) }
    }
}
