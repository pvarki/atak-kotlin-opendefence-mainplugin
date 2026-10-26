package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.send.FeedDirectory
import fi.opendefence.atak.main.core.send.FeedFacts
import fi.opendefence.atak.main.core.send.ReadOutcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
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
    fun `a background read goes back a day first, then to the last good read with a minute's overlap`() {
        assertEquals(86_400L, FeedPoll.secago(null, null, now))
        assertEquals(180L, FeedPoll.secago(now - 2 * minute, null, now))
        assertEquals(61L, FeedPoll.secago(now - 1, null, now), "rounded up")
        assertEquals(60L, FeedPoll.secago(now, null, now))
        assertEquals(86_400L, FeedPoll.secago(now - 3 * 24 * 60 * minute, null, now), "a day at most, however long ago")
        assertEquals(1L, FeedPoll.secago(now + 10 * minute, null, now), "never 0, the whole history")
    }

    @Test
    fun `past its cap a background read asks an hour, and past it at an hour gives the gap up`() {
        assertFalse(FeedPoll.isGood(ReadOutcome.OVER_CAP, 86_400L))
        assertTrue(FeedPoll.tooMuch(ReadOutcome.OVER_CAP, 86_400L, 0))
        assertEquals(3_600L, FeedPoll.secago(null, 86_400L, now), "a day over the cap: an hour")
        assertEquals(3_600L, FeedPoll.secago(now - 5 * 60 * minute, 18_060L, now))
        assertFalse(FeedPoll.tooMuch(ReadOutcome.OVER_CAP, 3_600L, 0))
        assertTrue(FeedPoll.isGood(ReadOutcome.OVER_CAP, 3_600L), "the next read goes back to this one")
        assertTrue(FeedPoll.isGood(ReadOutcome.OK, 86_400L))
        listOf(ReadOutcome.NO_ANSWER, ReadOutcome.MALFORMED, ReadOutcome.REFUSED).forEach { assertFalse(FeedPoll.isGood(it, 60L)) }
    }

    @Test
    fun `an older read goes back as far as Timeline history lets, and steps down past its cap`() {
        assertEquals(604_800L, FeedPoll.older(TimelineHistory.WEEK, null))
        assertEquals(259_200L, FeedPoll.older(TimelineHistory.THREE_DAYS, null))
        assertNull(FeedPoll.older(TimelineHistory.DAY, null), "24 hours: never past the background reads")
        assertTrue(FeedPoll.tooMuch(ReadOutcome.OVER_CAP, 604_800L, 0))
        assertEquals(259_200L, FeedPoll.older(TimelineHistory.WEEK, 604_800L), "7 days over the cap: 3 days")
        assertNull(FeedPoll.older(TimelineHistory.WEEK, 259_200L), "3 days over it: none")
        assertEquals(259_200L, FeedPoll.older(TimelineHistory.THREE_DAYS, 604_800L))
        assertNull(FeedPoll.older(TimelineHistory.THREE_DAYS, 259_200L))
    }

    @Test
    fun `an older read that failed twice in a row steps down too, whatever the failure`() {
        val failures = ReadOutcome.entries - ReadOutcome.OK - ReadOutcome.NO_SERVER
        failures.forEach {
            assertEquals(1, FeedPoll.failed(it, 0), "$it counts")
            assertEquals(2, FeedPoll.failed(it, 1))
        }
        assertEquals(0, FeedPoll.failed(ReadOutcome.OK, 1), "a good one ends the run")
        assertEquals(1, FeedPoll.failed(ReadOutcome.NO_SERVER, 1), "no server asked TAK nothing: the run stands")
        assertEquals(0, FeedPoll.failed(ReadOutcome.NO_SERVER, 0))
        assertFalse(FeedPoll.tooMuch(ReadOutcome.NO_ANSWER, 604_800L, 1), "once may be a lost link")
        failures.forEach { assertTrue(FeedPoll.tooMuch(it, 604_800L, 2), "$it twice") }
        assertFalse(FeedPoll.tooMuch(ReadOutcome.NO_ANSWER, 86_400L, 5), "a day or less never steps down: it asks again")
        assertFalse(FeedPoll.tooMuch(ReadOutcome.MALFORMED, 86_400L, 0), "the background reads pass 0")
    }

    @Test
    fun `the list is read every 10 min, and a history read needs one at most 15 min old`() {
        assertTrue(FeedPoll.listDue(null, now))
        assertFalse(FeedPoll.listDue(now - 9 * minute, now))
        assertTrue(FeedPoll.listDue(now - 10 * minute, now))
        assertTrue(FeedPoll.listFresh(now - 15 * minute, now))
        assertFalse(FeedPoll.listFresh(now - 15 * minute - 1, now))
        assertFalse(FeedPoll.listFresh(null, now))
    }
}
