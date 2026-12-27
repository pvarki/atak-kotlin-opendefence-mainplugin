package fi.opendefence.atak.main.core.send

import fi.opendefence.atak.main.core.inbox.FeedPoll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LeavingTest {
    private val feedOf = mapOf("a" to "OBS", "b" to "OBS", "c" to "RECON")
    private val leaving = Leaving()

    private fun Leaving.settleAt(
        now: Long,
        read: Map<String, Long> = emptyMap(),
        gone: Map<String, Long> = emptyMap(),
        flush: Flush = Flush.NONE,
    ): Settled = settle(now, { feedOf[it] }, read, gone, flush)

    @Test
    fun `a mark waits for a read of its feed sent after it began to wait`() {
        leaving.wait("a", "T-72", 100)
        assertEquals(Settled(), leaving.settleAt(110, read = mapOf("OBS" to 90L)), "a read sent before it went may not hold its removal")
        assertEquals(Settled(), leaving.settleAt(120, read = mapOf("OBS" to 100L)), "a read sent as it went is no later")
        assertEquals(Settled(), leaving.settleAt(130, read = mapOf("RECON" to 125L)), "another feed's read says nothing of it")
        assertEquals(Settled(decided = mapOf("a" to "T-72")), leaving.settleAt(140, read = mapOf("OBS" to 101L)))
        assertEquals(Settled(), leaving.settleAt(150, read = mapOf("OBS" to 149L)), "decided once")
        assertTrue(leaving.uids.isEmpty())
    }

    @Test
    fun `a read sent before the removal does not decide it though its round ends after it`() {
        // A round read OBS at 50. Another device's removal reached the map, and the mark began to wait, at 60.
        leaving.wait("a", null, 60)
        assertEquals(Settled(), leaving.settleAt(70, read = mapOf("OBS" to 50L)))
        assertEquals(setOf("a"), leaving.uids)
        assertEquals(Settled(decided = mapOf("a" to null)), leaving.settleAt(200, read = mapOf("OBS" to 130L)), "the next read decides it")
    }

    @Test
    fun `marks of a feed found gone are one group, removed before the round that found it or after`() {
        leaving.wait("a", "one", 10)
        leaving.wait("c", "other", 10)
        assertEquals(Settled(gone = mapOf("OBS" to listOf("a"))), leaving.settleAt(30, gone = mapOf("OBS" to 20L)), "before")
        assertEquals(setOf("c"), leaving.uids, "another feed's mark waits on")
        // Data Sync asks before it removes the rest, so the marks leave the map after the round that found the feed gone.
        leaving.wait("b", "two", 100)
        assertEquals(Settled(gone = mapOf("OBS" to listOf("b"))), leaving.settleAt(150), "after")
        leaving.wait("a", "one", 160)
        leaving.wait("b", "two", 160)
        assertEquals(Settled(gone = mapOf("OBS" to listOf("a", "b"))), leaving.settleAt(170), "two marks, one group")
        assertEquals(setOf("c"), leaving.uids)
    }

    @Test
    fun `marks of one deleted feed make one row however many settles`() {
        leaving.wait("a", "one", 10)
        assertEquals(Settled(gone = mapOf("OBS" to listOf("a"))), leaving.settleAt(30, gone = mapOf("OBS" to 20L)))
        assertEquals("a" to 1, leaving.row("OBS", listOf("a")))
        leaving.wait("b", "two", 100)
        assertEquals(Settled(gone = mapOf("OBS" to listOf("b"))), leaving.settleAt(150))
        assertEquals("a" to 2, leaving.row("OBS", listOf("b")), "the same row, one more mark")
        leaving.settleAt(170, gone = mapOf("OBS" to 160L))
        leaving.wait("a", "one", 180)
        assertEquals(Settled(gone = mapOf("OBS" to listOf("a"))), leaving.settleAt(190))
        assertEquals("a" to 3, leaving.row("OBS", listOf("a")), "found gone again: it keeps its row")
    }

    @Test
    fun `a feed read again after it was deleted starts a new row`() {
        leaving.wait("a", "one", 10)
        leaving.settleAt(30, gone = mapOf("OBS" to 20L))
        assertEquals("a" to 1, leaving.row("OBS", listOf("a")))
        leaving.settleAt(35, read = mapOf("OBS" to 25L))
        leaving.settleAt(45, gone = mapOf("OBS" to 40L))
        leaving.wait("b", "two", 50)
        assertEquals(Settled(gone = mapOf("OBS" to listOf("b"))), leaving.settleAt(60))
        assertEquals("b" to 1, leaving.row("OBS", listOf("b")))
    }

    @Test
    fun `the timer decides a mark that waited the whole wait whatever is known, and one that did not waits on`() {
        leaving.wait("a", "one", 0)
        leaving.wait("c", "other", 1_000)
        assertEquals(Settled(), leaving.settleAt(Leaving.WAIT_MS - 1, flush = Flush.DUE))
        assertEquals(Settled(decided = mapOf("a" to "one")), leaving.settleAt(Leaving.WAIT_MS, flush = Flush.DUE))
        leaving.wait("a", "one", 2_000)
        val again = leaving.settleAt(Leaving.WAIT_MS + 1_000, flush = Flush.DUE)
        assertEquals(Settled(decided = mapOf("c" to "other")), again, "a began its wait again")
        assertEquals(setOf("a"), leaving.uids)
    }

    @Test
    fun `a history round leaves a mark that waited the whole wait for its timer`() {
        leaving.wait("a", "one", 0)
        assertEquals(Settled(), leaving.settleAt(Leaving.WAIT_MS + 1, read = mapOf("OBS" to 0L)), "a read sent as it went is no later")
        assertEquals(setOf("a"), leaving.uids)
        assertEquals(Settled(decided = mapOf("a" to "one")), leaving.settleAt(Leaving.WAIT_MS + 2, flush = Flush.DUE))
    }

    @Test
    fun `a feed found gone in a round with no marks waiting still groups the marks that go after it`() {
        assertEquals(Settled(), leaving.settleAt(30, gone = mapOf("OBS" to 20L)), "nothing waits yet")
        leaving.wait("a", "one", 100)
        leaving.wait("lone", "no feed", 100)
        assertEquals(
            Settled(gone = mapOf("OBS" to listOf("a")), decided = mapOf("lone" to "no feed")),
            leaving.settleAt(110),
            "a mark with no feed is decided",
        )
        assertEquals(Settled(), leaving.settleAt(120), "decided once")
    }

    @Test
    fun `a feed found gone is remembered for keepMs only, and a later read of it clears it`() {
        val short = Leaving(keepMs = 100)
        short.settleAt(10, gone = mapOf("OBS" to 0L))
        short.wait("a", "one", 20)
        assertEquals(Settled(gone = mapOf("OBS" to listOf("a"))), short.settleAt(100), "kept up to keepMs")
        short.wait("a", "one", 100)
        assertEquals(Settled(), short.settleAt(101), "past keepMs it is no feed gone")
        assertEquals(setOf("a"), short.uids)
        leaving.settleAt(10, gone = mapOf("OBS" to 5L))
        leaving.settleAt(20, read = mapOf("OBS" to 15L))
        leaving.wait("a", "one", 30)
        assertEquals(Settled(), leaving.settleAt(40), "read again since: it is back")
        assertEquals(setOf("a"), leaving.uids)
        val later = Leaving()
        later.settleAt(50, gone = mapOf("OBS" to 45L))
        later.settleAt(60, read = mapOf("OBS" to 40L))
        later.wait("a", "one", 65)
        assertEquals(Settled(gone = mapOf("OBS" to listOf("a"))), later.settleAt(70), "a read sent before it was found gone clears nothing")
    }

    @Test
    fun `settling all decides a mark whatever is known, and one with no feed is decided at once`() {
        leaving.wait("a", "one", 10)
        leaving.wait("c", "other", 10)
        leaving.wait("lone", null, 10)
        assertEquals(Settled(decided = mapOf("lone" to null)), leaving.settleAt(11))
        assertEquals(setOf("a", "c"), leaving.uids)
        assertEquals(Settled(decided = mapOf("a" to "one", "c" to "other")), leaving.settleAt(12, flush = Flush.ALL))
        assertEquals(emptySet(), leaving.uids)
    }

    @Test
    fun `settling all leaves the marks of a feed gone in their group`() {
        leaving.wait("a", "one", 10)
        leaving.wait("c", "other", 10)
        assertEquals(
            Settled(gone = mapOf("OBS" to listOf("a")), decided = mapOf("c" to "other")),
            leaving.settleAt(30, gone = mapOf("OBS" to 20L), flush = Flush.ALL),
        )
    }

    @Test
    fun `a mark that waits again begins its wait again, and one back on the map is let go`() {
        leaving.wait("a", "one", 10)
        leaving.wait("a", "one", 100)
        assertEquals(Settled(), leaving.settleAt(110, read = mapOf("OBS" to 50L)), "its wait began at 100")
        leaving.wait("b", "two", 100)
        leaving.dropIf { it == "b" }
        assertEquals(setOf("a"), leaving.uids)
        leaving.cancel("a")
        assertEquals(emptySet(), leaving.uids)
    }

    @Test
    fun `a list that drops many feeds does not push mine out`() {
        // OBS first, as TAK listed it, then more feeds than a round reads, all dropped by the same list.
        val round = mapOf("OBS" to 5L) + (1..FeedPoll.MAX_ROUND + 1).associate { "OTHER$it" to 5L }
        leaving.wait("a", "one", 10)
        assertEquals(Settled(gone = mapOf("OBS" to listOf("a"))), leaving.settleAt(20, gone = round), "17 feeds dropped")
        val whole = Leaving()
        val list = mapOf("OBS" to 5L) + (2..FeedDirectory.MAX_READ).associate { "OTHER$it" to 5L }
        whole.wait("a", "one", 10)
        assertEquals(Settled(gone = mapOf("OBS" to listOf("a"))), whole.settleAt(20, gone = list), "a whole list dropped")
    }

    @Test
    fun `at most maxGone feeds are remembered, the oldest dropped`() {
        val few = Leaving(maxGone = 2)
        few.settleAt(10, gone = mapOf("OBS" to 1L, "RECON" to 2L, "OTHER" to 3L))
        few.wait("a", "one", 20)
        few.wait("c", "two", 20)
        assertEquals(Settled(gone = mapOf("RECON" to listOf("c"))), few.settleAt(30), "OBS fell out")
        assertEquals(setOf("a"), few.uids)
    }
}
