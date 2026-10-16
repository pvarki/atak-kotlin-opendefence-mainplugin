package fi.opendefence.atak.main.core.symbol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PositionTest {
    @Test
    fun `a position is a control measure point, sent as a plain map point`() {
        val op = Position.OBSERVATION_POST.symbol(Identity.FRIEND)
        assertEquals("10032500001601000000", op.sidc)
        assertEquals("b-m-p-s-m", op.cotType)
        assertTrue(op.isControl)
        assertEquals(op, parseSidc(op.sidc))
    }

    @Test
    fun `every position reads back from its symbol, and nothing else does`() {
        Position.entries.forEach { assertEquals(it, Position.of(it.symbol(Identity.FRIEND))) }
        assertNull(Position.of(MilSymbol(Identity.FRIEND, SymbolSet.LAND_UNIT, "160100")))
        assertEquals(
            Position.entries.size,
            Position.entries
                .map { it.short }
                .toSet()
                .size,
        )
    }
}
