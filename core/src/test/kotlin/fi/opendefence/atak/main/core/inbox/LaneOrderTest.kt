package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LaneOrderTest {
    private val keys = listOf("recon", "plan", LaneFolds.DIRECT)

    // [keys] in the order [order] shows them.
    private fun shown(
        order: LaneOrder,
        keys: List<String>,
        busy: List<Int>,
    ) = order.of(keys, busy).map { keys[it] }

    @Test
    fun `the first lanes are shown busiest first, those as busy in the order given`() {
        assertEquals(listOf(2, 0, 1), LaneOrder().of(keys, listOf(3, 1, 5)))
        assertEquals(listOf(0, 1, 2), LaneOrder().of(keys, listOf(2, 2, 2)))
        assertEquals(emptyList(), LaneOrder().of(emptyList(), emptyList()))
    }

    @Test
    fun `the order the sheet opened with is kept as the lanes are built again`() {
        val order = LaneOrder()
        assertEquals(listOf(LaneFolds.DIRECT, "recon", "plan"), shown(order, keys, listOf(3, 1, 5)))
        assertEquals(listOf(LaneFolds.DIRECT, "recon", "plan"), shown(order, keys, listOf(0, 9, 1)), "plan is busiest now, and stays last")
        val reversed = keys.asReversed()
        assertEquals(listOf(LaneFolds.DIRECT, "recon", "plan"), shown(order, reversed, listOf(9, 9, 9)), "by key, not by place")
        assertEquals(listOf(LaneFolds.DIRECT, "plan"), shown(order, listOf("plan", LaneFolds.DIRECT), listOf(9, 0)), "a lane gone")
    }

    @Test
    fun `a lane the first build did not know comes last, as many in the order given`() {
        val order = LaneOrder()
        order.of(keys, listOf(3, 1, 5))
        val later = listOf("recon", "night", "plan", "dawn", LaneFolds.DIRECT)
        assertEquals(listOf(LaneFolds.DIRECT, "recon", "plan", "night", "dawn"), shown(order, later, listOf(0, 9, 0, 9, 0)))
    }

    @Test
    fun `a count for each lane`() {
        assertFailsWith<IllegalArgumentException> { LaneOrder().of(keys, listOf(1, 2)) }
    }

    @Test
    fun `each opening orders its own`() {
        LaneOrder().of(keys, listOf(3, 1, 5))
        assertEquals(listOf(1, 2, 0), LaneOrder().of(keys, listOf(0, 4, 2)), "the next opening is by its own counts")
    }
}
