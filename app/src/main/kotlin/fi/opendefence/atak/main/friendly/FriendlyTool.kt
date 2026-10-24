package fi.opendefence.atak.main.friendly

import android.content.Context
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.palette.Favourite
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.marker.DrawMode
import fi.opendefence.atak.main.marker.FireEditor
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.MarkerTool
import fi.opendefence.atak.main.marker.Pen

/**
 * Friendly: what our own side has, by kind: units, positions, routes and areas. A mark belongs to the ORBAT unit picked
 * for it, else to mine, else to none, and has an owner, who drew it and keeps it (me by default). Units come from the
 * ORBAT (today the admin's ORBAT-lite, else the built-in Finnish rifle company), labelled APP-6 style, e.g. 1R/1J, and
 * each keeps one mark, so placing it again moves it; the admin's friendly types follow.
 */
internal class FriendlyTool(
    context: Context,
    engine: MarkerEngine,
    drawMode: DrawMode,
    pen: Pen,
    fire: FireEditor,
    settings: Settings,
) : MarkerTool(
        context,
        engine,
        drawMode,
        pen,
        fire,
        settings,
        R.string.friendly,
        R.drawable.ic_friendly,
        IDENTIFIER,
    ) {
    override val identities = listOf(Identity.FRIEND)

    override val showsOwnership = true

    override val picksUnits = true

    /** The admin's friendly types, for what the ORBAT does not have; the ORBAT itself is picked as a tree. */
    override fun favourites(identity: Identity): List<Favourite> =
        settings.favourites(identity).types().map { Favourite(it.symbol, it.label) }

    companion object {
        /** The tool's toolbar reference. */
        const val IDENTIFIER = "fi.opendefence.atak.main.friendly"
    }
}
