package fi.opendefence.atak.main.core.symbol

import kotlin.math.hypot

/** A point drawn on the screen, in pixels. */
data class ScreenPoint(
    val x: Double,
    val y: Double,
)

/**
 * A finger stroke as the few vertices it means (Douglas–Peucker): every point within [tolerance] pixels of the line
 * through the kept ones is dropped. The ends are always kept.
 */
fun simplify(
    stroke: List<ScreenPoint>,
    tolerance: Double,
): List<ScreenPoint> {
    if (stroke.size < 3) return stroke
    val first = stroke.first()
    val last = stroke.last()
    var farthest = 0
    var distance = 0.0
    for (i in 1 until stroke.lastIndex) {
        val d = distanceToSegment(stroke[i], first, last)
        if (d > distance) {
            distance = d
            farthest = i
        }
    }
    if (distance <= tolerance) return listOf(first, last)
    val left = simplify(stroke.subList(0, farthest + 1), tolerance)
    val right = simplify(stroke.subList(farthest, stroke.size), tolerance)
    return left.dropLast(1) + right
}

private fun distanceToSegment(
    p: ScreenPoint,
    a: ScreenPoint,
    b: ScreenPoint,
): Double {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val length = dx * dx + dy * dy
    if (length == 0.0) return hypot(p.x - a.x, p.y - a.y)
    val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / length).coerceIn(0.0, 1.0)
    return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
}
