package fi.opendefence.atak.main.marker

import android.graphics.Color
import com.atakmap.android.maps.MapView
import com.atakmap.android.maps.Polyline
import com.atakmap.android.maps.Shape
import com.atakmap.coremap.maps.coords.GeoPoint
import com.atakmap.map.AtakMapView
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max

/**
 * Washes the map out with white, so marks stand out on busy imagery: a see-through white area under every mark that
 * follows the view, drawn by ATAK like any shape and never touched.
 */
internal class MapDimmer {
    private var veil: Polyline? = null
    private var percent = 0

    // Where the veil is centred and how far it reaches, in degrees; it is moved only when the view leaves it.
    private var centre = GeoPoint(0.0, 0.0)
    private var reach = 0.0

    private val follow =
        object : AtakMapView.OnMapMovedListener {
            override fun onMapMoved(
                view: AtakMapView,
                animate: Boolean,
            ) = cover(force = false)
        }

    /** [percent] white over the map, 0 to switch it off. */
    fun set(percent: Int) {
        val map = MapView.getMapView() ?: return
        this.percent = percent.coerceIn(0, MAX)
        if (this.percent == 0) return stop()
        val shape =
            veil ?: Polyline(UID).also {
                it.style = Polyline.STYLE_CLOSED_MASK or Shape.STYLE_FILLED_MASK
                it.strokeColor = Color.TRANSPARENT
                it.setClickable(false)
                it.setZOrder(UNDER_EVERYTHING)
                it.setMetaBoolean("addToObjList", false) // not a mark
                map.rootGroup.addItem(it)
                map.addOnMapMovedListener(follow)
                veil = it
            }
        shape.fillColor = Color.argb(this.percent * OPAQUE / MAX, OPAQUE, OPAQUE, OPAQUE)
        cover(force = true)
    }

    fun stop() {
        val shape = veil ?: return
        veil = null
        MapView.getMapView()?.removeOnMapMovedListener(follow)
        shape.removeFromGroup()
    }

    // A square three times the view, re-centred once the view nears its edge or outgrows it.
    private fun cover(force: Boolean) {
        val shape = veil ?: return
        val map = MapView.getMapView() ?: return
        val at = map.centerPoint?.get() ?: return
        val lat = at.latitude
        val lon = at.longitude
        val metres = map.mapResolution * max(map.width, map.height)
        val span = (metres / (METRES_PER_DEGREE * cos(Math.toRadians(lat)).coerceAtLeast(MIN_COS))).coerceIn(MIN_SPAN, MAX_SPAN)
        // Moved near its edge, outgrown, or zoomed in so far that it is needlessly large: ATAK does not draw a veil
        // that spans much of the globe, as one laid while ATAK starts up, seeing the whole world, would.
        val inside = abs(lat - centre.latitude) < reach / 2 && abs(lon - centre.longitude) < reach / 2
        val fits = span < reach && span * GROW * GROW > reach
        if (inside && fits && !force) return
        centre = GeoPoint(lat, lon)
        reach = span * GROW
        val south = (lat - reach).coerceAtLeast(-LATITUDE)
        val north = (lat + reach).coerceAtMost(LATITUDE)
        val west = lon - reach
        val east = lon + reach
        shape.setPoints(arrayOf(GeoPoint(south, west), GeoPoint(south, east), GeoPoint(north, east), GeoPoint(north, west)))
    }

    private companion object {
        const val UID = "odmain-map-dimmer"
        const val MAX = 100
        const val OPAQUE = 255
        const val UNDER_EVERYTHING = 1.0e7 // ATAK draws the highest z first
        const val GROW = 3.0
        const val MIN_SPAN = 0.01 // degrees
        const val MAX_SPAN = 40.0
        const val LATITUDE = 85.0
        const val METRES_PER_DEGREE = 111_320.0
        const val MIN_COS = 0.1 // near the poles a degree east is tiny
    }
}
