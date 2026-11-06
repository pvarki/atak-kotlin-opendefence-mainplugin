package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.fire.Plane
import kotlin.math.hypot

/**
 * A valid [shape] and the box that holds its corners, kept once: enough to tell, without walking the segments of two
 * shapes against each other, that they are too far apart to matter. [gap] projects both shapes on a flat map around the
 * first one's first corner, and the box is measured on that same map, so the shape that [mayReach] refuses is farther
 * than the limit by [gap] too. Ask it of the shape that would be [gap]'s first.
 */
internal class Boxed(
    val shape: Shape,
) {
    private val minLat = shape.points.minOf { it.lat }
    private val maxLat = shape.points.maxOf { it.lat }
    private val minLon = shape.points.minOf { it.lon }
    private val maxLon = shape.points.maxOf { it.lon }

    // A box half the world wide or more does not say which way round it lies: it holds every longitude.
    private val wide = maxLon - minLon >= HALF_TURN

    // Metres in a degree of longitude (x) and of latitude (y) on the flat map around the first corner.
    private val metresPerDegree = shape.points[0].let { Plane(it.lat, it.lon).xy(it.lat + 1.0, it.lon + 1.0) }

    /**
     * Whether [other] can lie within [limit] metres of this shape: false only when the two boxes are farther apart than
     * that, by a hair more than [gap] could differ from the flat map (it measures two points on the sphere).
     */
    fun mayReach(
        other: Boxed,
        limit: Double,
    ): Boolean {
        val lat = maxOf(0.0, maxOf(minLat, other.minLat) - minOf(maxLat, other.maxLat))
        val lon = if (wide || other.wide) 0.0 else lonSeparation(other)
        return hypot(lat * metresPerDegree.y, lon * metresPerDegree.x) * SLACK <= limit
    }

    // Degrees between the two boxes' longitudes, the shorter way round the world; 0 where they overlap.
    private fun lonSeparation(other: Boxed): Double {
        val direct = maxOf(minLon, other.minLon) - minOf(maxLon, other.maxLon)
        if (direct <= 0.0) return 0.0
        val around = FULL_TURN - (maxOf(maxLon, other.maxLon) - minOf(minLon, other.minLon))
        return minOf(direct, maxOf(around, 0.0))
    }

    private companion object {
        const val HALF_TURN = 180.0
        const val FULL_TURN = 360.0
        const val SLACK = 0.99
    }
}

/** How far apart two valid shapes are, for [UnitArea]: [gap], or a test's own that counts the shapes measured. */
internal interface Gaps {
    fun between(
        a: Shape,
        b: Shape,
    ): Double
}

internal object ExactGaps : Gaps {
    override fun between(
        a: Shape,
        b: Shape,
    ): Double = gap(a, b)
}
