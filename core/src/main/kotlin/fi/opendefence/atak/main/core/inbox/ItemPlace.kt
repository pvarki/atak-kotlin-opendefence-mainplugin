package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.fire.Plane
import fi.opendefence.atak.main.core.fire.Xy
import fi.opendefence.atak.main.core.fire.normal
import kotlin.math.cos
import kotlin.math.sin

/** One of the eight points of the compass, clockwise from north. `:app` names it in the user's language. */
enum class Compass {
    N,
    NE,
    E,
    SE,
    S,
    SW,
    W,
    NW,
    ;

    companion object {
        private const val POINT = 45.0

        /** The point nearest to [bearing], degrees true: 22 is N, 23 NE. */
        fun of(bearing: Int): Compass = entries[((normal(bearing.toDouble()) + POINT / 2) / POINT).toInt() % entries.size]
    }
}

/**
 * Where an item is, as its details say it: [centre], the middle of its shape, for its MGRS; and from me, [metres] to its
 * nearest point, 0 on or inside it, then [bearing] degrees true and the [compass] point to it, none on or inside it. All
 * three are null without a fix.
 */
data class Whereabouts(
    val centre: Point,
    val metres: Double?,
    val bearing: Int?,
    val compass: Compass?,
) {
    companion object {
        /** Where [shape] is from [me]; null for a shape that is not valid. */
        fun of(
            shape: Shape,
            me: Point?,
        ): Whereabouts? {
            if (!shape.valid) return null
            val centre = centre(shape)
            val from = me?.takeIf { it.valid } ?: return Whereabouts(centre, null, null, null)
            val bearing = bearing(from, shape)
            return Whereabouts(centre, gap(Shape(listOf(from)), shape), bearing, bearing?.let(Compass::of))
        }

        /** The middle of the valid [shape]'s bounds, on a plane about its first point, so it holds across the antimeridian. */
        fun centre(shape: Shape): Point {
            if (shape.points.size == 1) return shape.points[0]
            val plane = Plane(shape.points[0].lat, shape.points[0].lon)
            return Bounds.of(shape.points.map { plane.xy(it.lat, it.lon) }).middle.let { Point(plane.lat(it), plane.lon(it)) }
        }
    }
}

/** A rectangle on the map, in pixels from the map view's top-left corner. */
data class MapArea(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/** Where the map's camera goes: [centre] at the map's focus, [gsd] metres a pixel. */
data class MapCamera(
    val centre: Point,
    val gsd: Double,
)

/**
 * Where the map flies so an item fills a sensible part of what the card leaves of it: its whole shape with a little
 * room around it, the shape [ROOM] of that each way, and at least [MIN_SPAN_M] across each way, so a point is zoomed in
 * on with its surroundings and a large area is shown whole; in the part of the map clear of the card that shows it
 * largest, the middle of that part. An alert's item keeps me in view where I am within [NEAR_M] of it.
 */
object MapFit {
    /** The least the view spans each way: a point's surroundings, a few hundred metres on each side. */
    const val MIN_SPAN_M = 600.0

    /** How much of the view the shape takes each way. */
    const val ROOM = 0.85

    /** How near an alert's item I am kept in view with it. */
    const val NEAR_M = 5_000.0

    private const val MAX_LAT = 90.0

    /**
     * The camera that shows the valid [points] in the part of [open], the map clear of ATAK's toolbar, that the [card], if
     * any, leaves above, beside or below it, whichever shows them largest; for a map turned [rotation] degrees, the
     * bearing the screen's top faces, with its [focus], the pixel the camera's centre is at. None when no point is valid.
     */
    fun camera(
        points: List<Point>,
        open: MapArea,
        card: MapArea?,
        focus: Px,
        rotation: Double,
    ): MapCamera? {
        val valid = points.filter { it.valid }
        if (valid.isEmpty() || open.width <= 0f || open.height <= 0f) return null
        val plane = Plane(valid[0].lat, valid[0].lon)
        val turn = Math.toRadians(rotation)
        val cos = cos(turn)
        val sin = sin(turn)
        // Each point as the screen holds it: metres right of and up from the first.
        val shown = valid.map { plane.xy(it.lat, it.lon) }.map { Xy(it.x * cos - it.y * sin, it.x * sin + it.y * cos) }
        val bounds = Bounds.of(shown)
        val wide = maxOf(bounds.width / ROOM, MIN_SPAN_M)
        val high = maxOf(bounds.height / ROOM, MIN_SPAN_M)
        val room = rooms(open, card).maxByOrNull { minOf(it.width / wide, it.height / high) } ?: open
        val gsd = maxOf(wide / room.width, high / room.height)
        // The shape's middle at the room's middle: the camera's centre as far from it as the focus is from there.
        val x = bounds.middle.x + (focus.x - (room.left + room.right) / 2) * gsd
        val y = bounds.middle.y - (focus.y - (room.top + room.bottom) / 2) * gsd
        val ground = Xy(x * cos + y * sin, -x * sin + y * cos)
        return MapCamera(Point(plane.lat(ground).coerceIn(-MAX_LAT, MAX_LAT), plane.lon(ground)), gsd)
    }

    /** An alert's item's [points], and [me] too where I am within [NEAR_M] of them. */
    fun withMe(
        points: List<Point>,
        me: Point?,
    ): List<Point> {
        val from = me?.takeIf { it.valid } ?: return points
        val shape = Shape(points.filter { it.valid })
        if (!shape.valid || gap(Shape(listOf(from)), shape) > NEAR_M) return points
        return points + from
    }

    // The parts of [open] that [card] leaves above, right of, left of and below it, in that order; [open] whole where the
    // card is not on it.
    private fun rooms(
        open: MapArea,
        card: MapArea?,
    ): List<MapArea> {
        if (card == null || card.left >= open.right || card.right <= open.left || card.top >= open.bottom || card.bottom <= open.top) {
            return listOf(open)
        }
        return listOf(
            MapArea(open.left, open.top, open.right, card.top),
            MapArea(card.right, open.top, open.right, open.bottom),
            MapArea(open.left, open.top, card.left, open.bottom),
            MapArea(open.left, card.bottom, open.right, open.bottom),
        ).filter { it.width > 0f && it.height > 0f }
    }
}

// The bounds of points on a plane, in metres.
internal class Bounds private constructor(
    private val west: Double,
    private val south: Double,
    private val east: Double,
    private val north: Double,
) {
    val width: Double get() = east - west
    val height: Double get() = north - south
    val middle: Xy get() = Xy((west + east) / 2, (south + north) / 2)

    companion object {
        fun of(points: List<Xy>): Bounds =
            Bounds(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })
    }
}
