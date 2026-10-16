package fi.opendefence.atak.main.core.symbol

import kotlin.test.Test
import kotlin.test.assertEquals

class ScreenPointTest {
    private fun p(
        x: Int,
        y: Int,
    ) = ScreenPoint(x.toDouble(), y.toDouble())

    @Test
    fun `a straight stroke keeps its ends`() =
        assertEquals(listOf(p(0, 0), p(100, 0)), simplify((0..100 step 5).map { p(it, if (it % 10 == 0) 0 else 1) }, 3.0))

    @Test
    fun `a corner is kept`() {
        val stroke = (0..50).map { p(it, 0) } + (1..50).map { p(50, it) }
        assertEquals(listOf(p(0, 0), p(50, 0), p(50, 50)), simplify(stroke, 2.0))
    }

    @Test
    fun `short strokes and repeated points pass through`() {
        assertEquals(listOf(p(1, 1)), simplify(listOf(p(1, 1)), 2.0))
        assertEquals(listOf(p(1, 1), p(1, 1)), simplify(listOf(p(1, 1), p(1, 1), p(1, 1)), 2.0))
    }
}
