package fi.opendefence.atak.main.core.symbol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PositionTest {
    @Test
    fun `a post is a control measure point, sent as a plain map point`() {
        val op = Position.OBSERVATION_POST.symbol(Identity.FRIEND)!!
        assertEquals("10032500001601000000", op.sidc)
        assertEquals("b-m-p-s-m", op.cotType)
        assertEquals(op, parseSidc(op.sidc))
    }

    @Test
    fun `lines without an APP-6D graphic are styled, the rest are symbols`() {
        Position.entries.forEach { position ->
            if (position.geometry == Geometry.LINE) {
                assertNull(position.symbol(Identity.FRIEND))
                assertNotNull(position.style)
            } else {
                assertNotNull(position.symbol(Identity.FRIEND))
            }
        }
    }

    @Test
    fun `only point control measures read back as points`() {
        assertTrue(Position.isPoint("131400"))
        assertFalse(Position.isPoint("270707")) // the reserve minefield is an area
        assertNull(parseSidc(Position.RESERVE_MINEFIELD.symbol(Identity.FRIEND)!!.sidc))
    }

    @Test
    fun `names and groups`() {
        assertEquals(
            Position.entries.size,
            Position.entries
                .map { it.short }
                .toSet()
                .size,
        )
        assertTrue(Position.FIGHTING_POSITION.hasGatheringPoint)
        assertFalse(Position.GATHERING_POINT.hasGatheringPoint)
        assertTrue(Position.OBSERVATION_POST.sees)
        assertFalse(Position.ANTI_TANK_POSITION.sees, "its firing area shows what it sees")
        assertFalse(Position.COPPER_LINE.sees)
        assertTrue(Position.ANTI_TANK_POSITION.firingArea && Position.ALTERNATE_POSITION.firingArea)
        assertFalse(Position.GATHERING_POINT.firingArea || Position.GUARD_POST.firingArea || Position.COVER_POINT.firingArea)
        assertTrue(Position.GUARD_POST.sees)
        assertTrue(Position.PATROL_LINE.coloured && !Position.FIBRE_LINE.coloured)
        assertTrue(Position.COVER_POINT.internal && !Position.FIRING_POSITION.internal)
        assertEquals("5G", Position.CELLULAR.type)
    }

    @Test
    fun `no two items look alike`() {
        val symbols = Position.entries.mapNotNull { it.symbol(Identity.FRIEND)?.sidc }
        assertEquals(symbols.size, symbols.toSet().size, "the anti-tank and the firing position above all")
    }
}
