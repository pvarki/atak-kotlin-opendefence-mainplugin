package fi.opendefence.atak.main.core.send

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LeavingTest {
    private val feedOf = mapOf("a" to "OBS", "b" to "OBS", "c" to "RECON")
    private val leaving = Leaving()

    private fun Leaving.settleWith(
        read: Map<String, Long> = emptyMap(),
        flush: Set<String> = emptySet(),
    ): Settled = settle({ feedOf[it] }, read, flush)

    @Test
    fun `a mark waits for a read of its feed sent after it began to wait`() {
        leaving.wait("a", "T-72", 100)
        assertEquals(Settled(), leaving.settleWith(read = mapOf("OBS" to 90L)), "a read sent before it went may not hold its removal")
        assertEquals(Settled(), leaving.settleWith(read = mapOf("OBS" to 100L)), "a read sent as it went is no later")
        assertEquals(Settled(), leaving.settleWith(read = mapOf("RECON" to 125L)), "another feed's read says nothing of it")
        assertEquals(Settled(decided = mapOf("a" to "T-72")), leaving.settleWith(read = mapOf("OBS" to 101L)))
        assertEquals(Settled(), leaving.settleWith(read = mapOf("OBS" to 149L)), "decided once")
        assertTrue(leaving.uids.isEmpty())
    }

    @Test
    fun `a read sent before the removal does not decide it though its round ends after it`() {
        // A round read OBS at 50. Another device's removal reached the map, and the mark began to wait, at 60.
        leaving.wait("a", null, 60)
        assertEquals(Settled(), leaving.settleWith(read = mapOf("OBS" to 50L)))
        assertEquals(setOf("a"), leaving.uids)
        assertEquals(Settled(decided = mapOf("a" to null)), leaving.settleWith(read = mapOf("OBS" to 130L)), "the next read decides it")
    }

    @Test
    fun `only marks that waited the whole wait are due`() {
        leaving.wait("a", "one", 0)
        leaving.wait("b", "two", 1_000)
        assertEquals(emptySet(), leaving.due(Leaving.WAIT_MS - 1))
        assertEquals(setOf("a"), leaving.due(Leaving.WAIT_MS))
        leaving.wait("a", "one", 2_000)
        assertEquals(setOf("b"), leaving.due(Leaving.WAIT_MS + 1_000), "a began its wait again")
    }

    @Test
    fun `a flush decides a mark whatever is known, and one with no feed is decided`() {
        leaving.wait("a", "one", 10)
        leaving.wait("c", "other", 10)
        leaving.wait("lone", null, 10)
        assertEquals(Settled(decided = mapOf("lone" to null)), leaving.settleWith())
        assertEquals(Settled(decided = mapOf("a" to "one")), leaving.settleWith(flush = setOf("a", "not-waiting")))
        assertEquals(setOf("c"), leaving.uids)
        assertEquals(Settled(decided = mapOf("c" to "other")), leaving.settleWith(flush = leaving.uids))
        assertEquals(emptySet(), leaving.uids)
    }

    @Test
    fun `a mark that waits again begins its wait again, and one back on the map is let go`() {
        leaving.wait("a", "one", 10)
        leaving.wait("a", "one", 100)
        assertEquals(Settled(), leaving.settleWith(read = mapOf("OBS" to 50L)), "its wait began at 100")
        leaving.wait("b", "two", 100)
        leaving.dropIf { it == "b" }
        assertEquals(setOf("a"), leaving.uids)
        leaving.cancel("a")
        assertEquals(emptySet(), leaving.uids)
    }
}
