package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.drawable.Drawable
import com.atakmap.coremap.maps.coords.GeoPoint
import fi.opendefence.atak.main.R
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.handoff.MarkOpenState
import fi.opendefence.atak.main.core.item.MarkDraft
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.Favourite
import fi.opendefence.atak.main.core.palette.PaletteEntry
import fi.opendefence.atak.main.core.palette.Recent
import fi.opendefence.atak.main.core.symbol.Equipment
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import fi.opendefence.atak.main.core.symbol.Sides
import gov.tak.api.commons.graphics.Bitmap
import gov.tak.api.ui.ToolbarItem
import gov.tak.api.ui.ToolbarItemAdapter
import gov.tak.platform.marshal.MarshalManager

/**
 * Markers: one toolbar button that opens the marker popup for every side, Friendly, Neutral, Unknown and Enemy, on one
 * slider, always on Unknown. Friendly marks are our own side's: each belongs to the unit picked for it from the ORBAT
 * (order of battle, the tree of units), else to mine, else to none, and has an owner, who drew it and keeps it (me by
 * default). Units come from the ORBAT (the admin's, else the built-in Finnish rifle company), labelled APP-6 style,
 * e.g. 1R/1J, and each keeps one mark, so placing it again moves it. The others are contacts, each side with its own
 * favourites: the admin's, then this device's most used.
 */
internal class MarkerTool(
    internal val context: Context,
    internal val engine: MarkerEngine,
    internal val drawMode: DrawMode,
    internal val pen: Pen,
    internal val fire: FireEditor,
    internal val settings: Settings,
    /** Whether draw mode, the pen, the firing-area editor or an ODMain sheet has the screen. */
    private val busy: () -> Boolean,
) {
    private var popup: MarkerPopup? = null

    /** The tool's name, a string resource, on ATAK's toolbar and the thumb bar. */
    val name = R.string.markers

    /** The tool's icon, a drawable resource, on ATAK's toolbar and the thumb bar. */
    val icon = R.drawable.ic_marker

    val toolbarItem: ToolbarItem =
        ToolbarItem
            .Builder(context.getString(name), MarshalManager.marshal(context.getDrawable(icon), Drawable::class.java, Bitmap::class.java))
            .setIdentifier(IDENTIFIER)
            .setListener(
                // An object, not a SAM lambda: lambdas break in release builds.
                object : ToolbarItemAdapter() {
                    override fun onClick(item: ToolbarItem) = open()
                },
            ).build()

    /** What the symbol picker offers for [identity], in order, types only, the size being picked in the popup. */
    internal fun favourites(identity: Identity): List<Favourite> =
        settings.favourites(identity).offered(identity, settings.recents(identity))

    internal fun orbat(): Orbat = settings.orbat()

    /** A mark was placed, as [unit] if it was an ORBAT unit: it is what this side offers first next time. */
    internal fun placed(
        symbol: MilSymbol,
        label: String,
        equipment: Equipment?,
        ownType: String?,
        unit: String?,
    ) = settings.recordUse(Recent(PaletteEntry(symbol, label), unit), equipment, ownType)

    /** The unit mark placed last for [identity], or null before the first ([MarkDraft.last]). */
    internal fun lastMade(identity: Identity): MarkDraft? =
        MarkDraft.last(
            settings.recentMarks(identity),
            orbat(),
            Sides.picksUnits(identity),
            { favourites(identity) },
            settings.lastEquipment(identity),
            settings.lastOwnType(identity),
        )

    fun stop() {
        popup?.stop()
        popup = null
        drawMode.stop()
        pen.stop()
        fire.stop()
    }

    /** Runs as the popup opens, e.g. to ask the server for a newer setup. */
    var opening: (() -> Unit)? = null

    /**
     * Opens the popup on a mark of mine, filled from it, with Save; [copy] opens it as a new mark with its content. The
     * field timings' round goes on only if it placed its mark: what the Edit places is never timed.
     */
    fun edit(
        editing: Editing,
        copy: Boolean = false,
    ) {
        engine.timings.edit()
        stop()
        popup =
            MarkerPopup(this, editing).also {
                it.show()
                if (copy) it.copy()
            }
    }

    /** The toolbar's tap, and the thumb bar's: opens the popup, unless one asks first. */
    fun open() {
        if (popup?.mayReopen() == false) return
        engine.timings.start() // a toolbar or thumb bar tap: a round, of the side placed
        stop()
        opening?.invoke()
        popup = MarkerPopup(this).also { it.show() }
    }

    /**
     * Opens the popup at [at] for a family plugin's `P.MARK_OPEN`: on the Enemy side, with the plugin's [line] under the
     * header, and Place putting the mark straight at [at], with the height and the error radius [at] holds. [onDone]
     * hears once how it ended: placed, with the mark's uid when it is one mark, or cancelled. While [busy], nothing
     * opens and [onDone] hears [MarkOpenState.BUSY] at once.
     */
    fun openAt(
        at: GeoPoint,
        line: String,
        onDone: (MarkOpenState, String?) -> Unit,
    ) {
        if (busy()) return onDone(MarkOpenState.BUSY, null)
        engine.timings.edit() // a plugin's tap is no toolbar tap: no round of its own, and none left over
        stop()
        popup = MarkerPopup(this, ask = MarkerPopup.Asked(at, line, onDone)).also { it.show() }
    }

    companion object {
        /** The tool's toolbar reference, what admin loadouts name it by. */
        const val IDENTIFIER = "fi.opendefence.atak.main.marker"
    }
}
