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
    val seams = seams(rings, mask, grid)
    val outers = rings.indices.filter { area(rings[it]) > 0 }
    return outers.map { n -> mutableListOf<Xy>().also { walk(n, 0, rings, seams, it) } }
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

// A seam along the middle of a row, at [y]: from [west], on the ring around the [hole], to its corner [h] at [east].
private class Seam(
    val y: Double,
    val west: Double,
    val east: Double,
    val hole: Int,
    val h: Int,
)

/**
 * Each hole's seam, by the ring side it lands on as (ring, corner), north to south along it. A seam runs from the
 * hole's westernmost north-going side west over true cells to the first side facing a false cell, which belongs to the
 * ring around the hole: the patch's edge, or another of its holes, further west.
 */
private fun seams(
    rings: List<List<Xy>>,
    mask: BooleanArray,
    grid: Grid,
): Map<Corner, List<Seam>> {
    // Which ring side runs south along the west side of each cell (column, row), a true cell on its east.
    val sides = HashMap<Corner, Corner>()
    for ((n, ring) in rings.withIndex()) {
        for (i in ring.indices) {
            val a = ring[i]
            val b = ring[(i + 1) % ring.size]
            if (a.x == b.x && a.y > b.y) for (row in b.y.toInt() until a.y.toInt()) sides[a.x.toInt() to row] = n to i
        }
    }
    val out = HashMap<Corner, MutableList<Seam>>()
    for ((n, hole) in rings.withIndex()) {
        if (area(hole) >= 0) continue
        val h = hole.indices.filter { north(hole, it) }.minWith(compareBy({ hole[it].x }, { hole[it].y }))
        val c = hole[h].x.toInt()
        val r = hole[h].y.toInt()
        var k = c - 1
        while (k >= 0 && mask[r * grid.columns + k]) k--
        val side = sides[k + 1 to r] ?: continue // ponytail: unreachable while every hole lies in a patch (tested)
        out.getOrPut(side) { mutableListOf() }.add(Seam(r + HALF, (k + 1).toDouble(), c.toDouble(), n, h))
    }
    for (list in out.values) list.sortByDescending { it.y }
    return out
}

// Adds [rings][n] to [out] from its corner [start] round, with the holes whose seams land on its sides spliced in.
// A hole lies east of the side it joins, so this goes at most a grid's width deep.
private fun walk(
    n: Int,
    start: Int,
    rings: List<List<Xy>>,
    seams: Map<Corner, List<Seam>>,
    out: MutableList<Xy>,
) {
    val ring = rings[n]
    for (j in ring.indices) {
        val i = (start + j) % ring.size
        out.add(ring[i])
        for (seam in seams[n to i].orEmpty()) {
            val m = Xy(seam.west, seam.y)
            val o = Xy(seam.east, seam.y)
            out.add(m)
            out.add(o)
            walk(seam.hole, seam.h + 1, rings, seams, out) // round the hole, back to its corner h
            out.add(o)
            out.add(m)
        }
    }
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

private const val HALF = 0.5
