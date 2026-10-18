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
import fi.opendefence.atak.main.core.handoff.Offer
import gov.tak.api.widgets.IMapMenuButtonWidget
import gov.tak.platform.commons.graphics.Icon

/**
 * ODMain's one button on ATAK's radial menu, ODMain's own icon, on a mark of mine ([mine]) and on a mark a live offer
 * takes ([Handoffs.offersFor]). On anyone else's mark that no offer takes, the radial is exactly ATAK's. The button only
 * opens: a tap hides the menu and opens the card on a mark of mine ([open]), or hands the mark, found again by its uid,
 * to [Handoffs].
 */
internal class HandoffMenu(
    private val context: Context,
    private val handoffs: Handoffs,
    private val mine: (String) -> Boolean,
    private val open: (String) -> Unit,
) {
    private var image: String? = null
    private var imageSize = 0

    // The offers the radial was opened with, by the mark's uid: if they are gone by the tap, the card names one.
    private var shown: Pair<String, List<Offer>>? = null

    private val click =
        object : IMapMenuButtonWidget.OnButtonClickHandler {
            override fun isSupported(opaque: Any?): Boolean = opaque is MapItem

            override fun performAction(opaque: Any?) {
                val uid = (opaque as? MapItem)?.uid ?: return
                MapMenuReceiver.getInstance()?.hideMenu()
                if (mine(uid)) return open(uid)
                handoffs.tapped(uid, shown?.takeIf { it.first == uid }?.second.orEmpty())
            }
        }

    private val handler =
        object : MapMenuHandler {
            override fun updateMenu(
                item: MapItem?,
                menu: MapMenuWidget?,
            ) {
                handoffs.radialOpened()
                val uid = item?.uid ?: return
                val offers = handoffs.offersFor(item)
                val my = mine(uid) && !handoffs.busy()
                if (menu == null || (offers.isEmpty() && !my)) return
                shown = uid to offers
                addButton(menu)
            }
        }

    fun start() {
        MapMenuReceiver.getInstance()?.registerMapMenuHandler(handler)
    }

    /** ATAK keeps a handler across a plugin reload unless it is taken off. */
    fun stop() {
        MapMenuReceiver.getInstance()?.unregisterMapMenuHandler(handler)
    }

    // ATAK places a radial button by the geometry its menu file gives it, so this one takes a neighbour's; ATAK then
    // spreads the buttons round the ring again.
    private fun addButton(menu: MapMenuWidget) {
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
                .setImageUri(0, image(width, height))
                .setSize(width, height)
                .setAnchor(icon?.anchorX ?: (width / 2), icon?.anchorY ?: (height / 2))
                .build()
        button.widgetBackground = like.widgetBackground
        button.setButtonSize(like.buttonSpan, like.buttonWidth)
        button.setOrientation(like.orientationAngle, like.orientationRadius)
        button.layoutWeight = like.layoutWeight
        button.onButtonClickHandler = click
        menu.addChildWidget(button)
    }

    /** ODMain's icon as the radial takes an image, a data URI, at its neighbours' size; drawn once per size. */
    private fun image(
        width: Int,
        height: Int,
    ): String? {
        if (image == null || imageSize != width) {
            val glyph = context.getDrawable(R.drawable.ic_plugin) ?: return null
            image = IconUtilities.encodeBitmap(IconUtilities.getBitmap(glyph, width, height))
            imageSize = width
        }
        return image
    }

    private companion object {
        const val SIZE = 64 // pixels, when the neighbour has no icon
    }
}
