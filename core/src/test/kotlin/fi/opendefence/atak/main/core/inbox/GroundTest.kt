package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.orbat.Orbat
import fi.opendefence.atak.main.core.symbol.Graphic
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Status
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class GroundTest {
    private val company = Orbat.FINNISH_RIFLE_COMPANY
    private val ao = square(0.0, 0.0, 2_000.0)
    private val squadMark = point(east = 10_000.0)
    private val otherPlatoon = point(east = -10_000.0)

    @Test
    fun `my unit's area is its own drawn area, its sub-units' areas each go to their sub-unit`() {
        val items =
            listOf(
                Friendly("k", ao, ao = true),
                Friendly("k-j1-r1", squadMark),
                Friendly("k-j2", otherPlatoon),
                Friendly("k-j3", square(5_000.0, 0.0, 1_000.0), ao = true),
            )
        val ground = Ground.of(items, company, "k")
        val area = ground.area!!
        assertEquals(0.0, area.outside(point(east = 1_000.0, north = 1_000.0)))
        assertEquals(0.0, area.outside(squadMark), "a drawn area keeps the reach around the marks")
        assertEquals(listOf(squadMark), ground.marksByChild["k-j1"], "a squad's mark is its platoon's ground")
        assertEquals(listOf(otherPlatoon), ground.marksByChild["k-j2"])
        assertEquals(1, ground.areasByChild["k-j3"]?.size)
        assertEquals(emptyList(), ground.areasByChild["k-j1"])
        assertEquals(company.children("k").map { it.id }.toSet(), ground.marksByChild.keys)
    }

    @Test
    fun `without a drawn area my unit's area reaches around the marks of my unit and the units under it`() {
        val ground = Ground.of(listOf(Friendly("k-j1-r1", squadMark), Friendly("k-j2", otherPlatoon)), company, "k-j1")
        val area = ground.area!!
        assertEquals(0.0, area.outside(point(east = 10_900.0)))
        assertTrue(area.outside(otherPlatoon)!! > 0.0, "another platoon's mark is not my unit's")
        assertEquals(listOf(squadMark), ground.marksByChild["k-j1-r1"])
        assertNull(Ground.of(emptyList(), company, "k-j1").area!!.outside(point()))
    }

    @Test
    fun `no ground while my unit is unset or gone, never the ORBAT root`() {
        assertSame(Ground.NONE, Ground.of(listOf(Friendly("k", ao, ao = true)), company, null))
        assertSame(Ground.NONE, Ground.of(listOf(Friendly("k", ao, ao = true)), company, "gone"))
        assertNull(Ground.NONE.area)
    }

    @Test
    fun `a friend, or a plain shape without an identity, is Friendly ground`() {
        assertTrue(Ground.isFriendly(Identity.FRIEND))
        assertTrue(Ground.isFriendly(null))
        assertFalse(Ground.isFriendly(Identity.HOSTILE))
        assertFalse(Ground.isFriendly(Identity.UNKNOWN))
        assertFalse(Ground.isFriendly(Identity.NEUTRAL))
    }

    @Test
    fun `an area of operations is told by its code, not by its colour or name`() {
        val ao = Graphic.AREA_OF_OPERATIONS.symbol(Identity.FRIEND)!!
        assertTrue(Ground.isAreaOfOperations(ao.sidc))
        assertTrue(Ground.isAreaOfOperations(ao.copy(status = Status.ANTICIPATED).sidc))
        assertTrue(Ground.isAreaOfOperations("11${ao.sidc.substring(2)}"), "as ATAK 5.6 keeps it")
        assertFalse(Ground.isAreaOfOperations(Graphic.AREA_OF_OPERATIONS.symbol(Identity.HOSTILE)!!.sidc))
        assertFalse(Ground.isAreaOfOperations(Graphic.NAMED_AREA.symbol(Identity.FRIEND)!!.sidc))
        assertFalse(Ground.isAreaOfOperations("not a code"))
        assertFalse(Ground.isAreaOfOperations(null))
    }
}
