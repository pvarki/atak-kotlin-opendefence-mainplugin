package fi.opendefence.atak.main.core.item

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MetaKeysTest {
    private val full = Observation(count = 12, activity = Activity.MOVING, heading = 90, owner = "OMEGA", unit = "coy2-p1")

    @Test
    fun `an item keeps the observation under the detail's own names`() {
        assertEquals(listOf("odmain.v", "odmain.k", "odmain.n", "odmain.a", "odmain.h", "odmain.o", "odmain.u"), MetaKeys.OBSERVATION)
        assertEquals(OdmainDetail.encode(full).keys.map { MetaKeys.ODMAIN + it }, MetaKeys.OBSERVATION)
        assertTrue(listOf(MetaKeys.KIND, MetaKeys.OWNER, MetaKeys.UNIT).all { it in MetaKeys.OBSERVATION })
    }

    @Test
    fun `the placing time and this device's notes are ODMain's, apart from the observation`() {
        val own = listOf(MetaKeys.PLACED, MetaKeys.SEEN, MetaKeys.SENT, MetaKeys.ROLES, MetaKeys.DRAWN)
        assertEquals("odmain.t", MetaKeys.PLACED)
        assertTrue(own.all { it.startsWith(MetaKeys.ODMAIN) && it !in MetaKeys.OBSERVATION })
        assertEquals(own.size, own.distinct().size)
    }

    @Test
    fun `ATAK's keys are never under ODMain's`() {
        val atak = listOf(MetaKeys.MILSYM, MetaKeys.DESIGNATION, MetaKeys.UPDATED, MetaKeys.HOW, MetaKeys.AUTHOR, MetaKeys.AUTHOR_CALLSIGN)
        assertTrue(atak.none { it.startsWith(MetaKeys.ODMAIN) })
        assertEquals(atak.size, atak.distinct().size)
    }

    @Test
    fun `an item's observation reads back as the detail encoded it`() {
        val item = OdmainDetail.encode(full).mapKeys { MetaKeys.ODMAIN + it.key } + mapOf(MetaKeys.SEEN to "1", "odmain.x" to "y")
        assertEquals(OdmainDetail.encode(full), MetaKeys.observation(item::get))
        assertEquals(full, OdmainDetail.decodeObservation(MetaKeys.observation(item::get)))
        assertEquals(emptyMap(), MetaKeys.observation { null })
    }
}
