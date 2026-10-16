package fi.opendefence.atak.main.enemy

import android.content.Context
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.palette.Palette
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.marker.DrawMode
import fi.opendefence.atak.main.marker.Favourite
import fi.opendefence.atak.main.marker.FireEditor
import fi.opendefence.atak.main.marker.Kind
import fi.opendefence.atak.main.marker.MarkerEngine
import fi.opendefence.atak.main.marker.MarkerTool
import fi.opendefence.atak.main.marker.Pen

/**
 * Enemy, unknown and neutral contacts. The slider picks the affiliation, and each has its own favourites: the admin's,
 * then this device's most used.
 */
internal class EnemyTool(
    context: Context,
    engine: MarkerEngine,
    drawMode: DrawMode,
    pen: Pen,
    fire: FireEditor,
    settings: Settings,
) : MarkerTool(context, engine, drawMode, pen, fire, settings, R.string.enemy, R.drawable.ic_plugin, "fi.opendefence.atak.main.enemy") {
    // A threat scale, left to right, in the APP-6 colours: green, yellow, red.
    override val identities = listOf(Identity.NEUTRAL, Identity.UNKNOWN, Identity.HOSTILE)

    // The same drawing tools as Friendly, under the affiliation slider: their positions, obstacles and movement.
    override val kinds = Kind.entries

    override fun startIdentity(): Identity = settings.lastAffiliation()

    override fun identityChanged(identity: Identity) = settings.setLastAffiliation(identity)

    /** Types only, the admin's first, then this device's recent ones; the size is picked in the popup. */
    override fun favourites(identity: Identity): List<Favourite> =
        Palette(settings.favourites(identity).entries + settings.recents(identity)).types().map { Favourite(it.symbol, it.label) }
}
