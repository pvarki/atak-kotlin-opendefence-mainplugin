package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.fire.Plane
import fi.opendefence.atak.main.core.fire.Xy
import fi.opendefence.atak.main.core.fire.normal
import kotlin.math.abs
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
 * nearest point, 0 on or inside it, then the [compass] point to it, none on or inside it. Both are null without a fix.
 */
data class Whereabouts(
    val centre: Point,
    val metres: Double?,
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
            val from = me?.takeIf { it.valid } ?: return Whereabouts(centre, null, null)
            val bearing = bearing(from, shape)
            return Whereabouts(centre, gap(Shape(listOf(from)), shape), bearing?.let(Compass::of))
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
 * room around it, the shape [ROOM] of that each way, and at least [MIN_SPAN_M] across each way (a plugin's popup at a
 * point, [markOpen], [RING_SPAN_M] round the point's error circle), so a point is zoomed in on with its surroundings and
 * a large area is shown whole; in the part of the map clear of the card that shows it largest, the middle of that
 * part. A point drawn as a marker that this would leave within a margin of that part's edge is kept the margin inside,
 * zoomed out only as far as that takes, so the marker shows whole; a line's or an area's outline is left to [ROOM]. An
 * alert's item keeps me in view where I am within [NEAR_M] of it.
 */
object MapFit {
    /** The least the view spans each way: a point's surroundings, a few hundred metres on each side. */
    const val MIN_SPAN_M = 600.0

    /** The least the view spans each way round a point's error circle ([markOpen]): the circle stays whole and readable. */
    const val RING_SPAN_M = 150.0

    /** How much of the view the shape takes each way. */
    const val ROOM = 0.85

    /** How near an alert's item I am kept in view with it. */
    const val NEAR_M = 5_000.0

    private const val MAX_LAT = 90.0

    /**
     * The camera that shows the valid [points] in the part of [open], the map clear of ATAK's toolbar, that the [card],
     * if any, leaves above, beside or below it, whichever shows them largest, each of [marks], those of them drawn as
     * markers, at least [clear] px inside it; for a map turned [rotation] degrees, the bearing the screen's top faces,
     * with its [focus], the pixel the camera's centre is at. The view spans at least [span] metres each way, and a part
     * of the map under [least] px either way is no room. None when no point is valid.
     */
    fun camera(
        points: List<Point>,
        open: MapArea,
        card: MapArea?,
        focus: Px,
        rotation: Double,
        clear: Float = 0f,
        marks: List<Point> = emptyList(),
        span: Double = MIN_SPAN_M,
        least: Float = 0f,
    ): MapCamera? {
        val valid = points.filter { it.valid }
        if (valid.isEmpty() || open.width <= 0f || open.height <= 0f) return null
        val plane = Plane(valid[0].lat, valid[0].lon)
        val turn = Math.toRadians(rotation)
        val cos = cos(turn)
        val sin = sin(turn)
        // A point as the screen holds it: metres right of and up from the first.
        val shown = { p: Point -> plane.xy(p.lat, p.lon).let { Xy(it.x * cos - it.y * sin, it.x * sin + it.y * cos) } }
        val bounds = Bounds.of(valid.map(shown))
        val wide = maxOf(bounds.width / ROOM, span)
        val high = maxOf(bounds.height / ROOM, span)
        // Each marker's metres right of and up from the shape's middle, which goes to the room's middle.
        val offsets = marks.filter { it.valid }.map(shown).map { Xy(it.x - bounds.middle.x, it.y - bounds.middle.y) }
        val (room, gsd) =
            rooms(open, card, least).mapNotNull { r -> gsd(r, wide, high, offsets, clear)?.let { r to it } }.minByOrNull { it.second }
                ?: (open to maxOf(wide / open.width, high / open.height))
        // The shape's middle at the room's middle: the camera's centre as far from it as the focus is from there.
        val x = bounds.middle.x + (focus.x - (room.left + room.right) / 2) * gsd
        val y = bounds.middle.y - (focus.y - (room.top + room.bottom) / 2) * gsd
        val ground = Xy(x * cos + y * sin, -x * sin + y * cos)
        return MapCamera(Point(plane.lat(ground).coerceIn(-MAX_LAT, MAX_LAT), plane.lon(ground)), gsd)
    }

    /**
     * The points [radiusM] metres from [point], on a plane about it, that lie up, right, down and left of it on a screen
     * whose top faces the bearing [rotation] degrees (N, E, S and W when that is 0): the extent of its error circle on
     * that screen, for a fit that keeps the whole circle in view. On a map turned from north, the four compass points
     * would span less than the circle, 0.71 of it at 45 degrees.
     */
    fun ring(
        point: Point,
        radiusM: Double,
        rotation: Double = 0.0,
    ): List<Point> {
        val plane = Plane(point.lat, point.lon)
        val turn = Math.toRadians(rotation)
        val cos = cos(turn)
        val sin = sin(turn)
        // A screen offset is, on the ground, the same offset turned back by the rotation ([camera]'s `ground`).
        return listOf(Xy(0.0, radiusM), Xy(radiusM, 0.0), Xy(0.0, -radiusM), Xy(-radiusM, 0.0))
            .map { Xy(it.x * cos + it.y * sin, -it.x * sin + it.y * cos) }
            .map { Point(plane.lat(it).coerceIn(-MAX_LAT, MAX_LAT), plane.lon(it)) }
    }

    /**
     * The camera for a popup a plugin opens at [point], with the [card] over the map: the point, and the circle of its
     * error radius [ce] metres where it has one, in the part of [open] that shows them largest ([camera]), the point at
     * that part's middle. The view spans at least [RING_SPAN_M] round the circle, so a small one is shown whole and
     * readable; without [ce] it spans [MIN_SPAN_M] round the point. Any room the card leaves is used, however short, if
     * it is [least] px either way: the point is at its middle, so no margin is kept, and a sliver of map is no place to
     * zoom out to. None where the card leaves no such room, as a wide popup on a phone's side: the map is left as it is,
     * not moved to a point the card covers.
     */
    fun markOpen(
        point: Point,
        ce: Int?,
        open: MapArea,
        card: MapArea?,
        focus: Px,
        rotation: Double,
        least: Float = 0f,
    ): MapCamera? {
        if (rooms(open, card, least).isEmpty()) return null
        if (ce == null) return camera(listOf(point), open, card, focus, rotation, span = MIN_SPAN_M, least = least)
        val circle = ring(point, ce.coerceAtLeast(0).toDouble(), rotation)
        return camera(circle, open, card, focus, rotation, span = RING_SPAN_M, least = least)
    }

    /** An alert's item's [points], and [me] too where I am within [NEAR_M] of them. */
    fun withMe(
        points: List<Point>,
        me: Point?,
    ): List<Point> = near(points, me)?.let { points + it } ?: points

    /**
     * Which points of a fly to an item's [points], with [me] where [withMe] keeps me in view, are drawn as markers, for
     * [camera]'s margin: a lone point, and me; never a line's or an area's outline.
     */
    fun marks(
        points: List<Point>,
        me: Point?,
    ): List<Point> = points.filter { it.valid }.takeIf { it.size == 1 }.orEmpty() + listOfNotNull(near(points, me))

    // [me] where I am within [NEAR_M] of the valid [points]; none without a valid fix.
    private fun near(
        points: List<Point>,
        me: Point?,
    ): Point? {
        val from = me?.takeIf { it.valid } ?: return null
        val shape = Shape(points.filter { it.valid })
        return from.takeIf { shape.valid && gap(Shape(listOf(from)), shape) <= NEAR_M }
    }

    // The metres a pixel that shows [wide] by [high] metres in [room], zoomed out only as far as each marker at
    // [offsets] from its middle needs to stay [clear] px inside it; none where a marker cannot.
    private fun gsd(
        room: MapArea,
        wide: Double,
        high: Double,
        offsets: List<Xy>,
        clear: Float,
    ): Double? {
        val fit = maxOf(wide / room.width, high / room.height)
        if (offsets.isEmpty()) return fit
        val across = room.width / 2.0 - clear
        val down = room.height / 2.0 - clear
        if (across <= 0.0 || down <= 0.0) return null
        return maxOf(fit, offsets.maxOf { maxOf(abs(it.x) / across, abs(it.y) / down) })
    }

    // The parts of [open] that [card] leaves above, right of, left of and below it, in that order, at least [least] px
    // either way; [open] whole where the card is not on it.
    private fun rooms(
        open: MapArea,
        card: MapArea?,
        least: Float = 0f,
    ): List<MapArea> {
        val parts =
            if (card == null || card.left >= open.right || card.right <= open.left || card.top >= open.bottom || card.bottom <= open.top) {
                listOf(open)
            } else {
                listOf(
                    MapArea(open.left, open.top, open.right, card.top),
                    MapArea(card.right, open.top, open.right, open.bottom),
                    MapArea(open.left, open.top, card.left, open.bottom),
                    MapArea(open.left, card.bottom, open.right, open.bottom),
                )
            }
        return parts.filter { it.width > 0f && it.height > 0f && it.width >= least && it.height >= least }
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
