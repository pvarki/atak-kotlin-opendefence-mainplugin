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
 * follows the view, drawn by ATAK like any shape and never touched. Zoomed out to continents and the globe, where no
 * mark can be read anyway, there is none.
 */
internal class MapDimmer {
    private var veil: Polyline? = null
    private var percent = 0

    // Where the veil is centred and how far it reaches, in degrees, and the scale and tilt it was laid for; it is laid
    // again only when the view leaves it, zooms well in or out, or tilts.
    private var centre = GeoPoint(0.0, 0.0)
    private var reach = 0.0
    private var scale = 0.0
    private var tilt = 0.0

    // ATAK tells of each move on its render thread: the veil follows on the main thread, where every field here is
    // touched, once per turn of it however many moves came.
    @Volatile private var queued = false
    private val relay =
        object : Runnable {
            override fun run() {
                queued = false
                cover(force = false)
            }
        }
    private val follow =
        object : AtakMapView.OnMapMovedListener {
            override fun onMapMoved(
                view: AtakMapView,
                animate: Boolean,
            ) {
                if (queued) return
                queued = true
                if (MapView.getMapView()?.post(relay) != true) queued = false
            }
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
                veil = it
                map.rootGroup.addItem(it)
                map.addOnMapMovedListener(follow)
            }
        shape.fillColor = Color.argb(this.percent * OPAQUE / MAX, OPAQUE, OPAQUE, OPAQUE)
        cover(force = true)
    }

    fun stop() {
        val shape = veil ?: return
        veil = null
        MapView.getMapView()?.apply {
            removeOnMapMovedListener(follow)
            removeCallbacks(relay)
        }
        queued = false
        shape.removeFromGroup()
    }

    // A square three times the view, laid again once the view nears its edge, zooms or tilts. Only arithmetic until
    // then, for this runs on every step of a pan.
    private fun cover(force: Boolean) {
        val shape = veil ?: return
        val map = MapView.getMapView() ?: return
        val at = map.centerPoint?.get() ?: return
        val lat = at.latitude
        val lon = at.longitude
        val metres = map.mapResolution * max(map.width, map.height)
        val wide = metres / (METRES_PER_DEGREE * cos(Math.toRadians(lat)).coerceAtLeast(MIN_COS))
        // Wider, the square reaches round the globe and up to the poles, where ATAK shows a white cap or a dark dot.
        if (wide > MAX_SPAN) return hide(shape)
        val flat = wide.coerceAtLeast(MIN_SPAN)
        val tilted = map.mapTilt
        // Moved near its edge, outgrown, tilted, or zoomed in so far that it is needlessly large: ATAK does not draw a
        // veil that spans much of the globe, as one laid while ATAK starts up, seeing the whole world, would.
        val inside = abs(lat - centre.latitude) < reach / 2 && abs(lon - centre.longitude) < reach / 2
        val fits = flat < scale * GROW && flat * GROW > scale && abs(tilted - tilt) < TILT_STEP
        if (inside && fits && !force) return
        // Tilted, the view reaches far beyond what the scale at its centre says.
        val span = max(flat, 2 * reachInView(map, lat, lon)).coerceIn(MIN_SPAN, MAX_SPAN)
        centre = GeoPoint(lat, lon)
        reach = span * GROW
        scale = flat
        tilt = tilted
        val south = (lat - reach).coerceAtLeast(-LATITUDE)
        val north = (lat + reach).coerceAtMost(LATITUDE)
        val west = lon - reach
        val east = lon + reach
        shape.setPoints(arrayOf(GeoPoint(south, west), GeoPoint(south, east), GeoPoint(north, east), GeoPoint(north, west)))
        shape.visible = true
    }

    private fun hide(shape: Polyline) {
        scale = 0.0 // laid for no view: laid again, and shown, once the view is narrow enough
        if (shape.visible) shape.visible = false
    }

    // How far from the centre the ground in view goes, in degrees: to the corners, or, for a top corner in the sky, to
    // the first ground below it on its edge.
    private fun reachInView(
        map: MapView,
        lat: Double,
        lon: Double,
    ): Double {
        val height = map.height.toFloat()
        var reach = 0.0
        for (x in floatArrayOf(0f, map.width.toFloat())) {
            val top = (0..EDGE_STEPS).firstNotNullOfOrNull { ground(map, x, height * it / EDGE_STEPS) }
            for (p in listOfNotNull(top, ground(map, x, height))) {
                val east = ((p.longitude - lon) % FULL_TURN + FULL_TURN + HALF_TURN) % FULL_TURN - HALF_TURN // across 180° too
                reach = max(reach, max(abs(p.latitude - lat), abs(east)))
            }
        }
        return reach
    }

    private fun ground(
        map: MapView,
        x: Float,
        y: Float,
    ): GeoPoint? = map.inverse(x, y).get().takeIf { it.isValid }

    private companion object {
        const val UID = "odmain-map-dimmer"
        const val MAX = 100
        const val OPAQUE = 255
        const val UNDER_EVERYTHING = 1.0e7 // ATAK draws the highest z first
        const val GROW = 3.0
        const val MIN_SPAN = 0.01 // degrees
        const val MAX_SPAN = 25.0 // the widest view with a veil, whose square then reaches 75° each way
        const val LATITUDE = 85.0
        const val METRES_PER_DEGREE = 111_320.0
        const val MIN_COS = 0.1 // near the poles a degree east is tiny
        const val EDGE_STEPS = 8
        const val TILT_STEP = 2.0 // degrees
        const val FULL_TURN = 360.0
        const val HALF_TURN = 180.0
    }
}
