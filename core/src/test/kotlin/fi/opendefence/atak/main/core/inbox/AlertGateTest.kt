package fi.opendefence.atak.main.core.inbox

import fi.opendefence.atak.main.core.inbox.Action.BANNER_ONLY
import fi.opendefence.atak.main.core.inbox.Action.BUZZ_AND_BANNER
import fi.opendefence.atak.main.core.inbox.Action.NONE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AlertGateTest {
    private val start = 5_000L
    private val live = start + AlertGate.GRACE_MS
    private val gate = AlertGate(start)

    @Test
    fun `the first alert fires at once`() {
        assertEquals(Alert(BUZZ_AND_BANNER, Level.CLOSE, 1, alarm = true), gate.offer(Level.CLOSE, live, quiet = false))
        assertFalse(gate.holding)
    }

    @Test
    fun `one per window, the rest merged and fired when it ends`() {
        gate.offer(Level.CLOSE, live, quiet = false)
        assertEquals(NONE, gate.offer(Level.CLOSE, live + 1_000, quiet = false).action)
        assertEquals(NONE, gate.offer(Level.CLOSE, live + 9_999, quiet = false).action)
        assertTrue(gate.holding)
        assertNull(gate.due(live + 9_999, quiet = false))
        assertEquals(Alert(BUZZ_AND_BANNER, Level.CLOSE, 2, alarm = true), gate.due(live + 10_000, quiet = false), "a held CLOSE fires")
        assertNull(gate.due(live + 30_000, quiet = false), "once")
        assertEquals(NONE, gate.offer(Level.URGENT, live + 19_999, quiet = false).action, "the merged one opened a window")
    }

    @Test
    fun `the strongest of a burst wins`() {
        gate.offer(Level.URGENT, live, quiet = false)
        gate.offer(Level.URGENT, live + 100, quiet = false)
        gate.offer(Level.CLOSE, live + 200, quiet = false)
        gate.offer(Level.URGENT, live + 300, quiet = false)
        assertEquals(Alert(BUZZ_AND_BANNER, Level.CLOSE, 3, alarm = true), gate.due(live + 10_000, quiet = false))
    }

    @Test
    fun `an offer after the window fires with what was held`() {
        gate.offer(Level.CLOSE, live, quiet = false)
        gate.offer(Level.CLOSE, live + 5_000, quiet = false)
        assertEquals(Alert(BUZZ_AND_BANNER, Level.CLOSE, 2, alarm = true), gate.offer(Level.URGENT, live + 12_000, quiet = false))
    }

    @Test
    fun `no buzz turns every buzz into a banner`() {
        assertEquals(BANNER_ONLY, gate.offer(Level.CLOSE, live, quiet = true).action)
        gate.offer(Level.URGENT, live + 1, quiet = true)
        assertEquals(BANNER_ONLY, gate.due(live + 10_000, quiet = true)?.action)
        assertEquals(BUZZ_AND_BANNER, gate.offer(Level.CLOSE, live + 20_000, quiet = false).action, "it ends by itself")
    }

    @Test
    fun `start-up is quiet for 20 s, then one banner for all of it`() {
        repeat(80) { assertEquals(NONE, gate.offer(Level.CLOSE, start + it * 100L, quiet = false).action) }
        assertNull(gate.due(live - 1, quiet = false))
        assertEquals(Alert(BANNER_ONLY, Level.CLOSE, 80), gate.due(live, quiet = false))
        assertEquals(NONE, gate.offer(Level.CLOSE, live + 1, quiet = false).action, "the summary opened a window")
        assertEquals(BUZZ_AND_BANNER, gate.due(live + 10_000, quiet = false)?.action, "after it, alerts buzz again")
    }

    @Test
    fun `the Alerts sheet's setting decides buzz, banner or nothing, and a merged alert buzzes if any offer asked`() {
        assertNull(gate.offer(Level.FEED, Delivery.LIST, live, quiet = false), "list only")
        assertFalse(gate.holding)
        assertEquals(Alert(BANNER_ONLY, Level.FEED, 1), gate.offer(Level.FEED, Delivery.BANNER, live, quiet = false))
        gate.offer(Level.MY_MARK, Delivery.BANNER, live + 1_000, quiet = false)
        gate.offer(Level.NEAR, Delivery.BANNER, live + 2_000, quiet = false)
        assertEquals(Alert(BANNER_ONLY, Level.NEAR, 2), gate.due(live + 10_000, quiet = false), "the strongest named")
        gate.offer(Level.FEED, Delivery.BANNER, live + 20_000, quiet = false)
        gate.offer(Level.MY_MARK, Delivery.BUZZ, live + 21_000, quiet = false)
        assertEquals(Alert(BUZZ_AND_BANNER, Level.MY_MARK, 1), gate.due(live + 30_000, quiet = false))
        assertEquals(BANNER_ONLY, gate.offer(Level.CLOSE, Delivery.BUZZ, live + 40_000, quiet = true)?.action, "no buzz")
    }

    @Test
    fun `only a buzz a close enemy asked for is an alarm`() {
        assertEquals(Alert(BUZZ_AND_BANNER, Level.URGENT, 1), gate.offer(Level.URGENT, live, quiet = false), "a request")
        gate.offer(Level.CLOSE, Delivery.BANNER, live + 1_000, quiet = false)
        gate.offer(Level.FEED, Delivery.BUZZ, live + 2_000, quiet = false)
        assertEquals(Alert(BUZZ_AND_BANNER, Level.CLOSE, 2), gate.due(live + 10_000, quiet = false), "a feed's buzz")
        gate.offer(Level.NEAR, Delivery.BUZZ, live + 11_000, quiet = false)
        gate.offer(Level.CLOSE, Delivery.BUZZ, live + 12_000, quiet = false)
        assertEquals(Alert(BUZZ_AND_BANNER, Level.CLOSE, 2, alarm = true), gate.due(live + 20_000, quiet = false))
        assertEquals(Alert(BUZZ_AND_BANNER, Level.NEAR, 1), gate.offer(Level.NEAR, live + 30_000, quiet = false), "forgotten")
        assertEquals(Alert(BANNER_ONLY, Level.CLOSE, 1), gate.offer(Level.CLOSE, live + 40_000, quiet = true), "no buzz")
    }

    @Test
    fun `start-up's banner is never an alarm`() {
        gate.offer(Level.CLOSE, start, quiet = false)
        assertEquals(Alert(BANNER_ONLY, Level.CLOSE, 1), gate.due(live, quiet = false))
    }

    @Test
    fun `nothing held is nothing due`() {
        assertNull(gate.due(live, quiet = false))
        assertNull(AlertGate(start).due(start, quiet = false))
    }
}
