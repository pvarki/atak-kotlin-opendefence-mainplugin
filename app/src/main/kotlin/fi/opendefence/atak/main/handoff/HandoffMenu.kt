package fi.opendefence.atak.main.handoff

import android.content.Context
import com.atakmap.android.maps.MapItem
import com.atakmap.android.maps.MapView
import com.atakmap.android.menu.MapMenuButtonWidget
import com.atakmap.android.menu.MapMenuHandler
import com.atakmap.android.menu.MapMenuReceiver
import com.atakmap.android.menu.MapMenuWidget
import com.atakmap.android.util.IconUtilities
import fi.opendefence.atak.main.R
import gov.tak.api.widgets.IMapMenuButtonWidget
import gov.tak.platform.commons.graphics.Icon

/**
 * ODMain's buttons on ATAK's radial menu: Send to…, the usual share sign, on every item Send to… shows
 * ([Handoffs.sendable]), the target, Request, on every mark or drawn area that a live fires plugin takes ([fireable]),
 * and ODMain's own icon on a mark of mine ([mine]) alone. On anything else the radial is exactly ATAK's, and while draw
 * mode, the pen or an ODMain sheet has the screen it gets none. A button only opens: a tap hides the menu, then opens the
 * card on my mark ([open]), Send to… on the item ([sendTo]) or the Request sheet on it ([request]), found again by its
 * uid.
 */
internal class HandoffMenu(
    private val context: Context,
    private val handoffs: Handoffs,
    /** Whether a live fires plugin takes the item: the target button shows only then. */
    private val fireable: (MapItem) -> Boolean,
    private val mine: (String) -> Boolean,
    private val open: (String) -> Unit,
    private val sendTo: (String) -> Unit,
    private val request: (String) -> Unit,
) {
    // Each icon as the radial takes it, by its drawable and size.
    private val images = HashMap<Pair<Int, Int>, String?>()

    private val own = click { open(it) }
    private val share = click { sendTo(it) }
    private val target = click { request(it) }

    private val handler =
        object : MapMenuHandler {
            override fun updateMenu(
                item: MapItem?,
                menu: MapMenuWidget?,
            ) {
                handoffs.radialOpened()
                val uid = item?.uid ?: return
                if (menu == null || handoffs.busy()) return
                if (mine(uid)) addButton(menu, own, R.drawable.ic_plugin)
                if (handoffs.sendable(item)) addButton(menu, share, R.drawable.ic_share)
                if (fireable(item)) addButton(menu, target, R.drawable.ic_target, R.string.fires_row)
            }
        }

    fun start() {
        MapMenuReceiver.getInstance()?.registerMapMenuHandler(handler)
    }

    /** ATAK keeps a handler across a plugin reload unless it is taken off. */
    fun stop() {
        MapMenuReceiver.getInstance()?.unregisterMapMenuHandler(handler)
    }

    private fun click(action: (String) -> Unit) =
        object : IMapMenuButtonWidget.OnButtonClickHandler {
            override fun isSupported(opaque: Any?): Boolean = opaque is MapItem

            override fun performAction(opaque: Any?) {
                val uid = (opaque as? MapItem)?.uid ?: return
                MapMenuReceiver.getInstance()?.hideMenu()
                action(uid)
            }
        }

    // ATAK places a radial button by the geometry its menu file gives it, so this one takes a neighbour's; ATAK then
    // spreads the buttons round the ring again.
    private fun addButton(
        menu: MapMenuWidget,
        click: IMapMenuButtonWidget.OnButtonClickHandler,
        drawable: Int,
        description: Int? = null,
    ) {
        val buttons = menu.children.filterIsInstance<MapMenuButtonWidget>()
        if (buttons.any { it.onButtonClickHandler === click }) return
        val like = buttons.firstOrNull() ?: return
        val icon = like.widgetIcon
        val width = icon?.width ?: SIZE
        val height = icon?.height ?: SIZE
        val button = MapMenuButtonWidget(MapView.getMapView().context)
        button.widgetIcon =
            Icon
                .Builder()
                .setImageUri(0, image(drawable, width, height))
                .setSize(width, height)
                .setAnchor(icon?.anchorX ?: (width / 2), icon?.anchorY ?: (height / 2))
                .build()
        button.widgetBackground = like.widgetBackground
        button.setButtonSize(like.buttonSpan, like.buttonWidth)
        button.setOrientation(like.orientationAngle, like.orientationRadius)
        button.layoutWeight = like.layoutWeight
        button.onButtonClickHandler = click
        description?.let { button.name = context.getString(it) } // the widget's name, the only words a radial button takes
        menu.addChildWidget(button)
    }

    /** An icon as the radial takes an image, a data URI, at its neighbours' size, so ODMain's buttons match; drawn once. */
    private fun image(
        drawable: Int,
        width: Int,
        height: Int,
    ): String? =
        images.getOrPut(drawable to width) {
            context.getDrawable(drawable)?.let { IconUtilities.encodeBitmap(IconUtilities.getBitmap(it, width, height)) }
        }

    private companion object {
        const val SIZE = 64 // pixels, when the neighbour has no icon
    }
}
