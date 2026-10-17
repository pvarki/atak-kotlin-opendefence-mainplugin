package fi.opendefence.atak.main.core.inbox

import kotlin.math.abs
import kotlin.math.cos
import kotlin.test.assertTrue

/** Where the tests stand: Helsinki. */
val HOME = Point(60.17, 24.94)

private const val METRES_PER_DEGREE = 111_320.0

/** The point [east] and [north] metres from this one, on the flat map the inbox measures shapes on. */
fun Point.at(
    east: Double = 0.0,
    north: Double = 0.0,
) = Point(lat + north / METRES_PER_DEGREE, lon + east / (METRES_PER_DEGREE * cos(Math.toRadians(lat))))

fun point(
    east: Double = 0.0,
    north: Double = 0.0,
) = Shape(listOf(HOME.at(east, north)))

/** A square area [side] metres wide, its south-west corner [east] and [north] metres from [HOME]. */
fun square(
    east: Double,
    north: Double,
    side: Double,
) = Shape(
    listOf(HOME.at(east, north), HOME.at(east + side, north), HOME.at(east + side, north + side), HOME.at(east, north + side)),
    closed = true,
)

fun assertNear(
    expected: Double,
    actual: Double?,
    tolerance: Double = 2.0,
) = assertTrue(actual != null && abs(expected - actual) <= tolerance, "expected $expected ± $tolerance, was $actual")
