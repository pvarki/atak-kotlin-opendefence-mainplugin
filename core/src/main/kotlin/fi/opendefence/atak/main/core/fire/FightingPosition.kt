package fi.opendefence.atak.main.core.fire

import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * A fighting position (asema) as ODMain draws it, since ATAK cannot draw APP-6D's Fighting Position: the [line] with
 * teeth on the side it fires to, and at each end a short stroke along the [area]'s limit, so the map shows where its
 * fire goes. One open line, from the tip of the left stroke to the tip of the right one. [line] runs left to right.
 */
fun fightingPosition(
    line: List<Xy>,
    area: FiringArea,
): List<Xy> {
    require(line.size >= 2) { "a fighting position is a line" }
    val distances = line.zipWithNext { a, b -> a.distanceTo(b) }.runningFold(0.0) { sum, d -> sum + d }
    val length = distances.last()
    val spacing = (length / TEETH).coerceIn(MIN_SPACING, MAX_SPACING)
    val count = (length / spacing).roundToInt().coerceIn(1, MAX_TEETH)
    val step = length / count
    val width = step * TOOTH_WIDTH
    val stroke = (length * END_STROKE).coerceIn(MIN_END, MAX_END)

    val path = mutableListOf(line.first().toward(area.left, stroke), line.first())
    var vertex = 1
    for (i in 0 until count) {
        val centre = (i + HALF) * step
        val start = centre - width / 2
        val end = centre + width / 2
        while (vertex < line.lastIndex && distances[vertex] < start) path.add(line[vertex++])
        while (vertex < line.lastIndex && distances[vertex] <= end) vertex++ // inside the tooth: its sides replace it
        val (at, side) = pointAt(line, distances, centre)
        path.add(pointAt(line, distances, start).first)
        path.add(Xy(at.x + side.x * width, at.y + side.y * width))
        path.add(pointAt(line, distances, end).first)
    }
    while (vertex < line.lastIndex) path.add(line[vertex++])
    path.add(line.last())
    path.add(line.last().toward(area.right, stroke))
    return path
}

// The point [distance] along [line], and the unit normal on its left: the side a left-to-right line fires to.
private fun pointAt(
    line: List<Xy>,
    distances: List<Double>,
    distance: Double,
): Pair<Xy, Xy> {
    var i = distances.indexOfFirst { it >= distance }.coerceIn(1, line.lastIndex)
    while (i < line.lastIndex && distances[i] == distances[i - 1]) i++
    val a = line[i - 1]
    val b = line[i]
    val span = distances[i] - distances[i - 1]
    val f = if (span == 0.0) 0.0 else ((distance - distances[i - 1]) / span).coerceIn(0.0, 1.0)
    val length = hypot(b.x - a.x, b.y - a.y).takeIf { it > 0.0 } ?: 1.0
    return Xy(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f) to Xy(-(b.y - a.y) / length, (b.x - a.x) / length)
}

private const val TEETH = 8.0 // about this many along a line, within the spacing limits
private const val MIN_SPACING = 10.0 // metres
private const val MAX_SPACING = 40.0
private const val MAX_TEETH = 64 // beyond, the teeth spread out: a line drawn zoomed out stays a light symbol
private const val TOOTH_WIDTH = 0.5 // of the spacing; a tooth is as tall as it is wide
private const val HALF = 0.5
private const val END_STROKE = 0.3 // of the line's length
private const val MIN_END = 15.0 // metres
private const val MAX_END = 100.0
