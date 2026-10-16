package fi.opendefence.atak.main.core.fire

/**
 * The patches of true cells in [mask] (a [grid]'s cells, row-major) as closed rings of cell corners, one per patch,
 * anticlockwise. A patch's holes are joined to its edge by a seam of no width, so each ring fills as drawn by a plain
 * polygon fill. Cells touching only at a corner are separate patches. Corners are in cell units: see [Grid.at].
 */
fun patches(
    mask: BooleanArray,
    grid: Grid,
): List<List<Xy>> {
    val edges = edges(mask, grid)
    val rings = trace(edges).map(::straighten)
    val outers = rings.filter { area(it) > 0 }.toMutableList()
    // Earlier holes first: a hole's seam runs west, and may land on an earlier hole that is now part of its patch.
    val holes = rings.filter { area(it) < 0 }.sortedBy { ring -> ring.minOf { it.x } }
    for (hole in holes) join(hole, outers, mask, grid)
    return outers
}

private typealias Corner = Pair<Int, Int>

// Each true cell's sides that face a false cell or the grid's edge, directed with the cell on their left.
private fun edges(
    mask: BooleanArray,
    grid: Grid,
): Map<Corner, List<Corner>> {
    fun on(
        c: Int,
        r: Int,
    ) = c in 0 until grid.columns && r in 0 until grid.rows && mask[r * grid.columns + c]
    val out = HashMap<Corner, MutableList<Corner>>()

    fun add(
        from: Corner,
        to: Corner,
    ) = out.getOrPut(from) { mutableListOf() }.add(to)
    for (r in 0 until grid.rows) {
        for (c in 0 until grid.columns) {
            if (!on(c, r)) continue
            if (!on(c, r - 1)) add(c to r, c + 1 to r)
            if (!on(c + 1, r)) add(c + 1 to r, c + 1 to r + 1)
            if (!on(c, r + 1)) add(c + 1 to r + 1, c to r + 1)
            if (!on(c - 1, r)) add(c to r + 1, c to r)
        }
    }
    return out
}

// Follows the edges round into rings. Where two patches meet at a corner, the ring turns left, keeping them apart.
private fun trace(edges: Map<Corner, List<Corner>>): List<List<Corner>> {
    val used = HashSet<Pair<Corner, Corner>>()
    val rings = mutableListOf<List<Corner>>()
    for ((start, ends) in edges) {
        for (first in ends) {
            if (!used.add(start to first)) continue
            val ring = mutableListOf(start)
            var from = start
            var at = first
            while (at != start) {
                ring.add(at)
                val next = next(from, at, edges.getValue(at))
                if (!used.add(at to next)) break
                from = at
                at = next
            }
            rings.add(ring)
        }
    }
    return rings
}

// Left, then straight on, then right.
private fun next(
    from: Corner,
    at: Corner,
    ends: List<Corner>,
): Corner {
    val dx = at.first - from.first
    val dy = at.second - from.second
    val turns = listOf(-dy to dx, dx to dy, dy to -dx)
    return turns.firstNotNullOf { (tx, ty) -> ends.firstOrNull { it.first - at.first == tx && it.second - at.second == ty } }
}

// Drops the corners in the middle of straight runs.
private fun straighten(ring: List<Corner>): List<Xy> {
    val kept =
        ring.indices.filter { i ->
            val a = ring[(i - 1 + ring.size) % ring.size]
            val b = ring[i]
            val c = ring[(i + 1) % ring.size]
            (b.first - a.first) * (c.second - b.second) != (b.second - a.second) * (c.first - b.first)
        }
    return kept.map { Xy(ring[it].first.toDouble(), ring[it].second.toDouble()) }
}

// Twice the signed area: positive anticlockwise.
private fun area(ring: List<Xy>): Double =
    ring.indices.sumOf { i ->
        ring[i].x * ring[(i + 1) % ring.size].y -
            ring[(i + 1) % ring.size].x * ring[i].y
    }

/**
 * Joins [hole] to the ring around it by a seam along the middle of a row of cells: from its westernmost north-going
 * side, west over true cells to the first side facing a false cell, which belongs to the patch's ring.
 */
private fun join(
    hole: List<Xy>,
    rings: MutableList<List<Xy>>,
    mask: BooleanArray,
    grid: Grid,
) {
    val h = hole.indices.filter { north(hole, it) }.minWith(compareBy({ hole[it].x }, { hole[it].y }))
    val c = hole[h].x.toInt()
    val r = hole[h].y.toInt()
    var k = c - 1
    while (k >= 0 && mask[r * grid.columns + k]) k--
    val x = (k + 1).toDouble()
    val seam = r + HALF
    for ((n, ring) in rings.withIndex()) {
        val e = ring.indices.firstOrNull { i -> south(ring, i, x, seam) } ?: continue
        val m = Xy(x, seam)
        val o = Xy(c.toDouble(), seam)
        val around = hole.subList(h + 1, hole.size) + hole.subList(0, h + 1)
        rings[n] = ring.subList(0, e + 1) + m + o + around + o + m + ring.subList(e + 1, ring.size)
        return
    }
    // ponytail: unreachable while every hole lies in a patch (tested); never worth crashing ATAK over.
}

// Whether [ring]'s side from [i] runs north.
private fun north(
    ring: List<Xy>,
    i: Int,
): Boolean {
    val a = ring[i]
    val b = ring[(i + 1) % ring.size]
    return a.x == b.x && b.y > a.y
}

// Whether [ring]'s side from [i] runs south along [x], across [y].
private fun south(
    ring: List<Xy>,
    i: Int,
    x: Double,
    y: Double,
): Boolean {
    val a = ring[i]
    val b = ring[(i + 1) % ring.size]
    return a.x == x && b.x == x && a.y > y && b.y < y
}

private const val HALF = 0.5
