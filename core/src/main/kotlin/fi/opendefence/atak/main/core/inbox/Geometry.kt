package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.fire.Plane
import fi.opendefence.atak.main.core.fire.Xy
import fi.opendefence.atak.main.core.relevance.bearingDegrees
import fi.opendefence.atak.main.core.relevance.distanceMeters

/** A WGS 84 position in decimal degrees. */
data class Point(
    val lat: Double,
    val lon: Double,
) {
    /** Within the WGS 84 ranges; NaN and the infinities are not. */
    val valid: Boolean get() = lat in -90.0..90.0 && lon in -180.0..180.0
}

/** A map item's geometry: a point, a line through [points], or an area when [closed]. */
data class Shape(
    val points: List<Point>,
    val closed: Boolean = false,
) {
    /** One to [MAX_POINTS] points, each valid. */
    val valid: Boolean get() = points.size in 1..MAX_POINTS && points.all { it.valid }

    // An area needs three corners; with fewer it is a line.
    internal val area: Boolean get() = closed && points.size >= 3

    companion object {
        /** More than this is skipped and counted: no real mark needs it, and every distance walks every segment. */
        const val MAX_POINTS = 500
    }
}

/** My position, and [at], when it was fixed: elapsedRealtime, monotonic milliseconds. */
data class Fix(
    val lat: Double,
    val lon: Double,
    val at: Long,
    /** Not from GPS: set by hand, or the last point kept since GPS was lost. ATAK marks both alike. */
    val noGps: Boolean = false,
) {
    val point: Point get() = Point(lat, lon)

    /** Older than [OLD_MS] at [now], elapsedRealtime: the sheet says so, and distances still show. */
    fun isOld(now: Long): Boolean = now - at > OLD_MS

    companion object {
        const val OLD_MS = 2 * 60_000L
    }
}

/**
 * Metres between two valid shapes: 0 where they touch or one holds the other. Two points are measured on the sphere;
 * a line or an area on a flat [Plane] around [a]'s first point, well within a metre at the bands' reach.
 */
internal fun gap(
    a: Shape,
    b: Shape,
): Double {
    if (a.points.size == 1 && b.points.size == 1) {
        return distanceMeters(a.points[0].lat, a.points[0].lon, b.points[0].lat, b.points[0].lon)
    }
    val plane = Plane(a.points[0].lat, a.points[0].lon)
    val pa = a.points.map { plane.xy(it.lat, it.lon) }
    val pb = b.points.map { plane.xy(it.lat, it.lon) }
    if ((a.area && pb.any { inside(it, pa) }) || (b.area && pa.any { inside(it, pb) })) return 0.0
    val sb = segments(pb, b.area)
    return segments(pa, a.area).minOf { s -> sb.minOf { t -> s.gap(t) } }
}

/** Degrees true from [from] to the nearest point of the valid [shape], or null when [from] is on or inside it. */
internal fun bearing(
    from: Point,
    shape: Shape,
): Int? {
    if (shape.points.size == 1) {
        val to = shape.points[0]
        return if (to == from) null else bearingDegrees(from.lat, from.lon, to.lat, to.lon)
    }
    val plane = Plane(from.lat, from.lon)
    val me = Xy(0.0, 0.0)
    val xy = shape.points.map { plane.xy(it.lat, it.lon) }
    if (shape.area && inside(me, xy)) return null
    val nearest = segments(xy, shape.area).map { it.nearest(me) }.minBy { it.distanceTo(me) }
    if (nearest.distanceTo(me) < ON_LINE_M) return null
    return bearingDegrees(from.lat, from.lon, plane.lat(nearest), plane.lon(nearest))
}

private const val ON_LINE_M = 0.5

private class Segment(
    val a: Xy,
    val b: Xy,
) {
    fun nearest(p: Xy): Xy {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val length = dx * dx + dy * dy
        if (length == 0.0) return a
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / length).coerceIn(0.0, 1.0)
        return Xy(a.x + t * dx, a.y + t * dy)
    }

    fun distanceTo(p: Xy): Double = nearest(p).distanceTo(p)

    fun gap(other: Segment): Double =
        if (crosses(other)) {
            0.0
        } else {
            minOf(other.distanceTo(a), other.distanceTo(b), distanceTo(other.a), distanceTo(other.b))
        }

    // A proper crossing; touching and overlapping ends are found by the point distances, as 0.
    private fun crosses(other: Segment): Boolean =
        side(a, b, other.a) * side(a, b, other.b) < 0 && side(other.a, other.b, a) * side(other.a, other.b, b) < 0
}

// Which side of the line a→b [p] lies on: the sign of the cross product.
private fun side(
    a: Xy,
    b: Xy,
    p: Xy,
): Double = (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x)

private fun segments(
    points: List<Xy>,
    closed: Boolean,
): List<Segment> =
    when {
        points.size == 1 -> listOf(Segment(points[0], points[0]))
        closed -> points.indices.map { Segment(points[it], points[(it + 1) % points.size]) }
        else -> points.zipWithNext { a, b -> Segment(a, b) }
    }

// Even-odd ray casting.
private fun inside(
    p: Xy,
    ring: List<Xy>,
): Boolean {
    var inside = false
    var j = ring.lastIndex
    for (i in ring.indices) {
        val a = ring[i]
        val b = ring[j]
        if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) inside = !inside
        j = i
    }
    return inside
}
