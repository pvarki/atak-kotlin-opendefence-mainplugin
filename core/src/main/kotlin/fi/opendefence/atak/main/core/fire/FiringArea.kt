// Package fire: direct-fire sectors, the firing areas of positions and the ground they see; no indirect fire.
package fi.opendefence.atak.main.core.fire

import kotlin.math.ceil
import kotlin.math.max

/**
 * A firing area (tulialue): from a firing position, or along a fighting position's line, clockwise from the [left] limit
 * to the [right] limit (bearings, degrees from north), out to [range] metres, or as far as [SIGHT] without one. [from]
 * runs from the left end to the right end; a firing position is one point.
 */
data class FiringArea(
    val from: List<Xy>,
    val left: Double,
    val right: Double,
    val range: Double? = null,
) {
    init {
        require(from.isNotEmpty()) { "a firing area starts somewhere" }
    }

    /** How far it reaches. */
    val reach: Double get() = range ?: SIGHT

    /** The bearing halfway between the limits: the main direction of fire. */
    val facing: Double get() = normal(left + spread / 2)

    /** Degrees from the left limit clockwise to the right one; equal limits are the whole circle. */
    val spread: Double get() = clockwise(left, right).takeIf { it > 0.0 } ?: FULL_CIRCLE

    /**
     * Its edge: out along the left limit, round the far side as a fan whose centre slides from the left end to the right
     * end, and back along the right limit and the line. A firing position's fan is an arc.
     */
    fun outline(): List<Xy> {
        val steps = max(1, ceil(spread / ARC_STEP).toInt())
        val far =
            (0..steps).map { i ->
                val t = i.toDouble() / steps
                pointAlong(from, t).toward(left + spread * t, reach)
            }
        // All round from a point is a circle, without a spoke out to it.
        return if (from.size == 1 && spread == FULL_CIRCLE) far.dropLast(1) else far + from.reversed()
    }

    /** Whether [p] is inside it. */
    fun contains(p: Xy): Boolean = inside(p, outline())

    companion object {
        /** How far a firing area reaches without a range, and how far ODMain looks: metres. */
        const val SIGHT = 2_000.0
        private const val FULL_CIRCLE = 360.0
        private const val ARC_STEP = 5.0 // degrees between the points of the far edge

        /** [line] as a firing area takes it: from its left end to its right end, facing [facing]. */
        fun leftToRight(
            line: List<Xy>,
            facing: Double,
        ): List<Xy> {
            if (line.size < 2) return line
            // Facing north, the left end is the western one: the line runs west to east in the facing frame.
            val ahead = Xy(0.0, 0.0).toward(facing, 1.0)
            val run = Xy(line.last().x - line.first().x, line.last().y - line.first().y)
            val eastward = run.x * ahead.y - run.y * ahead.x // the run's component along facing + 90°
            return if (eastward >= 0) line else line.reversed()
        }
    }
}

/** Whether [p] is inside the closed [ring] (even-odd). */
fun inside(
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

/** The point a fraction [t] of the way along [line], by length. */
fun pointAlong(
    line: List<Xy>,
    t: Double,
): Xy {
    if (line.size == 1) return line.first()
    val lengths = line.zipWithNext { a, b -> a.distanceTo(b) }
    var left = t * lengths.sum()
    lengths.forEachIndexed { i, length ->
        if (left <= length || i == lengths.lastIndex) {
            val f = if (length == 0.0) 0.0 else (left / length).coerceIn(0.0, 1.0)
            val a = line[i]
            val b = line[i + 1]
            return Xy(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)
        }
        left -= length
    }
    return line.last()
}
