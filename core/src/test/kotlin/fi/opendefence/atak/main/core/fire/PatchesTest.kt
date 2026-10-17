package fi.opendefence.atak.main.core.fire

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PatchesTest {
    // Rows from the north, as drawn; '#' is a true cell.
    private fun mask(vararg rows: String): Pair<BooleanArray, Grid> {
        val grid = Grid(Xy(0.0, 0.0), 1.0, rows[0].length, rows.size)
        val cells = BooleanArray(grid.size) { i -> rows[rows.size - 1 - i / grid.columns][i % grid.columns] == '#' }
        return cells to grid
    }

    // Whether the patches, filled even-odd as ATAK fills a polygon, cover exactly the true cells, with every side
    // running north-south or east-west and no ring going back over a north-south side, which even-odd would hide.
    private fun fillsExactly(
        cells: BooleanArray,
        grid: Grid,
    ) {
        val rings = patches(cells, grid)
        for (i in 0 until grid.size) {
            val centre = Xy(i % grid.columns + 0.5, i / grid.columns + 0.5)
            assertEquals(cells[i], rings.count { inside(centre, it) } == 1, "cell $i")
        }
        val halves = HashSet<Xy>() // the southern ends of the half-cell pieces of north-south sides
        for (ring in rings) {
            for (i in ring.indices) {
                val a = ring[i]
                val b = ring[(i + 1) % ring.size]
                assertTrue(a.x == b.x || a.y == b.y, "side $a to $b")
                if (a.x != b.x) continue
                var y = minOf(a.y, b.y)
                while (y < maxOf(a.y, b.y)) {
                    assertTrue(halves.add(Xy(a.x, y)), "side $a to $b doubled")
                    y += 0.5
                }
            }
        }
    }

    @Test
    fun `one cell is a square`() {
        val (cells, grid) = mask("#")
        assertEquals(listOf(listOf(Xy(0.0, 0.0), Xy(1.0, 0.0), Xy(1.0, 1.0), Xy(0.0, 1.0))), patches(cells, grid))
    }

    @Test
    fun `straight runs keep only their corners`() {
        val (cells, grid) = mask("###", "###")
        assertEquals(4, patches(cells, grid).single().size)
    }

    @Test
    fun `cells touching at a corner are apart`() {
        val (cells, grid) = mask("#.", ".#")
        assertEquals(2, patches(cells, grid).size)
        fillsExactly(cells, grid)
    }

    @Test
    fun `a hole is joined in by a seam`() {
        val (cells, grid) = mask("###", "#.#", "###")
        val ring = patches(cells, grid).single()
        assertTrue(ring.contains(Xy(0.0, 1.5)) && ring.contains(Xy(1.0, 1.5)), "the seam")
        fillsExactly(cells, grid)
    }

    @Test
    fun `seams on one side join north to south`() {
        val (cells, grid) = mask("#####", "#.###", "#####", "#.#.#", "#####")
        val ring = patches(cells, grid).single()
        assertEquals(listOf(3.5, 3.5, 1.5, 1.5), ring.filter { it.x == 0.0 && it.y % 1 != 0.0 }.map { it.y })
        fillsExactly(cells, grid)
    }

    @Test
    fun `a seam may land on an earlier hole`() {
        val (cells, grid) =
            mask(
                "#######",
                "#.#.#.#",
                "#######",
                "##..###",
                "##..#.#",
                "#######",
            )
        assertEquals(1, patches(cells, grid).size)
        fillsExactly(cells, grid)
    }

    @Test
    fun `rows of holes join in through each other`() {
        // Every third cell a hole: each seam lands on the hole west of it, the first ones all on the patch's west edge.
        val grid = Grid(Xy(0.0, 0.0), 1.0, 31, 31)
        val cells = BooleanArray(grid.size) { i -> !(i % grid.columns % 3 == 1 && i / grid.columns % 3 == 1) }
        assertEquals(1, patches(cells, grid).size)
        fillsExactly(cells, grid)
    }

    @Test
    fun `scattered ground fills exactly`() {
        for (seed in 0 until 20) {
            val random = Random(seed)
            val (cells, grid) = mask(*Array(30) { String(CharArray(30) { if (random.nextDouble() < 0.7) '#' else '.' }) })
            fillsExactly(cells, grid)
        }
    }

    @Test
    fun `islands in holes are patches of their own`() {
        val (cells, grid) =
            mask(
                "#####",
                "#...#",
                "#.#.#",
                "#...#",
                "#####",
            )
        assertEquals(2, patches(cells, grid).size)
        fillsExactly(cells, grid)
    }

    @Test
    fun `holes touching the patch at a corner fill right`() {
        val (cells, grid) =
            mask(
                "####",
                "#.##",
                "##.#",
                "####",
            )
        fillsExactly(cells, grid)
    }

    @Test
    fun `nothing seen is no patch`() {
        val (cells, grid) = mask("..", "..")
        assertTrue(patches(cells, grid).isEmpty())
    }
}
