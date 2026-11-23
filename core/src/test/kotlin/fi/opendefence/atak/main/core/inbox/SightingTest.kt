package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.symbol.Echelon
import fi.opendefence.atak.main.core.symbol.Identity
import fi.opendefence.atak.main.core.symbol.Status
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SightingTest {
    private val tank = Sighting("u1", Identity.HOSTILE, null, "a-h-G", listOf(HOME), observedAt = 1_000, receivedAt = 2_000)

    @Test
    fun `hostile and unknown are enemy, the rest never`() {
        assertTrue(tank.enemy && tank.copy(identity = Identity.UNKNOWN).enemy)
        listOf(Identity.FRIEND, Identity.NEUTRAL, null).forEach { assertFalse(tank.copy(identity = it).enemy, "$it") }
    }

    @Test
    fun `its time is never later than when it arrived`() {
        assertEquals(1_000, tank.time)
        assertEquals(2_000, tank.copy(observedAt = 99_000).time, "a sender's clock ahead")
    }

    @Test
    fun `the same report received again is the same, any change is not`() {
        assertTrue(tank.copy(receivedAt = 50_000).sameAs(tank))
        assertFalse(tank.copy(observedAt = 1_001).sameAs(tank))
        assertFalse(tank.copy(points = listOf(HOME.at(east = 1.0))).sameAs(tank))
        assertFalse(tank.copy(status = Status.DESTROYED).sameAs(tank))
        assertEquals(Shape(listOf(HOME)), tank.shape)
    }

    @Test
    fun `only enemy points, shapes and control points are read at all`() {
        listOf("a-h-G-U-C-I", "a-s-A", "a-j-G", "a-k-G", "a-u-G", "a-p-G", "a-h", "u-d-f", "u-d-r", "b-m-p-s-m").forEach {
            assertTrue(Sighting.isCandidate(it), it)
        }
        listOf("a-f-G-U-C", "a-a-G", "a-n-G", "a-hG", "a-", "b-t-f", "b-m-p-w", "", "u-d").forEach {
            assertFalse(Sighting.isCandidate(it), it)
        }
    }

    @Test
    fun `reads status and a land unit's echelon from the code`() {
        assertEquals(Status.ANTICIPATED, Sighting.statusOf("10061010001211000000"))
        assertEquals(Status.DESTROYED, Sighting.statusOf("10061040001211000000"))
        assertEquals(Status.PRESENT, Sighting.statusOf("10061020001211000000"), "fully capable is present")
        listOf(null, "", "1006101000121100000x", "1006101").forEach { assertEquals(Status.PRESENT, Sighting.statusOf(it)) }
        assertEquals(Echelon.PLATOON, Sighting.echelonOf("10061000141211000000"))
        assertEquals(Status.DESTROYED, Sighting.statusOf("11061040001211000000"), "as ATAK 5.6 keeps it")
        assertEquals(Echelon.PLATOON, Sighting.echelonOf("11061000141211000000"))
        assertEquals(Echelon.NONE, Sighting.echelonOf("10061000001211000000"))
        assertNull(Sighting.echelonOf("10061500141601000000"), "equipment has no echelon")
        assertNull(Sighting.echelonOf("10061000991211000000"))
        assertNull(Sighting.echelonOf(null))
    }
}
