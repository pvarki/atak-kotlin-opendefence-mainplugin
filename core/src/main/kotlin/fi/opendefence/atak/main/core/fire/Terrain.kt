package fi.opendefence.atak.main.core.fire

import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A square grid of [columns] × [rows] cells of [cell] metres, row-major from the south-west, cell (0, 0) centred on [origin]. */
data class Grid(
    val origin: Xy,
    val cell: Double,
    val columns: Int,
    val rows: Int,
) {
    val size: Int get() = columns * rows

    fun centre(index: Int): Xy = Xy(origin.x + (index % columns) * cell, origin.y + (index / columns) * cell)

    /** The cell [p] falls in, or -1 off the grid. */
    fun indexOf(p: Xy): Int {
        val c = floor((p.x - origin.x) / cell + HALF).toInt()
        val r = floor((p.y - origin.y) / cell + HALF).toInt()
        return if (c in 0 until columns && r in 0 until rows) r * columns + c else -1
    }

    /** A corner in cell units, as [patches] gives them, in metres: corner (0, 0) is cell (0, 0)'s south-west corner. */
    fun at(corner: Xy): Xy = Xy(origin.x + (corner.x - HALF) * cell, origin.y + (corner.y - HALF) * cell)

    companion object {
        /**
         * The grid ODMain works [area] out on, whatever its limits: its line's extent and its reach all round, cells no
         * finer than [MIN_CELL] and at most [MAX_SIDE] a side.
         */
        fun around(area: FiringArea): Grid {
            val points = area.from
            val west = points.minOf { it.x } - area.reach
            val south = points.minOf { it.y } - area.reach
            val width = points.maxOf { it.x } + area.reach - west
            val height = points.maxOf { it.y } + area.reach - south
            val cell = max(MIN_CELL, max(width, height) / MAX_SIDE)
            return Grid(Xy(west, south), cell, ceil(width / cell).toInt() + 1, ceil(height / cell).toInt() + 1)
        }

        const val MIN_CELL = 10.0 // metres
        const val MAX_SIDE = 200
    }
}

/** Ground heights in metres on a [grid], one per cell; NaN where there is no elevation data. */
class Terrain(
    val grid: Grid,
    private val heights: DoubleArray,
) {
    init {
        require(heights.size == grid.size) { "one height per cell" }
    }

    /**
     * The height at [p] from those of the four cells around it with data, level across the edge cells' outer half; NaN
     * off the grid or in a cell without data.
     */
    fun height(p: Xy): Double {
        val own = grid.indexOf(p)
        if (own < 0 || heights[own].isNaN()) return Double.NaN
        val fx = ((p.x - grid.origin.x) / grid.cell).coerceIn(0.0, grid.columns - 1.0)
        val fy = ((p.y - grid.origin.y) / grid.cell).coerceIn(0.0, grid.rows - 1.0)
        val c = min(fx.toInt(), max(grid.columns - 2, 0))
        val r = min(fy.toInt(), max(grid.rows - 2, 0))
        val tx = fx - c
        val ty = fy - r
        val c1 = min(c + 1, grid.columns - 1)
        val r1 = min(r + 1, grid.rows - 1)
        // p's own cell is one of the four and weighs at least a quarter, so the weights never sum to nothing.
        val sw = weight(c, r, (1 - tx) * (1 - ty))
        val se = weight(c1, r, tx * (1 - ty))
        val nw = weight(c, r1, (1 - tx) * ty)
        val ne = weight(c1, r1, tx * ty)
        val sum = share(c, r, sw) + share(c1, r, se) + share(c, r1, nw) + share(c1, r1, ne)
        return sum / (sw + se + nw + ne)
    }

    private fun at(
        c: Int,
        r: Int,
    ) = heights[r * grid.columns + c]

    // A cell's weight [w] in a blend, or none without data.
    private fun weight(
        c: Int,
        r: Int,
        w: Double,
    ) = if (at(c, r).isNaN()) 0.0 else w

    private fun share(
        c: Int,
        r: Int,
        w: Double,
    ) = if (w == 0.0) 0.0 else at(c, r) * w
}

/**
 * Which cells of [terrain] can be seen from [eye] metres above the ground at any of [from]: their ground is not hidden by
 * the terrain in between, with the Earth's curve and refraction allowed for. Row-major, like the grid. Rays fan out
 * from each point finely enough to touch every cell; a cell without data is not seen, and hides nothing beyond it.
 */
fun visible(
    terrain: Terrain,
    from: List<Xy>,
    eye: Double = EYE,
): BooleanArray {
    val grid = terrain.grid
    val seen = BooleanArray(grid.size)
    val step = grid.cell / 2
    val sw = grid.at(Xy(0.0, 0.0))
    val ne = grid.at(Xy(grid.columns.toDouble(), grid.rows.toDouble()))
    val corners = listOf(sw, ne, Xy(sw.x, ne.y), Xy(ne.x, sw.y))
    for (o in from) {
        val ground = terrain.height(o)
        if (ground.isNaN()) continue
        val h0 = ground + eye
        grid.indexOf(o).takeIf { it >= 0 }?.let { seen[it] = true }
        val reach = corners.maxOf { o.distanceTo(it) }
        val rays = ceil(2 * Math.PI * reach / step).toInt().coerceAtLeast(MIN_RAYS)
        for (k in 0 until rays) {
            val a = 2 * Math.PI * k / rays
            val dx = sin(a)
            val dy = cos(a)
            var steepest = Double.NEGATIVE_INFINITY
            var d = step
            while (d <= reach) {
                val p = Xy(o.x + dx * d, o.y + dy * d)
                val h = terrain.height(p)
                if (h.isNaN()) {
                    if (grid.indexOf(p) < 0) break
                } else { // a height means a cell under it
                    val slope = (h - d * d * CURVE - h0) / d
                    if (slope >= steepest) seen[grid.indexOf(p)] = true
                    if (slope > steepest) steepest = slope
                }
                d += step
            }
        }
    }
    return seen
}

/** Where along [line] to look from: its ends and evenly between, at most [LOOKOUTS] points and about a [spacing] apart. */
fun lookouts(
    line: List<Xy>,
    spacing: Double,
): List<Xy> {
    if (line.size < 2) return line
    val length = line.zipWithNext { a, b -> a.distanceTo(b) }.sum()
    val count = (ceil(length / spacing).toInt() + 1).coerceIn(2, LOOKOUTS)
    return (0 until count).map { i -> pointAlong(line, i.toDouble() / (count - 1)) }
}

/** Metres above the ground: someone in a fighting position, looking over its parapet. */
const val EYE = 2.0

private const val HALF = 0.5
private const val MIN_RAYS = 64
private const val LOOKOUTS = 9

// A drop of d² / 2R for the Earth's curve, of which refraction gives back about a seventh.
private const val EARTH_RADIUS = 6_371_000.0
private const val REFRACTION = 0.13
private const val CURVE = (1 - REFRACTION) / (2 * EARTH_RADIUS)
