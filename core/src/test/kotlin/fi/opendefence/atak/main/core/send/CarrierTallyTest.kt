package fi.opendefence.atak.main.core.send

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CarrierTallyTest {
    private val tally = CarrierTally()
    private val now = 1_800_000_000_000L
    private val lapse = FireRequest.LAPSE_S * 1_000

    private fun request(
        sent: Long? = now,
        asked: Long? = null,
        visible: Boolean = true,
        uid: String? = "odmain-req-a",
    ) = tally.note(uid, "req", null, sent?.toString(), asked?.div(1_000)?.toString(), visible, now)

    @Test
    fun `an item that is no carrier is false and not counted`() {
        assertFalse(tally.note("odmain-1", null, null, now.toString(), null, true, now))
        assertFalse(tally.note(null, null, null, null, null, true, now))
        assertFalse(tally.note("uavops.card.a", null, null, null, null, true, now), "another plugin's uid is not ours")
        assertEquals(CarrierCounts(), tally.end())
    }

    @Test
    fun `a visible lapsed request is hidden and counted`() {
        assertTrue(request(sent = now - lapse))
        assertFalse(request(sent = now - lapse + 1_000), "not yet")
        assertEquals(CarrierCounts(requests = 2, withSent = 2, visible = 2, lapsed = 1, hidden = 1), tally.end())
    }

    @Test
    fun `a lapsed one already hidden is counted as lapsed, not hidden`() {
        assertFalse(request(sent = now - lapse, visible = false))
        assertEquals(CarrierCounts(requests = 1, withSent = 1, lapsed = 1), tally.end())
    }

    @Test
    fun `an answer is counted as one, and never has an asked time`() {
        val hide = tally.note("odmain-ans-a-1234abcd", null, "ans", (now - FireAnswer.STALE_S * 1_000).toString(), "5", true, now)
        assertTrue(hide)
        assertEquals(CarrierCounts(answers = 1, withSent = 1, visible = 1, lapsed = 1, hidden = 1), tally.end())
    }

    @Test
    fun `a request with an asked time counts it, and its asked time decides when it lapsed`() {
        assertTrue(request(sent = now, asked = now - lapse))
        assertEquals(CarrierCounts(requests = 1, withSent = 1, withAsked = 1, visible = 1, lapsed = 1, hidden = 1), tally.end())
    }

    @Test
    fun `an odmain carrier uid without a kind counts by uid only`() {
        assertFalse(tally.note("odmain-req-a", null, null, null, null, true, now))
        assertFalse(tally.note("odmain-ans-a-1234abcd", null, null, null, null, true, now))
        assertFalse(tally.note("uavops.card.a", null, null, null, null, true, now))
        assertEquals(CarrierCounts(uidOnly = 2), tally.end())
    }

    @Test
    fun `end gives the counts the first time, null for the same, the new counts after a change, and resets`() {
        assertEquals(CarrierCounts(), tally.end(), "the first pass, though it found nothing")
        assertNull(tally.end(), "the same")
        request()
        assertEquals(CarrierCounts(requests = 1, withSent = 1, visible = 1), tally.end())
        request()
        assertNull(tally.end(), "the same counts again: the tally started empty")
        request()
        request()
        assertEquals(CarrierCounts(requests = 2, withSent = 2, visible = 2), tally.end())
        assertEquals(CarrierCounts(), tally.end(), "an empty pass after a full one is a change")
    }

    @Test
    fun `the line is the counts and nothing else`() {
        assertEquals(
            "carriers: 1 requests, 2 answers, 3 by uid only, 4 with sent, 5 with asked, 6 visible, 7 lapsed, 8 hidden",
            CarrierCounts(1, 2, 3, 4, 5, 6, 7, 8).line(),
        )
    }
}
