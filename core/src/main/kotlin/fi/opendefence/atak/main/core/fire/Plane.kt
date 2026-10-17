package fi.opendefence.atak.main.core.fire

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** A point on a [Plane], in metres east ([x]) and north ([y]) of its origin. */
data class Xy(
    val x: Double,
    val y: Double,
) {
    /** The point [distance] metres away on [bearing], degrees clockwise from north. */
    fun toward(
        bearing: Double,
        distance: Double,
    ): Xy {
        val r = Math.toRadians(bearing)
        return Xy(x + distance * sin(r), y + distance * cos(r))
    }

    fun distanceTo(other: Xy): Double = hypot(other.x - x, other.y - y)

    /** Degrees clockwise from north, 0 to 360. */
    fun bearingTo(other: Xy): Double = normal(Math.toDegrees(atan2(other.x - x, other.y - y)))
}

/**
 * A flat map around ([lat0], [lon0]), where a firing area is worked out. Within a few kilometres it is off by well under
 * a metre, finer than any elevation data. It wraps round the antimeridian.
 */
class Plane(
    private val lat0: Double,
    private val lon0: Double,
) {
    private val east = METRES_PER_DEGREE * cos(Math.toRadians(lat0))

    fun xy(
        lat: Double,
        lon: Double,
    ): Xy = Xy((normal(lon - lon0 + HALF_TURN) - HALF_TURN) * east, (lat - lat0) * METRES_PER_DEGREE)

    fun lat(p: Xy): Double = lat0 + p.y / METRES_PER_DEGREE

    fun lon(p: Xy): Double = normal(lon0 + p.x / east + HALF_TURN) - HALF_TURN

    private companion object {
        const val METRES_PER_DEGREE = 111_320.0
        const val HALF_TURN = 180.0
    }
}

/** [degrees] as 0 to 360. */
fun normal(degrees: Double): Double = ((degrees % FULL) + FULL) % FULL

/** How far clockwise [to] is from [from], 0 to 360. */
fun clockwise(
    from: Double,
    to: Double,
): Double = normal(to - from)

private const val FULL = 360.0
