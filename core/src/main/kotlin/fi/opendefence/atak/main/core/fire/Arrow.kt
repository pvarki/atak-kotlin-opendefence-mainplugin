package fi.opendefence.atak.main.core.fire

import kotlin.math.hypot

/**
 * [line] as an arrow, one open line: along it to its end, then out to each barb and back, so the head points the way it
 * was drawn. The head is a fifth of the line's length, within sensible limits.
 */
fun arrow(line: List<Xy>): List<Xy> {
    require(line.size >= 2) { "an arrow is a line" }
    val tip = line.last()
    val from = tipBearing(line)
    val head = (length(line) * HEAD).coerceIn(MIN_HEAD, MAX_HEAD)
    return line + tip.toward(from + BACK - BARB, head) + tip + tip.toward(from + BACK + BARB, head)
}

/**
 * [line], drawn from its tail to its tip, as ATAK's axis of advance takes its points: the tip first, the tail last,
 * then one point beside the tip that sets the arrow's width.
 */
fun axis(line: List<Xy>): List<Xy> {
    require(line.size >= 2) { "an axis is a line" }
    val tip = line.last()
    val heading = tipBearing(line)
    val width = (length(line) * WIDTH).coerceIn(MIN_WIDTH, MAX_WIDTH)
    return line.reversed() + tip.toward(heading + SIDE, width / 2)
}

/**
 * [line] as ATAK's support by fire takes it: the position from its left end to its right end as it faces [facing],
 * and an arrow from each end, ahead; the tips first, left then right, then the right end and the left end.
 */
fun supportByFire(
    line: List<Xy>,
    facing: Double,
): List<Xy> {
    require(line.size >= 2) { "a support by fire is a line" }
    val ordered = FiringArea.leftToRight(line, facing)
    val left = ordered.first()
    val right = ordered.last()
    val reach = (left.distanceTo(right) * REACH).coerceIn(MIN_REACH, MAX_REACH)
    return listOf(left.toward(facing, reach), right.toward(facing, reach), right, left)
}

private fun length(line: List<Xy>) = line.zipWithNext { a, b -> hypot(b.x - a.x, b.y - a.y) }.sum()

// The way [line] runs into its tip, from its last corner not doubled onto it, as tapping the end twice leaves one.
private fun tipBearing(line: List<Xy>): Double {
    val tip = line.last()
    val near = length(line) * DOUBLED
    var i = line.lastIndex - 1
    while (i > 0 && line[i].distanceTo(tip) <= near) i--
    return line[i].bearingTo(tip)
}

private const val DOUBLED = 0.02 // of the line's length: a corner nearer its tip is the tip again
private const val BACK = 180.0
private const val BARB = 25.0 // degrees each side of the shaft
private const val SIDE = 90.0 // square to the way it points: beside the tip
private const val HEAD = 0.2
private const val MIN_HEAD = 15.0 // metres
private const val MAX_HEAD = 150.0
private const val WIDTH = 0.15
private const val MIN_WIDTH = 30.0
private const val MAX_WIDTH = 300.0
private const val REACH = 0.6 // a support by fire's arrows, as a share of its width
private const val MIN_REACH = 50.0
private const val MAX_REACH = 500.0
