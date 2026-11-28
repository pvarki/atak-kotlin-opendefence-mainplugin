package fi.opendefence.atak.main.marker

import com.atakmap.android.maps.MapView
import com.atakmap.coremap.maps.coords.GeoPoint
import com.atakmap.map.CameraController
import fi.opendefence.atak.main.core.bar.BarLayout
import fi.opendefence.atak.main.core.inbox.MapArea
import fi.opendefence.atak.main.core.inbox.MapCamera
import fi.opendefence.atak.main.core.inbox.Px

/**
 * Moving the map's camera, and only the camera, so something fills the part of the map that ATAK's toolbar and buttons
 * and a card of ODMain's leave free ([MapFit] works out where): the Inbox's card and the marker popup a plugin opens at a
 * point share it. [room] says what the map offers, [go] moves it.
 */
internal class MapFly(
    private val look: Look,
) {
    /**
     * What a fit is given of the map: the part of it [open] to the camera, the [focus] pixel the camera's centre is at,
     * the [rotation] the screen's top faces, the [clear] margin in px a marker is kept inside the room, and the [least]
     * room in px a popup must leave the camera: a thinner band of map is none.
     */
    class Room(
        val open: MapArea,
        val focus: Px,
        val rotation: Double,
        val clear: Float,
        val least: Float,
    )

    /** What the [map] offers now, or null before it has a size. */
    fun room(map: MapView): Room? {
        if (map.width <= 0 || map.height <= 0) return null
        val side = look.dp(SIDE_DP).toFloat()
        val open = MapArea(side, look.dp(BarLayout.TOOLBAR_DP).toFloat(), map.width - side, map.height - look.dp(EDGE_DP).toFloat())
        val centre = map.forward(map.centerPoint.get())
        val inside = centre != null && centre.x in 0f..map.width.toFloat() && centre.y in 0f..map.height.toFloat()
        val focus = if (inside) Px(centre.x, centre.y) else Px(map.width / 2f, map.height / 2f)
        return Room(open, focus, map.mapRotation, look.dp(MARK_DP).toFloat(), look.dp(LEAST_DP).toFloat())
    }

    /** Moves the [map] to [camera] at once, without animation; nothing where there is no camera. */
    fun go(
        map: MapView,
        camera: MapCamera?,
    ) {
        camera ?: return
        CameraController.Programmatic.panTo(map.renderer3, GeoPoint(camera.centre.lat, camera.centre.lon), false)
        CameraController.Programmatic.zoomTo(map.renderer3, camera.gsd, false) // its gsd, not a map scale
    }

    private companion object {
        const val SIDE_DP = 48 // ATAK's buttons at the map's left edge, and as much on the right
        const val EDGE_DP = 8
        const val MARK_DP = 40 // a marker and its label, mine too: what a fly keeps clear of the card and edges
        const val LEAST_DP = 32 // the thinnest band of map a popup may leave the point: under it nothing is shown there
    }
}
