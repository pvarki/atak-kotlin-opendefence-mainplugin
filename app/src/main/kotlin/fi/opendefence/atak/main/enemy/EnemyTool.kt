package fi.opendefence.atak.main.enemy

import android.content.Context
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.palette.PaletteEntry
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.marker.DrawMode
import fi.opendefence.atak.main.marker.Favourite
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.MarkerTool

/**
 * Enemy and unknown contacts. The slider picks the affiliation, and each has its own favourites: the admin's, then this
 * device's most used.
 */
internal class EnemyTool(
    context: Context,
    engine: MarkerEngine,
    drawMode: DrawMode,
    settings: Settings,
) : MarkerTool(context, engine, drawMode, settings, R.string.enemy, R.drawable.ic_plugin, "fi.opendefence.atak.main.enemy") {
    override val identities = listOf(Identity.UNKNOWN, Identity.HOSTILE)

    override fun startIdentity(): Identity = settings.lastAffiliation()

    override fun identityChanged(identity: Identity) = settings.setLastAffiliation(identity)

    override fun favourites(identity: Identity): List<Favourite> {
        val admin = settings.favourites(identity).entries
        val recent = settings.recents(identity).filter { r -> admin.none { it.symbol.sidc == r.symbol.sidc } }
        return (admin + recent).map { Favourite(it.symbol, it.label) }
    }

    override fun placed(
        symbol: MilSymbol,
        label: String,
    ) = settings.recordUse(PaletteEntry(symbol, label))
}
