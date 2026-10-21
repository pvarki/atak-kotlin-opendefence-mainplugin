package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.drawable.Drawable
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.Timings
import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.palette.PaletteEntry
import fi.opendefence.atak.main.core.palette.Recent
import fi.opendefence.atak.main.core.symbol.Equipment
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.MilSymbol
import gov.tak.api.commons.graphics.Bitmap
import gov.tak.api.ui.ToolbarItem
import gov.tak.api.ui.ToolbarItemAdapter
import gov.tak.platform.marshal.MarshalManager

/**
 * A toolbar button that opens the marker popup. A tool only decides which identities its slider offers and which
 * favourites it shows; the popup and draw mode are the same everywhere.
 */
internal abstract class MarkerTool(
    internal val context: Context,
    internal val engine: MarkerEngine,
    internal val drawMode: DrawMode,
    internal val pen: Pen,
    internal val fire: FireEditor,
    internal val settings: Settings,
    /** The tool's name, a string resource, on ATAK's toolbar and the thumb bar. */
    val name: Int,
    /** The tool's icon, a drawable resource, on ATAK's toolbar and the thumb bar. */
    val icon: Int,
    /** The tool's toolbar reference, what admin loadouts name it by. */
    val identifier: String,
) {
    private var popup: MarkerPopup? = null

    val toolbarItem: ToolbarItem =
        ToolbarItem
            .Builder(context.getString(name), MarshalManager.marshal(context.getDrawable(icon), Drawable::class.java, Bitmap::class.java))
            .setIdentifier(identifier)
            .setListener(
                // An object, not a SAM lambda: lambdas break in release builds.
                object : ToolbarItemAdapter() {
                    override fun onClick(item: ToolbarItem) = open()
                },
            ).build()

    /** The identities the slider offers, left to right; with one, there is no slider. */
    internal abstract val identities: List<Identity>

    /** What the symbol picker offers for [identity], in order. */
    internal abstract fun favourites(identity: Identity): List<Favourite>

    internal open fun startIdentity(): Identity = identities.first()

    /** Whether tapping the symbol opens the ORBAT first, for a tool whose marks are mostly own units. */
    internal open val picksUnits: Boolean = false

    /** Whether the popup shows the mark's unit and owner, so they can change; hidden, they are my unit, if any, and me. */
    internal open val showsOwnership: Boolean = false

    internal fun orbat(): Orbat = settings.orbat()

    /** A mark was placed, as [unit] if it was an ORBAT unit: it is what this tool offers first next time. */
    internal fun placed(
        symbol: MilSymbol,
        label: String,
        equipment: Equipment?,
        ownType: String?,
        unit: String?,
    ) = settings.recordUse(Recent(PaletteEntry(symbol, label), unit), equipment, ownType)

    /** What was placed last for an identity: its favourite, the whole symbol with its size, and its equipment. */
    internal data class Made(
        val favourite: Favourite,
        val symbol: MilSymbol,
        val equipment: Equipment?,
        val ownType: String?,
    )

    /** The unit mark placed last for [identity], or null before the first; positions keep their own list. */
    internal fun lastMade(identity: Identity): Made? {
        val recent = settings.recentMarks(identity).firstOrNull { !it.entry.symbol.isControl } ?: return null
        val last = recent.entry
        // An ORBAT unit comes back as itself, found by its id, so placing it again moves its one mark; in its type now.
        val orbat = orbat()
        val unit = orbat.unit(recent.unit)?.takeIf { picksUnits }
        val favourite =
            unit?.let { Favourite(it.symbol, orbat.label(it), it.markUid, it.id) }
                ?: favourites(identity).firstOrNull { it.label == last.label && it.symbol.type == last.symbol.type }
                ?: Favourite(last.symbol.type, last.label)
        // An ORBAT unit keeps the size the ORBAT gives it, whatever size was last placed.
        val symbol =
            when {
                unit == null -> last.symbol
                unit.symbol.type != last.symbol.type -> unit.symbol
                else -> last.symbol.copy(echelon = unit.symbol.echelon)
            }
        val equipment = settings.lastEquipment(identity)?.takeIf { it in Equipment.forSymbol(symbol) }
        return Made(favourite, symbol, equipment, settings.lastOwnType(identity))
    }

    fun stop() {
        popup?.dismiss()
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
        // A toolbar or thumb bar tap: a round of the side the tool marks.
        engine.timings.start(if (Identity.FRIEND in identities) Timings.Kind.FRIENDLY else Timings.Kind.ENEMY)
        stop()
        opening?.invoke()
        popup = MarkerPopup(this).also { it.show() }
    }
}
