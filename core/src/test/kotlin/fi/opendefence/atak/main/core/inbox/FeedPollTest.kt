package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.FeedDirectory
import fi.opendefence.atak.main.core.send.FeedFacts
import fi.opendefence.atak.main.core.send.ReadOutcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FeedPollTest {
    private val now = 1_000_000_000L
    private val minute = 60_000L
    private val feeds =
        FeedDirectory
            .of("tak:8089:ssl", List(20) { FeedFacts("F$it", "00000000-0000-0000-0000-%012d".format(it), "public", false) }, 20, emptySet())
            .feeds

    @Test
    fun `due feeds are those never read, then the longest ago, at most 16 a round`() {
        val lastAt = mapOf(feeds[0].guid to now - 3 * minute, feeds[1].guid to now - minute, feeds[2].guid to now - 5 * minute)
        val due = FeedPoll.due(feeds.take(3), lastAt, FeedPoll.POLL_MS, now)
        assertEquals(listOf(feeds[2], feeds[0]), due)
        assertEquals(feeds.take(3), FeedPoll.due(feeds.take(3), lastAt, FeedPoll.INBOX_MS, now).sortedBy { it.name })
        val back = lastAt + (feeds[1].guid to now + 1) // the clock went back
        assertEquals(listOf(feeds[2], feeds[0], feeds[1]), FeedPoll.due(feeds.take(3), back, 0, now), "a reconnect: all")
        assertEquals(listOf(feeds[2], feeds[0], feeds[1]), FeedPoll.due(feeds.take(3), back, FeedPoll.POLL_MS, now))
        val round = FeedPoll.due(feeds, emptyMap(), FeedPoll.POLL_MS, now)
        assertEquals(FeedPoll.MAX_ROUND, round.size)
    }

    @Test
    fun `a read goes back 24 h first, then to the last good read with a minute's overlap`() {
        assertEquals(86_400L, FeedPoll.secago(null, false, now))
        assertEquals(180L, FeedPoll.secago(now - 2 * minute, false, now))
        assertEquals(61L, FeedPoll.secago(now - 1, false, now), "rounded up")
        assertEquals(60L, FeedPoll.secago(now, false, now))
        assertEquals(86_400L, FeedPoll.secago(now - 3 * 24 * 60 * minute, false, now))
        assertEquals(1L, FeedPoll.secago(now + 10 * minute, false, now), "never 0, the whole history")
    }

    @Test
    fun `past its cap a read asks an hour, and past it at an hour gives the gap up`() {
        assertFalse(FeedPoll.isGood(ReadOutcome.OVER_CAP, 86_400L))
        assertEquals(3_600L, FeedPoll.secago(null, true, now))
        assertEquals(3_600L, FeedPoll.secago(now - 5 * 60 * minute, true, now))
        assertTrue(FeedPoll.isGood(ReadOutcome.OVER_CAP, 3_600L), "the next read goes back to this one")
        assertTrue(FeedPoll.isGood(ReadOutcome.OK, 86_400L))
        listOf(ReadOutcome.NO_ANSWER, ReadOutcome.MALFORMED, ReadOutcome.REFUSED).forEach { assertFalse(FeedPoll.isGood(it, 60L)) }
    }

    @Test
    fun `the list is read every 10 min, and T3 needs one at most 15 min old`() {
        assertTrue(FeedPoll.listDue(null, now))
        assertFalse(FeedPoll.listDue(now - 9 * minute, now))
        assertTrue(FeedPoll.listDue(now - 10 * minute, now))
        assertTrue(FeedPoll.listFresh(now - 15 * minute, now))
        assertFalse(FeedPoll.listFresh(now - 15 * minute - 1, now))
        assertFalse(FeedPoll.listFresh(null, now))
    }
}
