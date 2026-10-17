package fi.opendefence.atak.main.core.fire

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TerrainTest {
    // 21 × 21 cells of 10 m around the origin: x and y from -100 to 100.
    private val grid = Grid(Xy(-100.0, -100.0), 10.0, 21, 21)

    private fun terrain(height: (Xy) -> Double) = Terrain(grid, DoubleArray(grid.size) { height(grid.centre(it)) })

    private fun seen(
        seen: BooleanArray,
        p: Xy,
    ) = seen[grid.indexOf(p)]

    @Test
    fun `a grid finds its cells and corners`() {
        assertEquals(0, grid.indexOf(Xy(-100.0, -100.0)))
        assertEquals(grid.size - 1, grid.indexOf(Xy(104.0, 104.0)))
        assertEquals(-1, grid.indexOf(Xy(106.0, 0.0)))
        assertEquals(Xy(0.0, 0.0), grid.centre(grid.indexOf(Xy(1.0, -2.0))))
        assertEquals(Xy(-105.0, -105.0), grid.at(Xy(0.0, 0.0)))
    }

    @Test
    fun `the grid around an area covers it, no finer than ten metres`() {
        val small = Grid.around(FiringArea(listOf(Xy(0.0, 0.0)), 0.0, 90.0, 100.0))
        assertEquals(Grid.MIN_CELL, small.cell)
        assertTrue(small.indexOf(Xy(99.0, 1.0)) >= 0 && small.indexOf(Xy(1.0, 99.0)) >= 0)
        val wide = Grid.around(FiringArea(listOf(Xy(0.0, 0.0)), 0.0, 0.0))
        assertEquals(20.0, wide.cell, 1e-9)
        assertTrue(wide.columns <= Grid.MAX_SIDE + 1)
    }

    @Test
    fun `the grid around a line covers its area whatever the limits`() {
        val line = listOf(Xy(0.0, 0.0), Xy(1000.0, 0.0))
        val g = Grid.around(FiringArea(line, 0.0, 0.0))
        val flanks = FiringArea(line, left = 300.0, right = 60.0).outline() // facing north, 120° wide
        assertTrue(flanks.all { g.indexOf(it) >= 0 }, "out along both limits")
        assertTrue(g.indexOf(Xy(-1999.0, 0.0)) >= 0 && g.indexOf(Xy(2999.0, 0.0)) >= 0, "beyond both ends")
    }

    @Test
    fun `heights blend between cells and stop at the edge`() {
        val slope = terrain { it.x }
        assertEquals(5.0, slope.height(Xy(5.0, 3.0)), 1e-9)
        assertEquals(100.0, slope.height(Xy(104.0, 0.0)), 1e-9, "flat across the edge cells' outer half")
        assertTrue(slope.height(Xy(106.0, 0.0)).isNaN())
    }

    @Test
    fun `heights next to no data blend the cells that have it`() {
        val shore = terrain { if (it.x == 10.0) Double.NaN else it.x }
        assertEquals(0.0, shore.height(Xy(0.0, 0.0)), 1e-9, "a cell's own centre")
        assertEquals(0.0, shore.height(Xy(4.0, 3.0)), 1e-9, "towards the void")
        assertEquals(-4.0, shore.height(Xy(-4.0, 0.0)), 1e-9)
        assertTrue(shore.height(Xy(6.0, 0.0)).isNaN(), "in the void")
    }

    @Test
    fun `beside no data the ground is seen`() {
        val seen = visible(terrain { if (it.x == 10.0) Double.NaN else 0.0 }, listOf(Xy(0.0, 0.0)))
        assertTrue(seen(seen, Xy(-80.0, 0.0)) && seen(seen, Xy(80.0, 50.0)))
        assertFalse(seen(seen, Xy(10.0, 0.0)), "not the void")
    }

    @Test
    fun `flat ground is seen everywhere`() {
        val seen = visible(terrain { 0.0 }, listOf(Xy(0.0, 0.0)))
        assertTrue(seen.all { it })
    }

    @Test
    fun `a wall hides the ground behind it`() {
        val walled = terrain { if (it.x in 30.0..40.0) 10.0 else 0.0 }
        val seen = visible(walled, listOf(Xy(0.0, 0.0)))
        assertTrue(seen(seen, Xy(30.0, 0.0)), "the wall itself")
        assertFalse(seen(seen, Xy(70.0, 0.0)), "behind the wall")
        assertTrue(seen(seen, Xy(-70.0, 0.0)), "the other way")
        assertTrue(seen(seen, Xy(0.0, 90.0)))
    }

    @Test
    fun `from the end of the wall the ground behind it shows`() {
        val walled = terrain { if (it.x in 30.0..40.0 && it.y < 20.0) 10.0 else 0.0 }
        val seen = visible(walled, lookouts(listOf(Xy(0.0, 0.0), Xy(0.0, 90.0)), 25.0))
        assertTrue(seen(seen, Xy(70.0, 0.0)), "seen from the far end of the line")
    }

    @Test
    fun `no data shows nothing and hides nothing`() {
        val holey = terrain { if (it.x == 50.0) Double.NaN else 0.0 }
        val seen = visible(holey, listOf(Xy(0.0, 0.0)))
        assertFalse(seen(seen, Xy(50.0, 0.0)))
        assertTrue(seen(seen, Xy(80.0, 0.0)))
        assertTrue(visible(terrain { Double.NaN }, listOf(Xy(0.0, 0.0))).none { it })
    }

    @Test
    fun `lookouts span the line`() {
        assertEquals(listOf(Xy(0.0, 0.0), Xy(50.0, 0.0), Xy(100.0, 0.0)), lookouts(listOf(Xy(0.0, 0.0), Xy(100.0, 0.0)), 50.0))
        assertEquals(9, lookouts(listOf(Xy(0.0, 0.0), Xy(1000.0, 0.0)), 10.0).size)
        assertEquals(listOf(Xy(1.0, 1.0)), lookouts(listOf(Xy(1.0, 1.0)), 10.0))
    }
}
