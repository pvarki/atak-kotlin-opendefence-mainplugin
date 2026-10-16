package fi.opendefence.atak.main.marker

import android.content.Context
import android.graphics.drawable.Drawable
import fi.opendefence.atak.main.config.Settings
import fi.opendefence.atak.main.core.palette.PaletteEntry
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
    internal val settings: Settings,
    title: Int,
    icon: Int,
    /** The tool's toolbar reference, what admin loadouts name it by. */
    val identifier: String,
) {
    private var popup: MarkerPopup? = null

    val toolbarItem: ToolbarItem =
        ToolbarItem
            .Builder(context.getString(title), MarshalManager.marshal(context.getDrawable(icon), Drawable::class.java, Bitmap::class.java))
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

    internal open fun identityChanged(identity: Identity) = Unit

    /** A mark was placed: it is what this tool offers first next time. */
    internal fun placed(
        symbol: MilSymbol,
        label: String,
        equipment: Equipment?,
        ownType: String?,
    ) = settings.recordUse(PaletteEntry(symbol, label), equipment, ownType)

    /** What was placed last for an identity: its favourite, the whole symbol with its size, and its equipment. */
    internal data class Made(
        val favourite: Favourite,
        val symbol: MilSymbol,
        val equipment: Equipment?,
        val ownType: String?,
    )

    /** The mark placed last for [identity], or null before the first. */
    internal fun lastMade(identity: Identity): Made? {
        val last = settings.recents(identity).firstOrNull() ?: return null
        val favourite =
            favourites(identity).firstOrNull { it.label == last.label && it.symbol.type == last.symbol.type }
                ?: Favourite(last.symbol.type, last.label)
        val equipment = settings.lastEquipment(identity)?.takeIf { it in Equipment.forSymbol(last.symbol) }
        return Made(favourite, last.symbol, equipment, settings.lastOwnType(identity))
    }

    fun stop() {
        popup?.dismiss()
        popup = null
        drawMode.stop()
    }

    private fun open() {
        stop()
        popup = MarkerPopup(this).also { it.show() }
    }
}
