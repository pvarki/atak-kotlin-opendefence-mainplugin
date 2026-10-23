package fi.opendefence.atak.main.core.inbox

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LocalClockTest {
    private val minute = 60_000L
    private val hour = TimelineHours.HOUR_MS
    private val day = TimelineHours.DAY_MS
    private val back = 1_792_890_000_000L // 2026-10-25T01:00Z: Helsinki goes from +3 h to +2 h
    private val ahead = 1_774_746_000_000L // 2026-03-29T01:00Z: Helsinki goes from +2 h to +3 h
    private var asked = 0

    // Helsinki's clock around [change]: [before] until it, [after] from it.
    private fun helsinki(
        change: Long = back,
        before: Long = 3 * hour,
        after: Long = 2 * hour,
    ): (Long) -> Long =
        { t ->
            asked++
            if (t < change) before else after
        }

    private fun clock(
        from: Long = back - 3 * day,
        to: Long = back + 4 * day,
    ) = LocalClock(helsinki(), from, to)

    private fun labels(steps: List<Pair<Long, Long>>) = steps.map { (it.second / hour % 24).toInt() }

    @Test
    fun `the offset changes at the very millisecond the clock went back`() {
        val clock = clock()
        assertEquals(3 * hour, clock.offset(back - 1))
        assertEquals(2 * hour, clock.offset(back))
        assertEquals(3 * hour, clock.offset(back - 10 * day), "before the span: its first")
        assertEquals(2 * hour, clock.offset(back + 10 * day), "after it: its last")
    }

    @Test
    fun `a local day starts at its own midnight's offset`() {
        val clock = clock()
        val sunday = back - 4 * hour // 2026-10-24T21:00Z, Sunday 00:00 at +3 h
        assertEquals(sunday, clock.start(back + 5 * hour, day), "Sunday afternoon, after the change")
        assertEquals(sunday + day + hour, clock.start(back + day, day), "Monday's at +2 h")
        assertEquals(clock.date(sunday), clock.date(sunday + 30 * minute), "00:30 on the old offset is that day")
        assertEquals(clock.date(sunday) - 1, clock.date(sunday - 1))
        assertEquals(back, clock.start(back + 30 * minute, hour), "the second 03:00")
        assertEquals(back - hour, clock.start(back - 1, hour), "the first")
    }

    @Test
    fun `an hour the clock went back over is there twice, its midnights each at its own offset`() {
        val clock = clock()
        val hours = clock.every(hour, back - 3 * hour, back + 2 * hour)
        assertEquals(listOf(back - 2 * hour, back - hour, back, back + hour, back + 2 * hour), hours.map { it.first })
        assertEquals(listOf(2, 3, 3, 4, 5), labels(hours))
        val midnights = clock.every(day, back - 3 * day, back + 4 * day).map { it.first }
        val sunday = back - 4 * hour
        assertEquals(listOf(-2, -1, 0).map { sunday + it * day } + (1..4).map { sunday + it * day + hour }, midnights)
    }

    @Test
    fun `an hour the clock skipped is not there`() {
        val clock = LocalClock(helsinki(ahead, 2 * hour, 3 * hour), ahead - day, ahead + day)
        val hours = clock.every(hour, ahead - 2 * hour, ahead + hour)
        assertEquals(listOf(ahead - hour, ahead, ahead + hour), hours.map { it.first })
        assertEquals(listOf(2, 4, 5), labels(hours))
    }

    @Test
    fun `it asks the offset once a day, and more only to find a change`() {
        asked = 0
        LocalClock(helsinki(), back + day, back + 8 * day)
        assertEquals(8, asked, "no change in the 7 days")
        asked = 0
        clock()
        assertTrue(asked <= 8 + 27, "and a day halved down to the millisecond: $asked")
        assertFailsWith<IllegalArgumentException> { clock(back, back - 1) }
        assertFailsWith<IllegalArgumentException> { clock().every(7 * hour, back, back + day) }
    }

    @Test
    fun `a clock that never changes has one offset, west of UTC too`() {
        val west = LocalClock({ -5 * hour }, back, back + day)
        assertEquals(-5 * hour, west.offset(back))
        assertEquals(back - 20 * hour, west.start(back, day), "2026-10-24T20:00 local, a day that began at 05:00Z")
        assertEquals(listOf(19, 20), labels(west.every(hour, back - hour - 1, back)))
    }
}
