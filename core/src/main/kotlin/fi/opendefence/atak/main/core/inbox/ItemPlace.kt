package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.fire.Plane
import fi.opendefence.atak.main.core.fire.Xy
import fi.opendefence.atak.main.core.fire.normal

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

/**
 * The box the map flies to so an item fills a sensible part of it: its whole shape with a little room around it, the
 * shape [ROOM] of the box each way, and at least [MIN_SPAN_M] across each way, so a point is zoomed in on with its
 * surroundings and a large area is shown whole. ATAK's fit leaves a margin of its own around the box: a point's box
 * shows about 1.3 km across a phone upright.
 */
object MapFit {
    /** The least the box spans each way: a point's surroundings, a few hundred metres on each side. */
    const val MIN_SPAN_M = 600.0

    /** How much of the box the shape takes each way. */
    const val ROOM = 0.85

    private const val MAX_LAT = 90.0

    /** The box's south-west and north-east corners about the valid [points]; none when none is valid. */
    fun box(points: List<Point>): List<Point> {
        val valid = points.filter { it.valid }
        if (valid.isEmpty()) return emptyList()
        val plane = Plane(valid[0].lat, valid[0].lon)
        val bounds = Bounds.of(valid.map { plane.xy(it.lat, it.lon) })
        val halfX = maxOf(bounds.width / ROOM, MIN_SPAN_M) / 2
        val halfY = maxOf(bounds.height / ROOM, MIN_SPAN_M) / 2
        val middle = bounds.middle
        return listOf(Xy(middle.x - halfX, middle.y - halfY), Xy(middle.x + halfX, middle.y + halfY)).map {
            Point(plane.lat(it).coerceIn(-MAX_LAT, MAX_LAT), plane.lon(it))
        }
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
