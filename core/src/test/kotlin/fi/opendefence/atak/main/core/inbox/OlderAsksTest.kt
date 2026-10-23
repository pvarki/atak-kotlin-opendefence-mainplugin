package fi.opendefence.atak.main.core.inbox

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OlderAsksTest {
    private val now = 1_800_000_000_000L
    private val minute = 60_000L
    private val hour = TimelineHours.HOUR_MS
    private val day = TimelineHours.DAY_MS
    private val week = TimelineHours.WINDOW_MS

    @Test
    fun `a lane asks as the user unfolds it, or unfolded as its view reaches back past what it holds`() {
        val asks = OlderAsks()
        assertTrue(asks.wants("recon", folded = false, unfold = true, viewFrom = now, from = now - day))
        assertFalse(asks.wants("recon", folded = true, unfold = true, viewFrom = now, from = now - day), "folded: never")
        assertFalse(asks.wants("patrol", folded = false, unfold = false, viewFrom = now - day, from = now - day), "held")
        assertTrue(asks.wants("patrol", folded = false, unfold = false, viewFrom = now - day - 1, from = now - day))
        assertFalse(asks.wants("patrol", folded = true, unfold = false, viewFrom = now - 3 * day, from = now - day))
        assertFalse(asks.wants("direct", folded = false, unfold = false, viewFrom = now - 3 * day, from = null), "no timeline")
    }

    // An axis of the 7 days for a view 1,040 px wide that shows [span] across, after 67 px of lead and before as much
    // trail, as the chart builds it, and the left edge of that view at the right end, at now.
    private fun opened(span: Long): Pair<TimelineAxis, Float> {
        val (width, lead, trail) = Triple(1_040f, 67f, 67f)
        val axis =
            TimelineAxis(now, LocalClock({ 0L }, now - week, now), TimelineAxis.hourPx(span, width - lead - trail), lead, trail, week)
        return axis to axis.width - width
    }

    @Test
    fun `a view opened at now on a span of a day or less never asks, though its edge lies further back`() {
        val from = now - minute - day // the background reads' day, the first read a minute ago
        for (span in listOf(hour, 6 * hour, day, day - minute)) {
            val (axis, left) = opened(span)
            assertTrue(abs(axis.begins(left) - (now - span)) < 1_000, "now less the span: ${span / minute} min")
            assertFalse(OlderAsks().wants("recon", folded = false, unfold = false, viewFrom = axis.begins(left), from = from))
        }
        val (axis, left) = opened(day)
        assertTrue(axis.time(left) < from - hour, "the edge itself, the oldest marks' room, lies past what was read")
        val back = axis.begins(left - axis.hourPx)
        assertTrue(OlderAsks().wants("recon", folded = false, unfold = false, viewFrom = back, from = from), "scrolled back an hour")
        val (two, out) = opened(2 * day)
        assertTrue(OlderAsks().wants("recon", folded = false, unfold = false, viewFrom = two.begins(out), from = from), "zoomed out")
    }

    @Test
    fun `each lane asks once an opening`() {
        val asks = OlderAsks()
        asks.asked("recon")
        assertFalse(asks.wants("recon", folded = false, unfold = true, viewFrom = now, from = now - day))
        assertFalse(asks.wants("recon", folded = false, unfold = false, viewFrom = now - 3 * day, from = now - day))
        assertTrue(asks.wants("patrol", folded = false, unfold = true, viewFrom = now, from = null))
        assertTrue(OlderAsks().wants("recon", folded = false, unfold = true, viewFrom = now, from = now - day), "the next opening")
    }
}
